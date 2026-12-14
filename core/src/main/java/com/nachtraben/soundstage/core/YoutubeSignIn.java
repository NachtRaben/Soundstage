package com.nachtraben.soundstage.core;

import dev.lavalink.youtube.YoutubeAudioSourceManager;
import dev.lavalink.youtube.http.OauthClient;
import dev.lavalink.youtube.http.YoutubeOauth2Handler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

// One account's sign-in on one YouTube source. youtube-source asks Google as a token is set, and if that fails it never
// uses the account; a token Google refuses stays unused, but a Google out of reach is asked again after a growing wait.
public final class YoutubeSignIn {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    static final long FIRST_WAIT_SECONDS = 30;
    static final long LAST_WAIT_SECONDS = 600;
    private static final String STATUS = "Invalid status code for oauth2 token fetch: ";
    private static final String ANSWERED_ERROR = "Refreshing access token returned error";

    // REFUSED is final until an operator signs in again; UNREACHABLE is asked again later.
    public enum Outcome { IN, REFUSED, UNREACHABLE }

    static final List<OauthClient> ACCOUNTS = List.of(OauthClient.TV, OauthClient.VR);

    private final YoutubeAudioSourceManager source;
    private final OauthClient account;
    private final String token;
    private final BooleanSupplier wanted;
    private final ScheduledExecutorService later;
    private long waitSeconds = FIRST_WAIT_SECONDS;
    private int tries;

    // Asked again only while `wanted` holds: the source still in place and the token still the one saved.
    YoutubeSignIn(YoutubeAudioSourceManager source, OauthClient account, String token, BooleanSupplier wanted,
                  ScheduledExecutorService later) {
        this.source = source;
        this.account = account;
        this.token = token;
        this.wanted = wanted;
        this.later = later;
    }

    public static String token(AudioSourceSettings settings, OauthClient account) {
        String token = switch (account) {
            case TV -> settings.oauthRefreshToken();
            case VR -> settings.vrOauthRefreshToken();
            default -> "";
        };
        return Objects.requireNonNullElse(token, "");
    }

    public static YoutubeOauth2Handler handler(YoutubeAudioSourceManager source, OauthClient account) {
        return switch (account) {
            case TV -> source.getOauth2Handler();
            case VR -> source.getVrOauth2Handler();
            default -> null;
        };
    }

    public static String name(OauthClient account) {
        return switch (account) {
            case TV -> "TV";
            case VR -> "Android VR";
            default -> account.name();
        };
    }

    // Whether the source holds a live access token for this token, as a sign-in that went through leaves it.
    boolean done() {
        YoutubeOauth2Handler handler = handler(source, account);
        return handler != null && handler.hasAccessToken() && token.equals(handler.getRefreshToken());
    }

    Outcome attempt() {
        tries++;
        try {
            switch (account) {
                case TV -> source.useOauth2(token, true);
                case VR -> source.useVrOauth2(token, true);
                default -> {
                    return Outcome.REFUSED;
                }
            }
        } catch (LinkageError e) {
            // A newer youtube-source, from an add-on carrying one between releases, may lack the account's call.
            LOGGER.warn("The YouTube library in use cannot sign in to {} ({})", name(account), e.toString());
            return Outcome.REFUSED;
        } catch (RuntimeException e) {
            return failed(e);
        }
        if (tries > 1) LOGGER.info("The server signed in to YouTube ({}) once Google could be reached", name(account));
        return Outcome.IN;
    }

    private Outcome failed(RuntimeException e) {
        if (refused(e)) {
            LOGGER.warn("YouTube refused the server's {} sign-in; sign in again on Server settings ({})",
                    name(account), reason(e));
            return Outcome.REFUSED;
        }
        long wait = waitSeconds;
        waitSeconds = Math.min(LAST_WAIT_SECONDS, wait * 2);
        if (tries == 1) {
            LOGGER.warn("Google could not be reached to sign the server in to YouTube ({}); trying again in {} s ({})",
                    name(account), wait, reason(e));
        } else {
            LOGGER.debug("Google still could not be reached to sign the server in to YouTube ({}) ({})",
                    name(account), reason(e));
        }
        later.schedule(this::retry, wait, TimeUnit.SECONDS);
        return Outcome.UNREACHABLE;
    }

    private void retry() {
        if (wanted.getAsBoolean() && !done()) attempt();
    }

    // Google answered and turned the token down: a 4xx other than a timeout or too many requests, or an error named
    // in its answer. Anything else, a connection that failed or a 5xx, says nothing of the token.
    public static boolean refused(Throwable failure) {
        for (Throwable at = failure; at != null; at = at.getCause() == at ? null : at.getCause()) {
            String message = at.getMessage();
            if (message == null) continue;
            if (message.startsWith(ANSWERED_ERROR)) return true;
            if (message.startsWith(STATUS)) {
                int status = status(message.substring(STATUS.length()));
                return status >= 400 && status < 500 && status != 408 && status != 429;
            }
        }
        return false;
    }

    private static int status(String text) {
        int end = 0;
        while (end < text.length() && Character.isDigit(text.charAt(end))) end++;
        return end == 0 || end > 3 ? -1 : Integer.parseInt(text.substring(0, end));
    }

    private static String reason(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        return root.getClass().getSimpleName() + (root.getMessage() == null ? "" : ": " + root.getMessage());
    }
}
