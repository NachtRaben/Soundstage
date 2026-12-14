package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.Link;
import com.nachtraben.soundstage.core.video.HttpTransport.Answer;
import com.nachtraben.soundstage.core.video.HttpTransport.Request;
import com.nachtraben.soundstage.core.video.WebMediaFetch.Body;
import com.nachtraben.soundstage.core.video.WebMediaFetch.Validators;

import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URI;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

// The one way Soundstage reads a byte range of a file over HTTP: follows redirects itself, each hop screened and
// checked against the caller's rule, and says which part of the file an answer holds.
public final class RangedReader {

    // A source whose addresses no player typed, such as a library's: its client's address screen is its only rule.
    public static final Predicate<URI> SCREENED_ONLY = any -> true;

    // The most a reader reads past, and for how long, to reach the place asked of a host that answers only whole files.
    // One read may still wait a socket timeout past the time.
    static final long SKIP_LIMIT = 16L * 1024 * 1024;
    static final long SKIP_NANOS = 5_000_000_000L;

    private static final Set<String> RESERVED = Set.of("range", "accept-encoding", "if-none-match",
            "if-modified-since", "content-type", "content-length", "host");

    // What a caller takes when a host answers a later part's request with the whole file: the part or nothing, a
    // read on to the place within maxBytes and maxNanos, or, for live sound, what the host sends now.
    public record Whole(boolean partOnly, boolean carriesOn, long maxBytes, long maxNanos) {
        public static final Whole REFUSE = new Whole(true, false, 0, 0);
        public static final Whole POSITION = new Whole(false, false, SKIP_LIMIT, SKIP_NANOS);
        public static final Whole CARRY_ON = new Whole(false, true, 0, 0);
    }

    // What a request sends its own origin: headers, and a body that makes each request there a POST.
    public record Ask(Map<String, String> headers, byte[] body, String contentType) {
        public static final Ask NONE = new Ask(Map.of(), null, null);

        // The reader's own headers (RESERVED) are never the ask's to set.
        public Ask {
            Map<String, String> kept = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            headers.forEach((name, value) -> {
                if (!RESERVED.contains(name.toLowerCase(Locale.ROOT))) kept.put(name, value);
            });
            headers = kept.isEmpty() ? Map.of() : Collections.unmodifiableMap(kept);
            body = body == null ? null : body.clone();
            if (body == null) contentType = null;
        }

        public static Ask headers(Map<String, String> headers) {
            return headers.isEmpty() ? NONE : new Ask(headers, null, null);
        }

        @Override
        public byte[] body() {
            return body == null ? null : body.clone();
        }

        boolean isEmpty() {
            return headers.isEmpty() && body == null;
        }

        // These headers besides the ask's own, which a header of the same name in any case replaces.
        public Ask with(Map<String, String> more) {
            if (more.isEmpty()) return this;
            Map<String, String> merged = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            merged.putAll(headers);
            merged.putAll(more);
            return new Ask(merged, body, contentType);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Ask ask && headers.equals(ask.headers) && Arrays.equals(body, ask.body)
                    && Objects.equals(contentType, ask.contentType);
        }

        // Header names compare in any case, as equals compares them.
        @Override
        public int hashCode() {
            int names = 0;
            for (Map.Entry<String, String> header : headers.entrySet()) {
                names += header.getKey().toLowerCase(Locale.ROOT).hashCode() ^ Objects.hashCode(header.getValue());
            }
            return 31 * names + Arrays.hashCode(body);
        }
    }

    private final HttpTransport transport;
    private final URI url;
    private final Ask ask;
    private final Predicate<URI> allowed;
    private final boolean follows;
    private final Link first;

    // allowed is checked on every hop, so a redirect cannot leave a source's hosts; the ask goes only to url's origin.
    public RangedReader(HttpTransport transport, URI url, Ask ask, Predicate<URI> allowed) {
        this(transport, url, ask, allowed, true);
    }

    private RangedReader(HttpTransport transport, URI url, Ask ask, Predicate<URI> allowed, boolean follows) {
        this.transport = transport;
        this.url = url;
        this.ask = ask == null ? Ask.NONE : ask;
        this.allowed = allowed;
        this.follows = follows;
        this.first = url == null ? null : Link.parse(url.toString());
    }

    // A reader that hands a redirect back as WebMediaFetch.Moved instead of following it.
    public RangedReader unfollowed() {
        return new RangedReader(transport, url, ask, allowed, false);
    }

    // Bytes from `from` to `to` inclusive, or to the end when `to` is negative; a whole-file answer positioned.
    public Body open(long from, long to) throws IOException {
        return open(from, to, null, null, Whole.POSITION);
    }

    public Body open(long from, long to, Whole whole) throws IOException {
        return open(from, to, null, null, whole);
    }

