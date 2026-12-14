package com.nachtraben.soundstage.core.hive365;

import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.net.ScreenedHttp;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.LongSupplier;

// Sends each press once: no retry, since a resend after a song change would vote for the next song.
public final class VoteSender {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    public static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    public static final Duration CALL_TIMEOUT = Duration.ofSeconds(10);
    public static final long MIN_INTERVAL_MILLIS = 2_000;
    private static final int MAX_REMEMBERED = 256;

    private final ScreenedHttp http;
    private final Executor calls;
    private final Duration callTimeout;
    private final LongSupplier clock;
    private final Set<String> flying = ConcurrentHashMap.newKeySet();
    private final Map<String, Long> pressedAt = new ConcurrentHashMap<>();

    public VoteSender(String threadName) {
        this(threadName, CALL_TIMEOUT, System::currentTimeMillis);
    }

    VoteSender(String threadName, Duration callTimeout, LongSupplier clock) {
        this(threadName, callTimeout, clock, rules().build());
    }

    VoteSender(String threadName, Duration callTimeout, LongSupplier clock, ScreenedHttp http) {
        this.http = http;
        this.calls = Executors.newCachedThreadPool(DaemonThreads.factory(threadName));
        this.callTimeout = callTimeout;
        this.clock = clock;
    }

    // Never follows a redirect: it could carry the vote to another host or down to plain HTTP.
    static ScreenedHttp.Builder rules() {
        return ScreenedHttp.builder().anyHost().maxRedirects(0).userAgent("Soundstage").connectTimeout(CONNECT_TIMEOUT);
    }

    // Null when the press sends nothing: a vote still out on this lane, or this button pressed a moment ago.
    public CompletableFuture<VoteOutcome> send(String lane, String button, VoteRequest request) {
        if (request == null) return null;
        return send(lane, button, request.uri(), "POST", request.body(), request.headers());
    }

    // A request or shoutout goes as a PUT, once, under the same rules as a vote.
    public CompletableFuture<VoteOutcome> send(String lane, String button, TextRequest request) {
        if (request == null) return null;
        return send(lane, button, request.uri(), "PUT", request.body(), request.headers());
    }

    private CompletableFuture<VoteOutcome> send(String lane, String button, URI uri, String method, String body,
                                                Map<String, String> headers) {
        long now = clock.getAsLong();
        Long last = pressedAt.get(button);
        if (last != null && now - last < MIN_INTERVAL_MILLIS) return null;
        if (!flying.add(lane)) return null;
        if (pressedAt.size() >= MAX_REMEMBERED) pressedAt.values().removeIf(at -> now - at >= MIN_INTERVAL_MILLIS);
        pressedAt.put(button, now);
        return CompletableFuture.supplyAsync(() -> call(uri, method, body, headers), calls).handle((outcome, error) -> {
            flying.remove(lane);
            if (error != null) {
                Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause()
                        : error;
                LOGGER.info("A send to {} was not delivered: {}", uri.getHost(), cause.toString());
                return VoteOutcome.of(cause);
            }
            LOGGER.debug("A {} send to {}{} came back {}", what(button), uri.getHost(), uri.getPath(), outcome);
            return outcome;
        });
    }

    private VoteOutcome call(URI uri, String method, String body, Map<String, String> headers) {
        try (ScreenedHttp.Response response = http.request(uri.toString())
                .method(method, body.getBytes(StandardCharsets.UTF_8), null).headers(headers).followRedirects(false)
                .deadline(callTimeout)
                .send()) {
            VoteOutcome outcome = VoteOutcome.of(response.status());
            LOGGER.debug("A send to {}{} was answered {}", uri.getHost(), uri.getPath(), response.status());
            return outcome;
        } catch (IOException e) {
            throw new CompletionException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CompletionException(e);
        }
    }

    // The button as a player knows it: "station|CHOON" is a Choon.
    private static String what(String button) {
        String name = button.substring(button.lastIndexOf('|') + 1);
        return name.equals("DJFTW") ? name : name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT);
    }

    public boolean inFlight(String lane) {
        return flying.contains(lane);
    }
}
