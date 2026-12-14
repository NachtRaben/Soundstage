package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.api.receiver.Broadcast;
import com.nachtraben.soundstage.api.receiver.Loop;
import com.nachtraben.soundstage.api.receiver.Placement;
import com.nachtraben.soundstage.api.receiver.Playback;
import com.nachtraben.soundstage.api.receiver.QueuedTrack;
import com.nachtraben.soundstage.api.receiver.Receiver;
import com.nachtraben.soundstage.api.receiver.StartCause;
import com.nachtraben.soundstage.api.receiver.ReceiverKey;
import com.nachtraben.soundstage.api.receiver.Track;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.block.PartyBoxBlockEntity;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.network.NetworkHandler;
import com.nachtraben.soundstage.network.ReceiverNoticeS2CPacket.Severity;
import com.nachtraben.soundstage.util.WorldAccess;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

// One receiver as the add-on API sees it, read from its block entity and its session at the moment of each call.
public final class ReceiverHandle implements Receiver {
    private final ServerLevel level;
    private final BlockPos pos;
    private final ReceiverKey key;

    ReceiverHandle(ServerLevel level, BlockPos pos, ReceiverKey key) {
        this.level = level;
        this.pos = pos;
        this.key = key;
    }

    ServerLevel level() {
        return level;
    }

    BlockPos pos() {
        return pos;
    }

    @Nullable IAudioReceiver block() {
        return receiver();
    }

    private @Nullable IAudioReceiver receiver() {
        return ReceiverDirectory.isLoaded(level, pos) ? ReceiverDirectory.receiver(level, pos) : null;
    }

    private @Nullable TrackScheduler scheduler() {
        return receiver() == null || !AudioManagerState.created() ? null : AudioManager.get().getScheduler(pos, level);
    }

    @Override
    public ReceiverKey key() {
        return key;
    }

    @Override
    public ReceiverKey where() {
        ReceiverDirectory.onServerThread();
        return ReceiverDirectory.where(level, pos, key);
    }

    @Override
    public boolean partyBox() {
        ReceiverDirectory.onServerThread();
        return WorldAccess.blockEntityIfLoaded(level, pos) instanceof PartyBoxBlockEntity;
    }

    @Override
    public boolean loaded() {
        ReceiverDirectory.onServerThread();
        return receiver() != null;
    }

    @Override
    public UUID owner() {
        ReceiverDirectory.onServerThread();
        IAudioReceiver receiver = receiver();
        return receiver == null ? null : receiver.getOwnerUUID();
    }

    @Override
    public boolean locked() {
        ReceiverDirectory.onServerThread();
        IAudioReceiver receiver = receiver();
        return receiver != null && receiver.isLocked();
    }

    @Override
    public Playback playback() {
        ReceiverDirectory.onServerThread();
        TrackScheduler scheduler = scheduler();
        if (scheduler == null || scheduler.getPlayer().getPlayingTrack() == null && !scheduler.isReclaimed()) {
            return Playback.STOPPED;
        }
        return scheduler.isActivelyPlaying() ? Playback.PLAYING : Playback.PAUSED;
    }

    @Override
    public Track playing() {
        ReceiverDirectory.onServerThread();
        TrackScheduler scheduler = scheduler();
        AudioTrack track = scheduler == null ? null : scheduler.getPlayer().getPlayingTrack();
        return track == null ? null : ApiTracks.of(track, scheduler.addedBy(track));
    }

    // A receiver Soundstage let rest keeps its queue saved; reading the queue wakes it, as opening its page does.
    @Override
    public List<QueuedTrack> queue() {
        ReceiverDirectory.onServerThread();
        IAudioReceiver receiver = receiver();
        if (receiver == null) return List.of();
        TrackScheduler scheduler = scheduler();
        if (scheduler == null && receiver.getQueueData() != null && !receiver.getQueueData().isEmpty()) {
            scheduler = AudioManager.get().wake(pos, level);
        }
        if (scheduler == null) return List.of();
        List<QueuedTrack> out = new ArrayList<>();
        for (TrackScheduler.QueueEntry entry : scheduler.getQueue()) {
            out.add(new QueuedTrack(entry.id(), ApiTracks.of(entry.track(), entry.addedBy())));
        }
        return out;
    }

    @Override
    public Set<UUID> hearers() {
        ReceiverDirectory.onServerThread();
        Set<UUID> out = new LinkedHashSet<>();
        for (ServerPlayer player : audience()) out.add(player.getUUID());
        return out;
    }

    private Set<ServerPlayer> audience() {
        return receiver() == null ? Set.of() : NetworkHandler.audience(level, pos);
    }

    @Override
    public Broadcast broadcast() {
        ReceiverDirectory.onServerThread();
        return ReceiverBroadcasts.tunedTo(this);
    }

    @Override
    public void stop(String reason) {
        ReceiverDirectory.onServerThread();
        TrackScheduler scheduler = scheduler();
        IAudioReceiver receiver = receiver();
        if (scheduler == null || receiver == null) return;
        tell(reason);
        scheduler.stop(false);
        scheduler.persistNow();
        receiver.setPlaying(false);
    }

    @Override
    public void pause(String reason) {
        ReceiverDirectory.onServerThread();
        TrackScheduler scheduler = scheduler();
        IAudioReceiver receiver = receiver();
        if (scheduler == null || receiver == null || !scheduler.isActivelyPlaying()) return;
        tell(reason);
        scheduler.getPlayer().setPaused(true);
        receiver.setPlaying(false);
        scheduler.syncMetadata();
    }

