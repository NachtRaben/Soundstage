package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.Link;
import com.nachtraben.soundstage.core.LoadFailureMessage;
import com.nachtraben.soundstage.core.PrivateAddressRefusedException;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armaweave.embed.Body;
import dev.armadeus.armaweave.embed.ResourceLoader;
import dev.armadeus.armaweave.embed.ResourceRequest;
import dev.armadeus.armaweave.embed.ResourceResponse;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

// The media module's loader over one of Soundstage's screened clients: every playlist and piece is fetched here, in
// Java, with the headers its request carries.
public final class WebMediaLoader implements ResourceLoader {

    // Ten seconds of a 4K stream run to about 50 MiB and a long film's playlist to a few MiB; at most four per stream.
    static final long MAX_BYTES = 64L << 20;
    static final Duration MAX_TIME = Duration.ofSeconds(120);

    // A pool for each reader: a host that stops answering stalls its own stream, never another reader's.
    private final ThreadPoolExecutor fetches = new ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(256), DaemonThreads.factory("Soundstage-Media-Fetch"));

    private final HttpTransport transport;
    private final Function<URI, RangedReader.Ask> asks;
    private final Predicate<URI> links;
    private volatile boolean refused;

    // Twitch's playlists and pieces, through its LavaPlayer source's own client.
    public WebMediaLoader(Supplier<HttpInterface> client) {
        this(new LavaTransport(client), url -> RangedReader.Ask.NONE, RangedReader.SCREENED_ONLY);
    }

    // asks: what a source sends the origin of each request's address, besides the request's own headers.
    // links: the source's rule for every address a playlist names or a request is redirected to.
    public WebMediaLoader(HttpTransport transport, Function<URI, RangedReader.Ask> asks, Predicate<URI> links) {
        this.transport = transport;
        this.asks = asks;
        this.links = links;
        fetches.allowCoreThreadTimeOut(true);
    }

    @Override
    public CompletableFuture<ResourceResponse> load(ResourceRequest request) {
        CompletableFuture<ResourceResponse> answer = new CompletableFuture<>();
        try {
            fetches.execute(() -> answer.complete(fetch(request)));
        } catch (RejectedExecutionException e) {
            answer.complete(ResourceResponse.error(request.url(), "too many fetches at once"));
        }
        return answer;
    }

    private ResourceResponse fetch(ResourceRequest request) {
        Link link = Link.parse(request.url());
        if (link == null) return ResourceResponse.error(request.url(), "not an http or https address");
        URI url = link.fetched();
        if (request.cancellation().cancelled()) return ResourceResponse.error(request.url(), "called off");
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.putAll(request.headers());
        long[] range = range(headers.remove("range"));
        try {
            RangedReader reader = new RangedReader(transport, url, asks.apply(url).with(headers), links);
            // A whole file answered for a byte range is read on to the piece, never buffered from its start.
            WebMediaFetch.Body body = reader.open(range[0], range[1], RangedReader.Whole.POSITION);
            if (body.length() > MAX_BYTES) {
                body.close();
                return ResourceResponse.error(request.url(), "larger than " + MAX_BYTES + " bytes");
            }
            // The media module reads a playlist or piece whole into memory, so its size and time are bounded here.
            InputStream in = new FilterInputStream(new ReadBound(MAX_BYTES, MAX_TIME).wrap(body.stream())) {
                @Override
                public void close() {
                    body.close();
                }
            };
            WebMediaFetch.Validators validators = body.validators();
            String at = validators == null || validators.url() == null ? request.url() : validators.url().toString();
            int status = range[0] > 0 || range[1] >= 0 ? 206 : 200;
            refused = false;
            return ResourceResponse.of(status, at, Map.of(), Body.of(in, body.length()));
        } catch (WebMediaFetch.Refused | PrivateAddressRefusedException e) {
            // A refusal is final: the reader is told so at once instead of asking again for half a minute. Only the
            // lists' refusal names the link to the player, and only until the stream reads again.
            if (e instanceof WebMediaFetch.Refused) refused = true;
            return ResourceResponse.builder(request.url()).status(403).message(e.getMessage()).body(new byte[0])
                    .build();
        } catch (WebMediaFetch.Unreachable e) {
            return ResourceResponse.builder(request.url()).status(416).message(e.getMessage()).body(new byte[0])
                    .build();
        } catch (IOException | RuntimeException e) {
            return ResourceResponse.error(request.url(), String.valueOf(e.getMessage()));
        }
    }

    // The player's wording when the lists refused the stream's latest request; null otherwise.
    public String refusal() {
        return refused ? LoadFailureMessage.REFUSED_LINK : null;
    }

    // "bytes=a-b" as {a, b}, b -1 for open-ended; {0, -1} for none.
    static long[] range(String header) {
        if (header == null || !header.startsWith("bytes=")) return new long[] {0, -1};
        String spec = header.substring(6);
        int dash = spec.indexOf('-');
        try {
            long from = Long.parseLong(spec.substring(0, dash).strip());
            String end = spec.substring(dash + 1).strip();
            return new long[] {from, end.isEmpty() ? -1 : Long.parseLong(end)};
        } catch (NumberFormatException | IndexOutOfBoundsException e) {
            return new long[] {0, -1};
        }
    }
}
