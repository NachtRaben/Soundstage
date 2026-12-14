package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.OAuthPrompt;
import com.nachtraben.soundstage.core.YoutubeSignIn;
import com.sedmelluq.discord.lavaplayer.tools.JsonBrowser;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.net.ScreenedHttp;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import dev.lavalink.youtube.http.OauthClient;
import dev.lavalink.youtube.http.YoutubeOauth2Handler;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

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
    public static final String PROBLEM_OTHER_ACCOUNT = "gui.soundstage.server.account.other";
    public static final String PROBLEM_EXPIRED = "gui.soundstage.server.account.expired";
    public static final String PROBLEM_DENIED = "gui.soundstage.server.account.denied";
    public static final String PROBLEM_FAILED = "gui.soundstage.server.account.failed";

    private static final String REVOKE = "https://oauth2.googleapis.com/revoke";
    private static final Duration REVOKE_DEADLINE = Duration.ofSeconds(15);
    private static final ScreenedHttp GOOGLE = rules().build();
    private static final long RECHECK_NANOS = 60_000_000_000L;
    private static final long SIGN_IN_LIMIT_NANOS = 15 * 60_000_000_000L;

    // youtube-source keeps two sign-ins apart, each with its own token: the TV clients' and Android VR's, which needs
    // no player script.
    public enum Account {
        TV, VR;

        public String label() {
            return YoutubeSignIn.name(client());
        }

        String token() {
            return YoutubeSignIn.token(SoundstageConfig.get(), client());
        }

        void store(String token) {
            if (this == TV) {
                SoundstageConfig.get().setOauthRefreshToken(token);
            } else {
                SoundstageConfig.get().setVrOauthRefreshToken(token);
            }
        }

        OauthClient client() {
            return this == TV ? OauthClient.TV : OauthClient.VR;
        }

        YoutubeOauth2Handler handler(YoutubeAudioSourceManager source) {
            return YoutubeSignIn.handler(source, client());
        }
    }

    public record SignIn(UUID player, Account account, String address, String code) {}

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

    private record Flow(UUID player, Account account, AtomicBoolean cancelled) {}

    private record Checked(int token, String state, long atNanos) {}

    // What the server last learned of one account.
    private static final class Known {
        final AtomicBoolean checking = new AtomicBoolean();
        volatile Checked checked;
        volatile boolean notRevoked;
    }

    private static final Map<Account, Known> KNOWN = new EnumMap<>(Map.of(Account.TV, new Known(),
            Account.VR, new Known()));
    private static final Object FLOW_LOCK = new Object();
    private static Flow flow;
    private static volatile SignIn signIn;

    private YoutubeAccount() {}

    // Built on first use, so the page answers before any receiver has played.
    private static YoutubeAudioSourceManager source() {
        return AudioManager.get().getYoutubeSource();
    }

    private static boolean youtubeOff() {
        return !SoundstageConfig.get().enableYoutube();
    }

    // The LAN host is offered a sign-in when the account has no token, or the last check found it refused.
    static boolean wantsSignIn(Account account) {
        String token = account.token();
        Checked last = KNOWN.get(account).checked;
        return wantsSignIn(token, last != null && last.token() == token.hashCode() ? last.state() : null);
    }

    static boolean wantsSignIn(String token, String checked) {
        return token.isEmpty() || BROKEN.equals(checked);
    }

    public static String state(Account account) {
        String token = account.token();
        if (token.isEmpty()) return OUT;
        Known known = KNOWN.get(account);
        Checked last = known.checked;
        String checked = last != null && last.token() == token.hashCode() ? last.state() : null;
        boolean inUse = AudioManagerState.created() && AudioManager.get().youtubeSignedIn(account.client());
        return shown(checked, inUse, known.checking.get(), youtubeOff());
    }

    // Google taking the token is not enough for IN: the source in place must hold an access token from it too, which
    // it lacks while it is still signing in, or when Google could not be reached as it was made.
    static String shown(String checked, boolean sourceSignedIn, boolean checking, boolean youtubeOff) {
        if (checked == null) return checking || !youtubeOff ? CHECKING : UNKNOWN;
        return checked.equals(IN) && !sourceSignedIn ? CHECKING : checked;
    }

    public static String note(Account account) {
        if (KNOWN.get(account).notRevoked && account.token().isEmpty()) return NOTE_NOT_REVOKED;
        return youtubeOff() && !account.token().isEmpty() ? NOTE_YOUTUBE_OFF : "";
    }

    public static SignIn signIn() {
        return signIn;
    }

    // A fresh access token proves the refresh token works; createNewAccessToken leaves the handler untouched.
    public static void check(Account account, boolean force, Runnable changed) {
        String token = account.token();
        if (token.isEmpty() || youtubeOff()) return;
        // Made here, on the server thread, if no receiver has played yet.
        AudioManager.get();
        Known known = KNOWN.get(account);
        Checked last = known.checked;
        if (!force && last != null && last.token() == token.hashCode()
                && System.nanoTime() - last.atNanos() < RECHECK_NANOS) {
            return;
        }
        if (!known.checking.compareAndSet(false, true)) return;
        DaemonThreads.create("Soundstage-YouTube-Check", () -> {
            String state;
            try {
                account.handler(source()).createNewAccessToken(token);
                state = IN;
            } catch (RuntimeException e) {
                state = YoutubeSignIn.refused(e) ? BROKEN : UNKNOWN;
                LOGGER.info("The YouTube {} sign-in check answered {} ({})", account, state, reason(e));
            } finally {
                known.checking.set(false);
            }
            known.checked = new Checked(token.hashCode(), state, System.nanoTime());
            changed.run();
        }).start();
        changed.run();
    }

    private static String reason(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null) root = root.getCause();
        return root.getClass().getSimpleName() + (root.getMessage() == null ? "" : ": " + root.getMessage());
    }

    // One sign-in at a time for the whole server, held from the press, before Google has answered with a code.
    public static String startSignIn(Account account, UUID player, MinecraftServer server, SignInListener listener) {
        if (youtubeOff()) return NOTE_YOUTUBE_OFF;
        // Made here, on the server thread, if no receiver has played yet.
        AudioManager.get();
        Flow mine = new Flow(player, account, new AtomicBoolean());
        synchronized (FLOW_LOCK) {
            Flow running = flow;
            if (running != null) return refusal(running.account(), running.player(), account, player);
            flow = mine;
        }
        AtomicBoolean cancelled = mine.cancelled();
        Known known = KNOWN.get(account);
        DaemonThreads.create("Soundstage-YouTube-SignIn", () -> {
            String outcome = null;
            String granted = null;
            try {
                // Asked of the source in place each time: one replaced during the sign-in is shut down once unused.
                JsonBrowser response = account.handler(source()).fetchDeviceCode();
                String address = response.get("verification_url").text();
                String code = response.get("user_code").text();
                String device = response.get("device_code").text();
                long interval = Math.max(5000, response.get("interval").asLong(0) * 1000);
                if (!OAuthPrompt.isVerificationAddress(address) || code == null
                        || code.length() > OAuthPrompt.MAX_CODE) {
                    outcome = PROBLEM_FAILED;
                    return;
                }
                SignIn shown = new SignIn(player, account, address, code);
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
                    JsonBrowser answer = account.handler(source()).fetchRefreshToken(device);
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
                    granted = token;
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
                String token = granted;
                if (token != null) {
                    server.execute(() -> signedIn(account, known, token, server, listener));
                } else {
                    String told = told(null, cancelled.get(), outcome, null, null);
                    server.execute(() -> listener.ended(told));
                }
            }
        }).start();
        return null;
    }

    private static void signedIn(Account account, Known known, String token, MinecraftServer server,
                                 SignInListener listener) {
        account.store(token);
        known.notRevoked = false;
        known.checked = new Checked(token.hashCode(), IN, System.nanoTime());
        LOGGER.info("The server was signed in to YouTube ({})", account);
        // The source in place signs in on its own thread; whoever signed in is told how that went once it has.
        AudioManager.get().signInYoutube(account.client(), token).whenComplete((taken, failure) ->
                server.execute(() -> {
                    known.checked = new Checked(token.hashCode(), kept(taken, failure), System.nanoTime());
                    listener.ended(told(token, false, IN, taken, failure));
                }));
    }

    // The one thing a sign-in tells whoever started it. A token Google granted counts even when a cancel came after
    // it, and is told by how the source in place took it; without one, a cancel tells nothing.
    static String told(String granted, boolean cancelled, String outcome, YoutubeSignIn.Outcome taken,
                       Throwable failure) {
        if (granted == null) return cancelled ? null : outcome;
        return failure == null && taken != YoutubeSignIn.Outcome.REFUSED ? IN : PROBLEM_FAILED;
    }

    // What the row keeps of a granted token: a source that could not reach Google signs in once it can, so the row
    // reads checking until then; one that failed otherwise leaves the token unchecked.
    static String kept(YoutubeSignIn.Outcome taken, Throwable failure) {
        if (failure != null) return UNKNOWN;
        return taken == YoutubeSignIn.Outcome.REFUSED ? BROKEN : IN;
    }

    // What a second press gets while a sign-in runs: null when it is the same player's own, running again.
    static String refusal(Account running, UUID runningPlayer, Account asked, UUID player) {
        if (running != asked) return PROBLEM_OTHER_ACCOUNT;
        return runningPlayer.equals(player) ? null : PROBLEM_BUSY;
    }

    public static void cancelSignIn(UUID player) {
        synchronized (FLOW_LOCK) {
            if (flow == null || !flow.player().equals(player)) return;
            flow.cancelled().set(true);
            flow = null;
            signIn = null;
        }
    }

    public static void signOut(Account account, MinecraftServer server, Runnable changed) {
        String token = account.token();
        if (token.isEmpty()) return;
        Known known = KNOWN.get(account);
        DaemonThreads.create("Soundstage-YouTube-SignOut", () -> {
            boolean revoked = revoke(token);
            server.execute(() -> {
                // A sign-in another operator finished meanwhile saved a newer token, which stays.
                if (account.token().equals(token)) {
                    account.store("");
                    // Cleared on the source's own thread after any rebuild already signing in with the old token.
                    if (AudioManagerState.created()) AudioManager.get().signOutYoutube(account.client());
                    known.checked = null;
                    known.notRevoked = !revoked;
                    LOGGER.info("The server was signed out of YouTube ({}) from Server settings{}", account,
                            revoked ? "" : "; Google could not be reached to revoke the sign-in");
                } else {
                    LOGGER.info("An earlier YouTube sign-in ({}) was signed out; the newer one stays", account);
                }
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
