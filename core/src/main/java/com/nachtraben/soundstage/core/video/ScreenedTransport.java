package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.PrivateAddressRefusedException;
import dev.armadeus.armalib.net.ScreenedHttp;
import dev.armadeus.armalib.net.ScreenedRequest;
import dev.armadeus.armaweave.load.Url;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;

// HttpTransport over ArmaLib's screened fetcher: its screen of every address, its connections and its timeouts. It
// hands every redirect back unfollowed, so the reader judges each hop by its source's rule before the hop is asked.
public final class ScreenedTransport implements HttpTransport {

    public static final Duration CONNECT = Duration.ofSeconds(3);
    // How long a read waits on a silent host before its stream asks again.
    public static final Duration IDLE = Duration.ofSeconds(3);
    // How long a redirect's short body is read for, to keep its connection for the next hop.
    static final Duration DRAIN = Duration.ofSeconds(1);

    private final ScreenedHttp open;
    private final ScreenedHttp lan;
    private final BooleanSupplier allowPrivate;

    // Where a source's reads may connect, how long they wait on a silent host, and the client name they carry.
    // trustedHost and privateNetwork are null when unused; userAgent is null for the fetcher's own.
    public record Reach(String trustedHost, BooleanSupplier privateNetwork, Duration idle, String userAgent) {
        public Reach {
            Objects.requireNonNull(idle, "idle");
        }

        public static Reach publicOnly() {
            return new Reach(null, null, IDLE, null);
        }

        // A load an operator asked for: private addresses too while the server's option allows them, read each time.
        public static Reach admitted(BooleanSupplier allowPrivate) {
            return new Reach(null, Objects.requireNonNull(allowPrivate), IDLE, null);
        }

        // A library set up in the server's own settings: its host at any address, every other host public only.
        // An IPv6 host may come bare; the fetcher names it in brackets, as an address writes it.
        public static Reach trusting(String host) {
            String named = host.indexOf(':') >= 0 && !host.startsWith("[") ? "[" + host + "]" : host;
            return new Reach(named, null, IDLE, null);
        }

        public Reach waiting(Duration silence) {
            return new Reach(trustedHost, privateNetwork, silence, userAgent);
        }

        public Reach named(String client) {
            return new Reach(trustedHost, privateNetwork, idle, client);
        }
    }

    private ScreenedTransport(Reach reach, boolean cookies) {
        this.open = client(reach, cookies, false);
        this.lan = reach.privateNetwork() == null ? null : client(reach, cookies, true);
        this.allowPrivate = reach.privateNetwork();
    }

    // cookies: kept between requests, for web HLS.
    public static ScreenedTransport of(Reach reach, boolean cookies) {
        return new ScreenedTransport(reach, cookies);
    }

    // The answer's wait counts its lookup, connect and handshake too, so it gets a connect and the source's wait, as
    // LavaPlayer's client gave each in turn; between reads a host is waited on for the source's wait.
    private static ScreenedHttp client(Reach reach, boolean cookies, boolean privateNetwork) {
        ScreenedHttp.Builder builder = ScreenedHttp.builder().anyHost().plainHttp().connectTimeout(CONNECT)
                .answerTimeout(CONNECT.plus(reach.idle())).idleTimeout(reach.idle());
        if (reach.trustedHost() != null) builder.trustedHost(reach.trustedHost());
        if (privateNetwork) builder.privateNetwork();
        if (reach.userAgent() != null) builder.userAgent(reach.userAgent());
        if (cookies) builder.cookies();
        return builder.build();
    }

    @Override
    public boolean followsRedirects() {
        return false;
    }

    @Override
    public Answer send(Request request) throws IOException {
        sentAsJudged(request.url());
        ScreenedHttp http = lan != null && allowPrivate.getAsBoolean() ? lan : open;
        ScreenedRequest asked;
        try {
            asked = http.request(request.url().toASCIIString()).followRedirects(false);
            if (request.body() != null) {
                asked.method(request.method(), request.body(), request.contentType());
            } else if (!"GET".equals(request.method())) {
                asked.method(request.method());
            }
            for (Map.Entry<String, String> header : request.headers().entrySet()) {
                // The instance names the client: a source's own name is set on it once.
                if (!header.getKey().equalsIgnoreCase("User-Agent")) asked.header(header.getKey(), header.getValue());
            }
        } catch (IllegalArgumentException e) {
            throw new IOException("a request the fetcher refuses: " + e.getMessage(), e);
        }
        try {
            return new ScreenedAnswer(asked.send());
        } catch (IOException failure) {
            if (!ScreenedHttp.Failure.privateAddress(failure)) throw failure;
            PrivateAddressRefusedException refused = new PrivateAddressRefusedException(failure.getMessage(), false);
            refused.initCause(failure);
            throw refused;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("stopped while fetching");
        }
    }

    // The fetcher reads an address by the URL Standard; one it would ask for in another form than the reader judged
    // is refused, so a host is asked for what the lists saw.
    static void sentAsJudged(URI url) throws IOException {
        Url read = Url.parse(url.toASCIIString());
        String query = url.getRawQuery();
        String host = url.getHost();
        boolean same = read != null && read.port() == url.getPort()
                && read.pathname().equals(url.getRawPath()) && Objects.equals(read.query(), query)
                && (host == null || host.startsWith("[") || host.equals(read.host()));
        if (!same) throw new IOException("the address would be asked for in another form than it was judged");
    }

    private record ScreenedAnswer(ScreenedHttp.Response response) implements Answer {
        @Override
        public int status() {
            return response.status();
        }

        @Override
        public String header(String name) {
            return response.headers().get(name.toLowerCase(Locale.ROOT));
        }

        @Override
        public long length() {
            return response.length();
        }

        @Override
        public InputStream body() {
            return response.body();
        }

        @Override
        public void release(int maxBytes) {
            long length = response.length();
            if (length >= 0 && length <= maxBytes) {
                // A body that does not arrive in time is left, and its connection with it.
                try (InputStream drained = new ReadBound(length, DRAIN).wrap(response.body())) {
                    drained.transferTo(OutputStream.nullOutputStream());
                } catch (IOException | RuntimeException ignored) {
                }
            }
            close();
        }

        @Override
        public void close() {
            try {
                response.close();
            } catch (IOException ignored) {
            }
        }
    }
}