    @Override
    public void resume() {
        ReceiverDirectory.onServerThread();
        IAudioReceiver receiver = receiver();
        if (receiver == null || scheduler() == null && !saved(receiver)) return;
        AudioManager manager = AudioManager.get();
        boolean revived = manager.reviveIfNeeded(pos, level);
        TrackScheduler scheduler = manager.wake(pos, level);
        if (scheduler == null || scheduler.isActivelyPlaying()) return;
        scheduler.clearFailedRun();
        Start how = Start.by(StartCause.ADDON, null);
        if (revived) scheduler.unpauseBy(how);
        else scheduler.resumeBy(true, how);
        receiver.setPlaying(scheduler.isActivelyPlaying());
        scheduler.syncMetadata();
    }

    @Override
    public void skip(String reason) {
        ReceiverDirectory.onServerThread();
        TrackScheduler scheduler = scheduler();
        if (scheduler == null) return;
        tell(reason);
        scheduler.clearFailedRun();
        scheduler.skipBy(Start.by(StartCause.ADDON, null));
        scheduler.persistNow();
    }

    @Override
    public void clearQueue(String reason) {
        ReceiverDirectory.onServerThread();
        IAudioReceiver receiver = receiver();
        if (receiver == null) return;
        TrackScheduler scheduler = scheduler();
        if (scheduler == null) {
            List<String> saved = receiver.getQueueData();
            if (saved == null || saved.isEmpty()) return;
            tell(reason);
            receiver.setQueueData(List.of());
            return;
        }
        if (scheduler.queueSize() == 0) return;
        tell(reason);
        scheduler.clearQueue();
    }

    @Override
    public boolean remove(long entryId, String reason) {
        ReceiverDirectory.onServerThread();
        TrackScheduler scheduler = scheduler();
        if (scheduler == null || !scheduler.removeEntry(entryId)) return false;
        tell(reason);
        return true;
    }

    @Override
    public CompletionStage<List<Track>> add(String link, Placement placement) {
        Objects.requireNonNull(link, "link");
        Objects.requireNonNull(placement, "placement");
        ReceiverDirectory.onServerThread();
        AddonReport report = new AddonReport();
        if (receiver() == null) report.dropped("The receiver is not loaded");
        else AudioManager.get().load(pos, link, level, null, ApiTracks.place(placement), report);
        return report.answer();
    }

    @Override
    public int volume() {
        ReceiverDirectory.onServerThread();
        IAudioReceiver receiver = receiver();
        return receiver == null ? 0 : receiver.getVolume();
    }

    @Override
    public void setVolume(int percent) {
        ReceiverDirectory.onServerThread();
        IAudioReceiver receiver = receiver();
        if (receiver != null) AudioManager.setVolume(receiver, scheduler(), percent);
    }

    @Override
    public long positionMillis() {
        ReceiverDirectory.onServerThread();
        TrackScheduler scheduler = scheduler();
        return scheduler == null ? 0 : Math.max(0, scheduler.position());
    }

    @Override
    public boolean seek(long millis) {
        ReceiverDirectory.onServerThread();
        TrackScheduler scheduler = scheduler();
        IAudioReceiver receiver = receiver();
        if (scheduler == null || receiver == null) return false;
        AudioTrack track = scheduler.getPlayer().getPlayingTrack();
        if (track == null || !track.isSeekable()) return false;
        AudioManager.seek(receiver, scheduler, millis);
        return true;
    }

    @Override
    public Loop loop() {
        ReceiverDirectory.onServerThread();
        IAudioReceiver receiver = receiver();
        return receiver == null ? Loop.OFF : ApiTracks.loop(receiver.getLoopMode());
    }

    @Override
    public void setLoop(Loop loop) {
        Objects.requireNonNull(loop, "loop");
        ReceiverDirectory.onServerThread();
        IAudioReceiver receiver = receiver();
        if (receiver != null) AudioManager.setLoopMode(receiver, scheduler(), ApiTracks.loopMode(loop));
    }

    @Override
    public boolean shuffle() {
        ReceiverDirectory.onServerThread();
        IAudioReceiver receiver = receiver();
        return receiver != null && receiver.isShuffle();
    }

    @Override
    public void setShuffle(boolean shuffle) {
        ReceiverDirectory.onServerThread();
        IAudioReceiver receiver = receiver();
        if (receiver != null) AudioManager.setShuffle(receiver, scheduler(), shuffle);
    }

    // A receiver Soundstage let rest keeps what it played and its queue saved, so it has something to play.
    private static boolean saved(IAudioReceiver receiver) {
        String current = receiver.getCurrentTrackData();
        List<String> queued = receiver.getQueueData();
        return current != null && !current.isEmpty() || queued != null && !queued.isEmpty();
    }

    // The players the receiver's sound reaches read the add-on's reason, on its page when they have it open.
    void tell(@Nullable String reason) {
        PlayerText text = ApiTracks.reasonText(reason);
        if (text == null) return;
        for (ServerPlayer player : audience()) ReceiverNotices.toPlayer(level, pos, player, text, Severity.WARNING);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ReceiverHandle handle && handle.level == level && handle.pos.equals(pos);
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(level) * 31 + pos.hashCode();
    }

    @Override
    public String toString() {
        return "Receiver[" + key + "]";
    }
}
