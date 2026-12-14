package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.Link;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class WebMediaFetch {

    public static final int MAX_REDIRECTS = 5;
    static final int REDIRECT_BODY_BYTES = 16 * 1024;

    private WebMediaFetch() {}

    public interface Body extends AutoCloseable {
        long start();

        long length();

        long total();

        boolean ranged();

        InputStream stream();

        default Validators validators() {
            return null;
        }

        // A header of the answer, by a name in any case; null when it has none or the body is not an HTTP answer.
        default String header(String name) {
            return null;
        }

        @Override
        void close();
    }

    public record Validators(URI url, long total, String etag, String lastModified) {}

    // The one origin check every fetch makes: scheme, host and port in the form fetched (Link).
    public static boolean sameOrigin(URI a, URI b) {
        if (a == null || b == null) return false;
        Link one = Link.parse(a.toString());
        return one != null && one.sameOrigin(Link.parse(b.toString()));
    }

    // A host as origins compare it: lower case, an IPv6 address without its brackets; empty when there is none.
    public static String host(String host) {
        if (host == null) return "";
        String bare = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
        return bare.toLowerCase(Locale.ROOT);
    }

    // An address the server can read one way (Link), the only kind it fetches.
    public static boolean isFetchable(URI url) {
        return url != null && Link.parse(url.toString()) != null;
    }

    public static final class NotModified extends IOException {
        public NotModified() {
            super("the server answered 304");
        }
    }

    public static final class Status extends IOException {
        private final int status;

        public Status(int status) {
            super("the server answered " + status);
            this.status = status;
        }

        public int status() {
            return status;
        }
    }

    // An address the source's rules refuse to fetch: not http(s), or outside its hosts or the server's lists.
    public static final class Refused extends IOException {
        public Refused(String message) {
            super(message);
        }
    }

    // A place a host that answers only whole files cannot be read on to within a reader's bounds.
    public static final class Unreachable extends IOException {
        public Unreachable(String message) {
            super(message);
        }
    }

    // A host that answers a later part's request with the whole file, to a caller that takes the part or nothing.
    public static final class NoRanges extends IOException {
        public NoRanges() {
            super("the host does not answer parts of a file");
        }
    }

    // A redirect handed back unfollowed, with the address it leads to.
    public static final class Moved extends IOException {
        private final URI location;

        public Moved(URI location) {
            super("the server redirected the request");
            this.location = location;
        }

        public URI location() {
            return location;
        }
    }

    // YouTube's bytes `from` to `to` inclusive, or to the end when `to` is negative, through its source's own client.
    public static Body open(Supplier<HttpInterface> client, URI url, long from, long to, Predicate<URI> allowed,
                            RangedReader.Whole whole) throws IOException {
        return new RangedReader(new LavaTransport(client), url, RangedReader.Ask.NONE, allowed)
                .open(from, to, whole);
    }
}
