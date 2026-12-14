package com.nachtraben.soundstage.audio;

import com.sedmelluq.discord.lavaplayer.player.AudioLoadResultHandler;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;

import static com.sedmelluq.discord.lavaplayer.tools.FriendlyException.Severity.COMMON;

public final class AudioManagerState {

    private AudioManagerState() {}

    private static volatile boolean created;
    // The server whose stop has begun gets no new session and no fetch, so nothing a late task, packet or add-on asks
    // for starts sound the stop can no longer end. Weak, so a closed singleplayer world is not kept.
    private static volatile WeakReference<MinecraftServer> stopped = new WeakReference<>(null);

    static void markCreated() {
        created = true;
    }

    public static void serverStarting() {
        refreshYoutube();
    }

    // A changed client list or cipher service makes a new YouTube source for the videos started after it.
    public static void refreshYoutube() {
        if (created) AudioManager.get().refreshYoutube();
    }

    public static void operatorJoined(ServerPlayer player) {
        if (created) AudioManager.get().youtubeOperatorJoined(player);
    }

    public static boolean created() {
        return created;
    }

    // Marked whether or not any receiver made a manager, which a late start would otherwise build with no mark.
    public static void serverStopping(MinecraftServer server) {
        stopped = new WeakReference<>(server);
        if (created) AudioManager.get().shutdown();
    }

    static boolean stopping(@Nullable MinecraftServer server) {
        return server == null || stopped.get() == server;
    }

    // A fetch for a stopping server is failed at once: its answer could not land.
    static boolean refusesFetch(@Nullable MinecraftServer server, AudioLoadResultHandler handler) {
        if (!stopping(server)) return false;
        handler.loadFailed(new FriendlyException("The server is stopping", COMMON, null));
        return true;
    }

    @Nullable
    public static TrackScheduler scheduler(BlockPos pos, ServerLevel level) {
        return created ? AudioManager.get().getScheduler(pos, level) : null;
    }

    public static void removePlayer(BlockPos pos, ServerLevel level) {
        if (created) AudioManager.get().removePlayer(pos, level);
    }
}