    // As open, asking only for a newer copy than the validators name; WebMediaFetch.NotModified when there is none.
    public Body open(long from, long to, String etag, String lastModified) throws IOException {
        return open(from, to, etag, lastModified, Whole.POSITION);
    }

    private Body open(long from, long to, String etag, String lastModified, Whole whole) throws IOException {
        String authorization = first == null ? null : first.authorization();
        URI at = url;
        for (int hop = 0; ; hop++) {
            // The address fetched is the one judged: read once into one form, never re-read in another spelling.
            Link link = hop == 0 ? first : Link.parse(at.toString());
            if (link == null) throw new IOException("not an http or https address that can be read" + redirect(hop));
            at = link.fetched();
            if (!allowed.test(at)) {
                throw new WebMediaFetch.Refused("refused to fetch a URL outside its source's hosts" + redirect(hop));
            }
            boolean home = link.sameOrigin(first);
            // A client that follows redirects itself would copy a source's own headers to every hop.
            if (transport.followsRedirects() && (!ask.isEmpty() || authorization != null) && home) {
                throw new IOException("refused to send a source's own headers through a client that follows redirects");
            }
            Answer answer = transport.send(request(at, home ? authorization : null, home, from, to, etag,
                    lastModified));
            // Every way out but the body handed on closes the answer, so its connection never stays leased.
            try {
                at = followed(answer, at, hop);
                int status = answer.status();
                if (status >= 300 && status < 400 && status != 304) {
                    at = next(answer, at, hop);
                    continue;
                }
                if (status == 304 && (etag != null || lastModified != null)) throw new WebMediaFetch.NotModified();
                if (status != 200 && status != 206) throw new WebMediaFetch.Status(status);
                return body(answer, status, from, to, at, whole);
            } catch (IOException | RuntimeException e) {
                answer.close();
                throw e;
            }
        }
    }

    private URI next(Answer answer, URI at, int hop) throws IOException {
        String location = answer.header("Location");
        answer.release(WebMediaFetch.REDIRECT_BODY_BYTES);
        if (location == null) throw new IOException("a redirect with nowhere to go");
        URI next;
        try {
            next = at.resolve(location.strip());
        } catch (IllegalArgumentException e) {
            throw new IOException("a redirect to something that is not a URL", e);
        }
        if (!follows) throw new WebMediaFetch.Moved(withOwnUserName(next));
        if (hop >= WebMediaFetch.MAX_REDIRECTS) {
            throw new IOException("more than " + WebMediaFetch.MAX_REDIRECTS + " redirects");
        }
        return next;
    }

    // A redirect handed back to every source keeps the link's user name only on the link's own origin.
    private URI withOwnUserName(URI next) {
        Link moved = Link.parse(next.toString());
        return moved == null ? next : URI.create(moved.addressFrom(first));
    }

    // LavaPlayer's view of the file: reopened at the new place by a seek, and after a dropped connection.
    public RangedStream stream() {
        return new RangedStream(this);
    }

