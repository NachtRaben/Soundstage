package com.nachtraben.soundstage.hive365.client;

import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.client.armaweave.ArmaWeaveScreens;
import com.nachtraben.soundstage.client.armaweave.PageHost;
import com.nachtraben.soundstage.hive365.armaweave.StationSettingsModel;
import com.nachtraben.soundstage.hive365.armaweave.StationTvModel;
import com.nachtraben.soundstage.client.video.ClientDisplayInfo;
import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.core.hive365.FeaturedStation;
import com.nachtraben.soundstage.core.hive365.FeaturedStations;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;
import com.nachtraben.soundstage.core.hive365.StationVote;
import com.nachtraben.soundstage.core.hive365.VoteBook;
import com.nachtraben.soundstage.core.hive365.VoteOutcome;
import com.nachtraben.soundstage.core.hive365.VoteRequest;
import com.nachtraben.soundstage.core.hive365.VoteSender;
import com.nachtraben.soundstage.hive365.network.StationVoteC2SPacket;
import com.nachtraben.soundstage.util.PlayerMessage;
import dev.armadeus.armalib.platform.client.ClientNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

// This player's votes on station displays: sent from this game under the name they chose, or through a server that
// votes for its players under its own name. The book of cast votes is kept in memory only.
public final class StationVotes {
    // A server that never answers leaves the button sending no longer than this.
    private static final long KEYED_WAIT_MILLIS = 15_000;
    private static final VoteSender SENDER = new VoteSender("Soundstage-Vote");
    private static final VoteBook BOOK = new VoteBook();
    private static final int RECENT = 20;
    // This game's delivered votes, newest first, for the You page; kept in memory only, as the book is.
    private static final Deque<StationTvModel.Vote> RECENT_VOTES = new ArrayDeque<>();
    private static int choons;
    private static int poons;

    private static String voteServer = "";
    private static long version;
    private static long epoch;
    private static String keyedKey;
    private static String keyedStation;
    private static StationNowPlaying keyedNp;
    private static StationVote keyedVote;
    private static long keyedAt;

    private StationVotes() {
    }

    public static void press(BlockPos receiverPos, StationVote vote) {
        Minecraft mc = Minecraft.getInstance();
        StationNowPlaying np = station(receiverPos);
        if (np == null || vote == null || mc.player == null) return;
        if (VoteBook.key(np, vote) == null) {
            tell(vote, VoteOutcome.NOT_COUNTED);
            return;
        }
        if (!BOOK.mayPress(np, vote, System.currentTimeMillis())) return;
        FeaturedStation station = station(np.stationId());
        if (station == null) return;
        if (!voteServer.isEmpty()) {
            pressKeyed(receiverPos, np, vote);
            return;
        }
        String name = VoteRequest.name(SoundstageAppearance.get().stationVoteName());
        if (name.isEmpty()) {
            settings(receiverPos, vote);
            return;
        }
        send(np, station, vote, name);
    }

    public static void settings(BlockPos receiverPos, StationVote pending) {
        StationSettingsModel model = nameSheet(receiverPos, pending, PageHost.GAME);
        if (model == null) return;
        ArmaWeaveScreens.show(Component.translatable("gui.soundstage.hive.name.label").getString(),
                StationScreenPage.RESOURCES, "name.html", model, null);
    }

