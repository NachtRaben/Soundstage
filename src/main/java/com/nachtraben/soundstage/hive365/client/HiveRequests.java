package com.nachtraben.soundstage.hive365.client;

import com.nachtraben.soundstage.client.video.ClientDisplayInfo;
import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.core.hive365.FeaturedStation;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;
import com.nachtraben.soundstage.core.hive365.TextRequest;
import com.nachtraben.soundstage.core.hive365.VoteOutcome;
import com.nachtraben.soundstage.core.hive365.VoteRequest;
import com.nachtraben.soundstage.core.hive365.VoteSender;
import com.nachtraben.soundstage.hive365.network.HiveTextC2SPacket;
import com.nachtraben.soundstage.util.PlayerMessage;
import dev.armadeus.armalib.platform.client.ClientNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

// Requests and shoutouts, sent under the player's chosen name or by a server under its own. One in flight per form, and
// after the station takes or recently saw one, none of that form for five minutes, as the app does.
public final class HiveRequests {
    public enum Kind { REQUEST, SHOUTOUT }

    public static final int ARTIST_MAX = TextRequest.MAX_FIELD;
    public static final int TITLE_MAX = TextRequest.MAX_FIELD;
    public static final int MESSAGE_MAX = TextRequest.MAX_MESSAGE;
    // A server that never answers leaves the button sending no longer than this.
    private static final long KEYED_WAIT_MILLIS = 15_000;
    private static final long SEND_LIMIT_MILLIS = KEYED_WAIT_MILLIS + VoteSender.CALL_TIMEOUT.toMillis();
    private static final VoteSender SENDER = new VoteSender("Soundstage-Request");
    private static final Map<Kind, Long> COOLDOWN = new EnumMap<>(Kind.class);
    private static final Map<Kind, Long> SENDING = new EnumMap<>(Kind.class);
    private static long epoch;
    private static long version;

    private HiveRequests() {
    }

    // The one place a Send press arrives, after a press and release on its button while a DJ is live.
    public static void send(BlockPos receiverPos, Kind kind, String first, String second) {
        Minecraft mc = Minecraft.getInstance();
        long now = System.currentTimeMillis();
        ClientDisplayInfo.Info info = ClientDisplayInfo.get(receiverPos);
        StationNowPlaying np = info == null ? null : info.station();
        if (mc.player == null || np == null || !np.live() || sending(kind, now) || waitMillis(kind, now) > 0) return;
        FeaturedStation station = StationVotes.station(np.stationId());
        if (station == null) return;
        TextRequest.Form form = form(kind);
        if (!StationVotes.voteServer().isEmpty()) {
            BlockPos screen = StationVotes.aimedScreen(receiverPos);
            if (screen == null || TextRequest.keyed(station, form, "x", "x", first, second) == null) return;
            SENDING.put(kind, now);
            version++;
            ClientNetwork.sendToServer(new HiveTextC2SPacket(screen, np.stationId(), form, first, second));
            return;
        }
        String name = VoteRequest.name(SoundstageAppearance.get().stationVoteName());
        if (name.isEmpty()) {
            StationVotes.settings(receiverPos, null);
            return;
        }
        CompletableFuture<VoteOutcome> sent = SENDER.send(kind.name(), kind.name(),
                TextRequest.plain(station, form, name, first, second));
        if (sent == null) return;
        SENDING.put(kind, now);
        version++;
        long at = epoch;
        sent.thenAccept(outcome -> mc.execute(() -> {
            if (at == epoch) answer(kind, outcome);
        }));
    }

    public static void answered(String stationId, TextRequest.Form form, VoteOutcome outcome) {
        Kind kind = form == TextRequest.Form.SHOUTOUT ? Kind.SHOUTOUT : Kind.REQUEST;
        if (SENDING.containsKey(kind)) answer(kind, outcome);
    }

    private static void answer(Kind kind, VoteOutcome outcome) {
        SENDING.remove(kind);
        if (outcome.cast()) COOLDOWN.put(kind, System.currentTimeMillis() + TextRequest.COOLDOWN_MILLIS);
        if (outcome == VoteOutcome.VOTED) {
            if (kind == Kind.SHOUTOUT) {
                HiveTvState.message("");
            } else {
                HiveTvState.artist("");
                HiveTvState.title("");
            }
        }
        version++;
        tell(kind, outcome);
    }

    public static boolean sending(Kind kind, long now) {
        Long at = SENDING.get(kind);
        return at != null && now - at <= SEND_LIMIT_MILLIS;
    }

    // The one place a send nobody answered ends: the station page calls it each second it is drawn.
    public static void expire(long now) {
        for (Kind kind : Kind.values()) {
            Long at = SENDING.get(kind);
            if (at == null || now - at <= SEND_LIMIT_MILLIS) continue;
            SENDING.remove(kind);
            version++;
            tell(kind, VoteOutcome.TIMEOUT);
        }
    }

    // How long until this form may be sent again; the button counts it down.
    public static long waitMillis(Kind kind, long now) {
        Long until = COOLDOWN.get(kind);
        return until == null ? 0 : Math.max(0, until - now);
    }

    public static long version() {
        return version;
    }

    public static void clear() {
        COOLDOWN.clear();
        SENDING.clear();
        epoch++;
        version++;
    }

    private static TextRequest.Form form(Kind kind) {
        return kind == Kind.SHOUTOUT ? TextRequest.Form.SHOUTOUT : TextRequest.Form.REQUEST;
    }

    // The station's answer as a short action-bar message, in the wording of the Hive365 apps.
    private static void tell(Kind kind, VoteOutcome outcome) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        String form = kind == Kind.SHOUTOUT ? "shoutout" : "request";
        Component message = switch (outcome) {
            case VOTED -> Component.translatable("gui.soundstage.hive." + form + ".sent");
            case COUNTED -> Component.translatable("gui.soundstage.hive." + form + ".already");
            case NOT_COUNTED -> Component.translatable("gui.soundstage.hive.interact.not_sent");
            default -> Component.translatable("gui.soundstage.hive." + form + ".failed",
                    Component.translatable(switch (outcome) {
                        case SERVER -> "gui.soundstage.vote.cause.server";
                        case TIMEOUT -> "gui.soundstage.vote.cause.timeout";
                        case OFFLINE -> "gui.soundstage.vote.cause.offline";
                        default -> "gui.soundstage.vote.cause.other";
                    }));
        };
        PlayerMessage.actionBar(mc.player, message);
    }
}
