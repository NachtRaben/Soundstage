package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.OAuthPrompt;
import com.sedmelluq.discord.lavaplayer.tools.JsonBrowser;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.net.ScreenedHttp;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import dev.lavalink.youtube.http.YoutubeOauth2Handler;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;

public final class YoutubeAccount {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    public static final String OUT = "out";
    public static final String CHECKING = "checking";
    public static final String IN = "in";
    public static final String BROKEN = "broken";
    public static final String UNKNOWN = "unknown";

    public static final String NOTE_NOT_REVOKED = "gui.soundstage.server.account.not_revoked";
    public static final String NOTE_YOUTUBE_OFF = "gui.soundstage.server.account.youtube_off";
    public static final String PROBLEM_BUSY = "gui.soundstage.server.account.busy";
    public static final String PROBLEM_EXPIRED = "gui.soundstage.server.account.expired";
    public static final String PROBLEM_DENIED = "gui.soundstage.server.account.denied";
    public static final String PROBLEM_FAILED = "gui.soundstage.server.account.failed";

    private static final String REVOKE = "https://oauth2.googleapis.com/revoke";
    private static final Duration REVOKE_DEADLINE = Duration.ofSeconds(15);
    private static final ScreenedHttp GOOGLE = rules().build();
    private static final long RECHECK_NANOS = 60_000_000_000L;
    private static final long SIGN_IN_LIMIT_NANOS = 15 * 60_000_000_000L;
    // A refused refresh comes back as a 4xx status before the handler reads Google's error field.
    private static final Pattern REFUSED = Pattern.compile("Invalid status code for .*: 4\\d\\d|returned error");

    public record SignIn(UUID player, String address, String code) {}

    // What a sign-in tells whoever started it, on the server thread: the code to enter, then how it ended.
    public interface SignInListener {
        void shown(SignIn signIn);

        // IN when the server signed in, a PROBLEM_ key when it failed, null when it was cancelled.
        void ended(String outcome);

        static SignInListener of(Runnable changed, Consumer<String> failed) {
            return new SignInListener() {
                @Override
                public void shown(SignIn signIn) {
                    changed.run();
                }

                @Override
                public void ended(String outcome) {
                    if (outcome != null && !outcome.equals(IN)) failed.accept(outcome);
                    changed.run();
                }
            };
        }
    }

    private record Flow(UUID player, AtomicBoolean cancelled) {}

    private record Checked(int token, String state, long atNanos) {}

    private static final AtomicBoolean CHECKING_NOW = new AtomicBoolean();
    private static volatile Checked checked;
    private static final Object FLOW_LOCK = new Object();
    private static Flow flow;
    private static volatile SignIn signIn;
    private static volatile boolean notRevoked;

    private YoutubeAccount() {}

    private static String token() {
        return Objects.requireNonNullElse(SoundstageConfig.get().oauthRefreshToken(), "");
    }

    // Built on first use, so the page answers before any receiver has played.
    private static YoutubeAudioSourceManager source() {
        return AudioManager.get().getYoutubeSource();
    }

    private static boolean youtubeOff() {
        return !SoundstageConfig.get().enableYoutube();
    }

    public static String state() {
        String token = token();
        if (token.isEmpty()) return OUT;
        Checked last = checked;
        if (last != null && last.token() == token.hashCode()) return last.state();
        return CHECKING_NOW.get() || !youtubeOff() ? CHECKING : UNKNOWN;
    }

    public static String note() {
        if (notRevoked && token().isEmpty()) return NOTE_NOT_REVOKED;
        return youtubeOff() && !token().isEmpty() ? NOTE_YOUTUBE_OFF : "";
    }

    public static SignIn signIn() {
        return signIn;
    }

    // A fresh access token proves the refresh token works; createNewAccessToken leaves the handler untouched.
    public static void check(boolean force, Runnable changed) {
        String token = token();
        if (token.isEmpty() || youtubeOff()) return;
        YoutubeAudioSourceManager source = source();
        Checked last = checked;
        if (!force && last != null && last.token() == token.hashCode()
                && System.nanoTime() - last.atNanos() < RECHECK_NANOS) {
            return;
        }
        if (!CHECKING_NOW.compareAndSet(false, true)) return;
        YoutubeOauth2Handler handler = source.getOauth2Handler();
        DaemonThreads.create("Soundstage-YouTube-Check", () -> {
            String state;
            try {
                handler.createNewAccessToken(token);
                state = IN;
            } catch (RuntimeException e) {
                state = refused(e) ? BROKEN : UNKNOWN;
                LOGGER.info("The YouTube sign-in check answered {} ({})", state, reason(e));
            } finally {
                CHECKING_NOW.set(false);
            }
            checked = new Checked(token.hashCode(), state, System.nanoTime());
            changed.run();
        }).start();
        changed.run();
    }