    // With a vote pending, saving the name sends that vote once.
    public static StationSettingsModel nameSheet(BlockPos receiverPos, StationVote pending, PageHost host) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        String account = mc.player.getScoreboardName();
        return new StationSettingsModel(account, voteServer, pending, actionLabel(pending),
                HiveTvState.tokens(), pending == null ? null : () -> {
            StationNowPlaying np = station(receiverPos);
            FeaturedStation station = np == null ? null : station(np.stationId());
            String name = VoteRequest.name(SoundstageAppearance.get().stationVoteName());
            if (station != null && !name.isEmpty() && BOOK.mayPress(np, pending, System.currentTimeMillis())) send(np,
                    station, pending, name);
        }, host);
    }

    private static String actionLabel(StationVote pending) {
        if (pending == null) return "";
        return pending == StationVote.DJFTW ? Component.translatable("gui.soundstage.vote.rate_dj").getString()
                : Component.translatable("gui.soundstage.vote.send_my", brand(pending)).getString();
    }

    private static Component brand(StationVote vote) {
        return Component.translatable("gui.soundstage.card.station." + vote.name().toLowerCase(Locale.ROOT));
    }

    private static void send(StationNowPlaying np, FeaturedStation station, StationVote vote, String name) {
        CompletableFuture<VoteOutcome> sent = SENDER.send(station.id(), station.id() + "|" + vote,
                VoteRequest.plain(station, vote, name));
        if (sent == null) return;
        String key = BOOK.sending(np, vote, System.currentTimeMillis());
        long at = epoch;
        version++;
        sent.thenAccept(outcome -> Minecraft.getInstance().execute(() -> {
            if (at == epoch) answer(key, vote, outcome, np);
        }));
    }

    private static void pressKeyed(BlockPos receiverPos, StationNowPlaying np, StationVote vote) {
        BlockPos screen = aimedScreen(receiverPos);
        if (keyedKey != null || screen == null) return;
        keyedKey = BOOK.sending(np, vote, System.currentTimeMillis());
        keyedNp = np;
        keyedStation = np.stationId();
        keyedVote = vote;
        keyedAt = System.currentTimeMillis();
        version++;
        ClientNetwork.sendToServer(new StationVoteC2SPacket(screen, np.stationId(), vote));
    }

    public static void answered(String stationId, StationVote vote, VoteOutcome outcome) {
        if (keyedKey == null || !stationId.equals(keyedStation) || vote != keyedVote) return;
        String key = keyedKey;
        keyedKey = null;
        answer(key, vote, outcome, keyedNp);
    }

    private static void answer(String key, StationVote vote, VoteOutcome outcome, StationNowPlaying np) {
        BOOK.answered(key, outcome, System.currentTimeMillis());
        if (outcome == VoteOutcome.VOTED && np != null && vote.forSong()) remember(np, vote);
        version++;
        tell(vote, outcome);
    }

    private static void remember(StationNowPlaying np, StationVote vote) {
        if (vote == StationVote.CHOON) choons++;
        else poons++;
        RECENT_VOTES.addFirst(new StationTvModel.Vote(np.title(), np.artist(),
                np.placeholderArt() || np.art().isEmpty() ? "" : np.art(),
                vote == StationVote.CHOON ? "icon:thumbs-up-filled" : "icon:thumbs-down-filled"));
        while (RECENT_VOTES.size() > RECENT) RECENT_VOTES.removeLast();
    }

    public static List<StationTvModel.Vote> recent() {
        return List.copyOf(RECENT_VOTES);
    }

    public static int choons() {
        return choons;
    }

    public static int poons() {
        return poons;
    }

    // The station's answer as a short action-bar message, in the wording of the Hive365 apps' toasts.
    private static void tell(StationVote vote, VoteOutcome outcome) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Component message = switch (outcome) {
            case VOTED -> Component.translatable("gui.soundstage.vote.sent", brand(vote));
            case COUNTED -> Component.translatable("gui.soundstage.vote.already");
            case NOT_COUNTED -> Component.translatable(vote.forSong() ? "gui.soundstage.vote.song_not_counted"
                    : "gui.soundstage.vote.show_not_counted");
            default -> Component.translatable(vote.forSong() ? "gui.soundstage.vote.failed"
                    : "gui.soundstage.vote.rate_failed", Component.translatable(switch (outcome) {
                case SERVER -> "gui.soundstage.vote.cause.server";
                case TIMEOUT -> "gui.soundstage.vote.cause.timeout";
                case OFFLINE -> "gui.soundstage.vote.cause.offline";
                default -> "gui.soundstage.vote.cause.other";
            }));
        };
        PlayerMessage.actionBar(mc.player, message);
    }

    // Changes whenever what the vote buttons show changes, so a page redraws only then.
    public static long stamp(long now) {
        if (keyedKey != null && now - keyedAt > KEYED_WAIT_MILLIS) {
            String key = keyedKey;
            keyedKey = null;
            answer(key, keyedVote, VoteOutcome.TIMEOUT, keyedNp);
        }
        return version;
    }

    public static VoteBook.State look(StationNowPlaying np, StationVote vote, long now) {
        return BOOK.look(np, vote, now);
    }

    public static void voteServer(String name) {
        String n = name == null ? "" : VoteRequest.serverName(name);
        if (!n.equals(voteServer)) {
            voteServer = n;
            version++;
        }
    }

    public static String voteServer() {
        return voteServer;
    }

    public static void clear() {
        BOOK.clear();
        RECENT_VOTES.clear();
        choons = 0;
        poons = 0;
        voteServer = "";
        keyedKey = null;
        epoch++;
        version++;
    }

    private static StationNowPlaying station(BlockPos receiverPos) {
        ClientDisplayInfo.Info info = ClientDisplayInfo.get(receiverPos);
        return info == null ? null : info.station();
    }

    public static FeaturedStation station(String id) {
        return FeaturedStations.byId(id);
    }

    // The display block under the player's aim, for the server to check the vote came from within reach of it.
    static BlockPos aimedScreen(BlockPos receiverPos) {
        Minecraft mc = Minecraft.getInstance();
        Entity camera = mc.getCameraEntity();
        if (camera == null || mc.level == null) return null;
        HitResult hit = camera.pick(StationVote.REACH, 1f, false);
        if (!(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK) return null;
        return mc.level.getBlockEntity(block.getBlockPos()) instanceof ScreenBlockEntity screen
                && receiverPos.equals(screen.getReceiverPos()) ? block.getBlockPos() : null;
    }

}
