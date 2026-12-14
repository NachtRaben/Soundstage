package com.nachtraben.soundstage.hive365;

import com.nachtraben.soundstage.core.hive365.CentrifugoLines;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.net.ScreenedHttp;
import dev.armadeus.armaweave.net.WebSocketConnection;
import dev.armadeus.armaweave.net.WebSocketListener;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

// The station's song info and lists (HTTPS GETs) and its song info socket (wss): public addresses only, no redirects,
// each fetch bounded in size and time.
public final class StationHttp {
    static final int MAX_BODY = 512 * 1024;
    // Connecting, the answer and reading all of it end by then.
    static final Duration DEADLINE = Duration.ofSeconds(20);
    private static final ScreenedHttp WEB = rules().build();
    // A station's sound, which each listener's game opens: no overall deadline, but a silent station fails.
    private static final ScreenedHttp LISTEN = rules().answerTimeout(Duration.ofSeconds(15))
            .idleTimeout(Duration.ofSeconds(15)).build();
    // A fetch blocks its thread, and so does a name lookup, so they run here and never on a caller's timer.
    private static final ExecutorService FETCHES = fetches();
    // The song info sockets' opening, which never waits behind a slow fetch.
    private static final ExecutorService SOCKET_WORK =
            Executors.newCachedThreadPool(DaemonThreads.named("Soundstage-Hive365-Socket"));

    private StationHttp() {}

    // Redirects are refused: one could lead somewhere the station's own address never named.
    static ScreenedHttp.Builder rules() {
        return ScreenedHttp.builder().anyHost().maxRedirects(0).userAgent("Soundstage");
    }

    public static ScreenedHttp.Response listen(String url) throws IOException, InterruptedException {
        return LISTEN.request(url).send();
    }

    // The answer's text, or a failure: not a public web address, not a 200 answer, too large, or too slow.
    public static CompletableFuture<String> get(String url) {
        return CompletableFuture.supplyAsync(() -> text(WEB, url, DEADLINE), FETCHES);
    }

    static String text(ScreenedHttp http, String url, Duration deadline) {
        try {
            return new String(http.read(url, deadline, MAX_BODY), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new CompletionException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CompletionException(e);
        }
    }

    // A song info socket, opened under the rules a web fetch follows: wss only, public addresses
    // only, no redirects, and a message over the frame bound refused before it is held.
    public static CompletableFuture<WebSocketConnection> socket(String url, WebSocketListener listener) {
        return CompletableFuture.supplyAsync(() -> open(WEB, url, listener), SOCKET_WORK);
    }

    static WebSocketConnection open(ScreenedHttp http, String url, WebSocketListener listener) {
        try {
            return http.socket(url, CentrifugoLines.MAX_FRAME, listener);
        } catch (IOException e) {
            throw new CompletionException(e);
        }
    }

    // A failure's own words, without the wrapper a future adds.
    public static String why(Throwable error) {
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        String message = cause.getMessage();
        return message != null ? message : cause.toString();
    }

    private static ExecutorService fetches() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
                DaemonThreads.named("Soundstage-Hive365-Http"));
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }
}