    private static boolean refused(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t.getMessage() != null && REFUSED.matcher(t.getMessage()).find()) return true;
        }
        return false;
    }

    private static String reason(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null) root = root.getCause();
        return root.getClass().getSimpleName() + (root.getMessage() == null ? "" : ": " + root.getMessage());
    }

    // One sign-in at a time for the whole server, held from the press, before Google has answered with a code.
    public static String startSignIn(UUID player, MinecraftServer server, SignInListener listener) {
        if (youtubeOff()) return NOTE_YOUTUBE_OFF;
        YoutubeAudioSourceManager source = source();
        Flow mine = new Flow(player, new AtomicBoolean());
        synchronized (FLOW_LOCK) {
            if (flow != null) return flow.player().equals(player) ? null : PROBLEM_BUSY;
            flow = mine;
        }
        AtomicBoolean cancelled = mine.cancelled();
        YoutubeOauth2Handler handler = source.getOauth2Handler();
        DaemonThreads.create("Soundstage-YouTube-SignIn", () -> {
            String outcome = null;
            try {
                JsonBrowser response = handler.fetchDeviceCode();
                String address = response.get("verification_url").text();
                String code = response.get("user_code").text();
                String device = response.get("device_code").text();
                long interval = Math.max(5000, response.get("interval").asLong(0) * 1000);
                if (!OAuthPrompt.isVerificationAddress(address) || code == null
                        || code.length() > OAuthPrompt.MAX_CODE) {
                    outcome = PROBLEM_FAILED;
                    return;
                }
                SignIn shown = new SignIn(player, address, code);
                synchronized (FLOW_LOCK) {
                    if (flow != mine) return;
                    signIn = shown;
                }
                server.execute(() -> listener.shown(shown));
                long deadline = System.nanoTime() + SIGN_IN_LIMIT_NANOS;
                while (!cancelled.get()) {
                    if (System.nanoTime() > deadline) {
                        outcome = PROBLEM_EXPIRED;
                        return;
                    }
                    Thread.sleep(interval);
                    if (cancelled.get()) return;
                    JsonBrowser answer = handler.fetchRefreshToken(device);
                    if (!answer.get("error").isNull()) {
                        String error = answer.get("error").text();
                        if (error.equals("authorization_pending")) continue;
                        if (error.equals("slow_down")) {
                            interval += 5000;
                            continue;
                        }
                        outcome = error.equals("expired_token") ? PROBLEM_EXPIRED
                                : error.equals("access_denied") ? PROBLEM_DENIED : PROBLEM_FAILED;
                        return;
                    }
                    String token = answer.get("refresh_token").text();
                    if (token == null || token.isEmpty()) {
                        outcome = PROBLEM_FAILED;
                        return;
                    }
                    outcome = IN;
                    server.execute(() -> {
                        SoundstageConfig.get().setOauthRefreshToken(token);
                        source.useOauth2(token, true);
                        notRevoked = false;
                        checked = new Checked(token.hashCode(), IN, System.nanoTime());
                        LOGGER.info("The server was signed in to YouTube");
                    });
                    return;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("The YouTube sign-in failed ({})", reason(e));
                outcome = PROBLEM_FAILED;
            } finally {
                synchronized (FLOW_LOCK) {
                    if (flow == mine) {
                        flow = null;
                        signIn = null;
                    }
                }
                String ended = cancelled.get() ? null : outcome;
                server.execute(() -> listener.ended(ended));
            }
        }).start();
        return null;
    }

    public static void cancelSignIn(UUID player) {
        synchronized (FLOW_LOCK) {
            if (flow == null || !flow.player().equals(player)) return;
            flow.cancelled().set(true);
            flow = null;
            signIn = null;
        }
    }

    public static void signOut(MinecraftServer server, Runnable changed) {
        String token = token();
        if (token.isEmpty()) return;
        DaemonThreads.create("Soundstage-YouTube-SignOut", () -> {
            boolean revoked = revoke(token);
            server.execute(() -> {
                if (AudioManagerState.created()) source().getOauth2Handler().setRefreshToken("", true);
                SoundstageConfig.get().setOauthRefreshToken("");
                checked = null;
                notRevoked = !revoked;
                LOGGER.info("The server was signed out of YouTube from Server settings{}",
                        revoked ? "" : "; Google could not be reached to revoke the sign-in");
                changed.run();
            });
        }).start();
    }

    // Google's sign-in host alone, over public addresses, with no redirect followed.
    static ScreenedHttp.Builder rules() {
        return ScreenedHttp.builder().hosts(List.of("oauth2.googleapis.com")).maxRedirects(0)
                .connectTimeout(Duration.ofSeconds(10)).userAgent("Soundstage");
    }

    private static boolean revoke(String token) {
        return revoke(GOOGLE, REVOKE, token);
    }

    static boolean revoke(ScreenedHttp http, String address, String token) {
        byte[] form = ("token=" + URLEncoder.encode(token, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
        try (ScreenedHttp.Response answer = http.request(address)
                .method("POST", form, "application/x-www-form-urlencoded").deadline(REVOKE_DEADLINE).send()) {
            // 400 is Google saying the token is already invalid, which is as signed out as a 200.
            return answer.status() == 200 || answer.status() == 400;
        } catch (IOException e) {
            LOGGER.info("The YouTube sign-in could not be revoked at Google ({})", reason(e));
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public static void forget() {
        synchronized (FLOW_LOCK) {
            if (flow != null) flow.cancelled().set(true);
            flow = null;
            signIn = null;
        }
    }
}