    // The link's own user name and password go as a header to its own origin alone, never into the client.
    private Request request(URI at, String authorization, boolean home, long from, long to, String etag,
                            String lastModified) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (home) headers.putAll(ask.headers());
        if (authorization != null) headers.put("Authorization", authorization);
        // A whole file asked from its start asks no range: a live stream's server may refuse one.
        if (from > 0 || to >= 0) headers.put("Range", "bytes=" + Math.max(0, from) + "-" + (to >= 0 ? to : ""));
        headers.put("Accept-Encoding", "identity");
        if (etag != null) headers.put("If-None-Match", etag);
        if (lastModified != null) headers.put("If-Modified-Since", lastModified);
        boolean posted = home && ask.body != null;
        return new Request(at, posted ? "POST" : "GET", headers, posted ? ask.body : null,
                posted ? ask.contentType() : null);
    }

    private static String redirect(int hop) {
        return hop == 0 ? "" : " (redirect " + hop + ")";
    }

    // A client that follows redirects itself still answers to the rule for every hop it took.
    private URI followed(Answer answer, URI at, int hop) throws IOException {
        List<URI> hops = answer.followed();
        if (hops.isEmpty()) return at;
        // Such a client copies a request's headers onto every hop, so a source's ask would leave its origin.
        if (!ask.isEmpty() || first != null && first.authorization() != null) {
            throw new IOException("a redirect was followed with the source's own headers");
        }
        for (URI next : hops) {
            Link link = Link.parse(next.toString());
            if (link == null || !allowed.test(link.fetched())) {
                throw new WebMediaFetch.Refused("refused to fetch a URL outside its source's hosts (redirect "
                        + (hop + 1) + ")");
            }
        }
        return hops.get(hops.size() - 1);
    }

    private static Body body(Answer answer, int status, long from, long to, URI at, Whole whole) throws IOException {
        long length = answer.length();
        long start = 0;
        long total = status == 200 ? length : -1;
        boolean ranged = status == 206;
        if (ranged) {
            long[] range = contentRange(answer.header("Content-Range"));
            if (range == null) throw new IOException("a partial answer that does not say which part");
            start = range[0];
            total = range[2];
            if (length < 0) length = range[1] - start + 1;
            if (start != Math.max(0, from)) {
                throw new IOException("the server answered a different range than was asked for");
            }
        }
        Validators validators = new Validators(at, total, validator(answer, "ETag"),
                validator(answer, "Last-Modified"));
        InputStream stream = answer.body();
        if (!ranged && from > 0 && !whole.carriesOn()) {
            if (whole.partOnly()) throw new WebMediaFetch.NoRanges();
            if (total < 0) {
                throw new WebMediaFetch.Unreachable("the host answers only the whole of a file of unknown size");
            }
            if (from > whole.maxBytes()) {
                throw new WebMediaFetch.Unreachable("the host answers only whole files, and byte " + from
                        + " is too far to read to");
            }
            if (skipTo(stream, from, System.nanoTime() + whole.maxNanos()) < from) {
                throw new WebMediaFetch.Unreachable("the host answers only whole files, and reading on to byte " + from
                        + " took too long");
            }
            start = from;
            length = length < 0 ? -1 : length - from;
        }
        if (to >= 0 && (length < 0 || start + length - 1 > to)) {
            length = to - start + 1;
            stream = new Capped(stream, length);
        }
        return new Answered(answer, stream, start, length, total, ranged, validators);
    }

    // Read in pieces, so a stop reaches it between them; the bytes read, fewer than count once the deadline passes.
    private static long skipTo(InputStream in, long count, long deadlineNanos) throws IOException {
        byte[] scratch = new byte[16 * 1024];
        long left = count;
        while (left > 0 && System.nanoTime() - deadlineNanos < 0) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("stopped on the way to a part");
            }
            int read = in.read(scratch, 0, (int) Math.min(scratch.length, left));
            if (read < 0) throw new EOFException("the file ended before the part asked for");
            left -= read;
        }
        return count - left;
    }

    // "bytes a-b/n" as {a, b, n}, n -1 for "*"; null for anything else, a range that ends before it starts included.
    static long[] contentRange(String value) {
        if (value == null) return null;
        String spec = value.strip();
        if (spec.length() < 6 || !spec.regionMatches(true, 0, "bytes", 0, 5)) return null;
        spec = spec.substring(5).stripLeading();
        int dash = spec.indexOf('-');
        int slash = spec.indexOf('/');
        if (dash <= 0 || slash < dash) return null;
        long first = digits(spec, 0, dash);
        long last = digits(spec, dash + 1, slash);
        String size = spec.substring(slash + 1);
        long total = size.equals("*") ? -1 : digits(size, 0, size.length());
        if (first < 0 || last < first || (total < 0 && !size.equals("*")) || (total >= 0 && last >= total)) return null;
        return new long[] {first, last, total};
    }

    // At most 18 digits, so every number fits a long; -1 for anything else.
    private static long digits(String text, int from, int to) {
        if (to <= from || to - from > 18) return -1;
        long value = 0;
        for (int i = from; i < to; i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') return -1;
            value = value * 10 + (c - '0');
        }
        return value;
    }

    private static String validator(Answer answer, String name) {
        String value = answer.header(name);
        if (value == null) return null;
        value = value.strip();
        return value.isEmpty() || value.length() > 512 ? null : value;
    }

    // No more of an answer than the part asked for, whatever the host sends.
    private static final class Capped extends FilterInputStream {
        private long left;

        Capped(InputStream in, long left) {
            super(in);
            this.left = left;
        }

        @Override
        public int read() throws IOException {
            if (left <= 0) return -1;
            int value = in.read();
            if (value >= 0) left--;
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (left <= 0) return -1;
            int read = in.read(buffer, offset, (int) Math.min(length, left));
            if (read > 0) left -= read;
            return read;
        }

        @Override
        public long skip(long count) throws IOException {
            long skipped = in.skip(Math.min(count, left));
            if (skipped > 0) left -= skipped;
            return skipped;
        }

        @Override
        public int available() throws IOException {
            return (int) Math.min(in.available(), left);
        }
    }

    private record Answered(Answer answer, InputStream stream, long start, long length, long total, boolean ranged,
                            Validators validators) implements Body {
        @Override
        public String header(String name) {
            return answer.header(name);
        }

        @Override
        public void close() {
            answer.close();
        }
    }
}
