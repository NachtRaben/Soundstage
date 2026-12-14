package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.addon.ReceiverHooks;
import com.nachtraben.soundstage.api.LiveEnd;
import com.nachtraben.soundstage.api.LiveFeed;
import com.nachtraben.soundstage.api.receiver.Broadcast;
import com.nachtraben.soundstage.api.receiver.Receiver;
import com.nachtraben.soundstage.api.receiver.StartCause;
import com.nachtraben.soundstage.audio.video.PictureFanOut;
import com.nachtraben.soundstage.audio.video.VideoCapableTrack;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.core.AudibleClock;
import com.nachtraben.soundstage.core.TrackText;
import com.nachtraben.soundstage.core.listen.ListenedTrack;
import com.nachtraben.soundstage.util.ServerTasks;
import com.sedmelluq.discord.lavaplayer.player.AudioLoadResultHandler;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.player.event.AudioEventAdapter;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioPlaylist;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackEndReason;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioFrame;
import dev.armadeus.armalib.audio.opus.OpusCodec;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import net.minecraft.server.MinecraftServer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

// One link on many receivers: fetched, decoded and encoded once here, every receiver forwarding the same packets as a
// share's and showing the one picture; an item each listener fetches is tuned on every receiver instead.
final class ReceiverBroadcast implements Broadcast {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    private static final AtomicLong IDS = new AtomicLong();
    // Packets a receiver may fall behind before the oldest are dropped, so every receiver stays on one moment.
    private static final int MAX_BEHIND = 10;

    private final long id = IDS.incrementAndGet();
    private final ReceiverSelection selection;
    private final String link;
    private final BroadcastLife<ReceiverHandle, Member> life = new BroadcastLife<>(ReceiverHooks::later);
    private AudioTrack loaded;
    private boolean listened;
    private AudioPlayer source;
    private PictureFanOut pictures;
    private final RetakeQuestions retakes = new RetakeQuestions();

    private record Stamped(byte[] packet, long sourceMillis) {}

    private final class Member implements LiveFeed, StampedFeed {
        final ReceiverHandle receiver;
        final ArrayDeque<Stamped> packets = new ArrayDeque<>();
        AudioTrack track;
        LiveInputSession session;
        PictureFanOut.Member picture;

        Member(ReceiverHandle receiver) {
            this.receiver = receiver;
        }

        synchronized void offer(byte[] packet, long sourceMillis) {
            if (packets.size() >= MAX_BEHIND) packets.pollFirst();
            packets.addLast(new Stamped(packet, sourceMillis));
        }

        @Override
        public synchronized byte[] poll() {
            Stamped next = packets.pollFirst();
            return next == null ? null : next.packet();
        }

        // Where this receiver plays each packet places the picture on its own timeline.
        @Override
        public synchronized byte[] poll(long playedAtMillis) {
            Stamped next = packets.pollFirst();
            if (next == null) return null;
            if (picture != null) picture.heard(playedAtMillis, next.sourceMillis());
            return next.packet();
        }

        @Override
        public synchronized void rejoin() {
            packets.clear();
        }

        void close(LiveEnd reason) {
            if (session != null) session.end(reason);
            if (picture != null) picture.leave();
        }
    }

    // The source's track ended by itself (its end, a failure, a stall), not by a retake replacing it.
    private final class SourceEnds extends AudioEventAdapter {
        @Override
        public void onTrackEnd(AudioPlayer player, AudioTrack track, AudioTrackEndReason endReason) {
            if (endReason != AudioTrackEndReason.REPLACED) onServer(() -> sourceEnded(track));
        }

        @Override
        public void onTrackStuck(AudioPlayer player, AudioTrack track, long thresholdMs) {
            onServer(() -> sourceEnded(track));
        }
    }

    ReceiverBroadcast(ReceiverSelection selection, String link) {
        this.selection = selection;
        this.link = link;
    }

    void begin() {
        if (!SoundSupport.available()) {
            finish("This server can't play sound on its system");
            return;
        }
        String url = AudioManager.read(link);
        if (url == null || link.isEmpty() || AudioManager.refusal(url) != null) {
            finish("That link is not allowed on this server");
            return;
        }
        MinecraftServer server = ReceiverDirectory.server();
        AudioManager.get().loadForServer(server, url, new AudioLoadResultHandler() {
            @Override
            public void trackLoaded(AudioTrack track) {
                onServer(() -> play(track));
            }

            @Override
            public void playlistLoaded(AudioPlaylist playlist) {
                AudioTrack chosen = playlist.getSelectedTrack() != null ? playlist.getSelectedTrack()
                        : playlist.getTracks().isEmpty() ? null : playlist.getTracks().get(0);
                onServer(() -> {
                    if (chosen == null) finish("Nothing to play was found at that link");
                    else play(chosen);
                });
            }

            @Override
            public void noMatches() {
                onServer(() -> finish("Nothing to play was found at that link"));
            }

            @Override
            public void loadFailed(FriendlyException exception) {
                // A stopping server refuses every fetch, which is no fault of the link.
                if (AudioManagerState.stopping(server)) LOGGER.debug("A broadcast's link was not loaded: {}",
                        exception.getMessage());
                else LOGGER.warn("A broadcast's link could not be loaded: {}", exception.getMessage());
                onServer(() -> finish(BroadcastLife.NOT_PLAYED));
            }
        });
    }

    // Every receiver is tuned in before the source starts; with none tuned in, nothing is fetched.
    private void play(AudioTrack track) {
        if (life.state() != State.STARTING) return;
        loaded = track;
        listened = track instanceof ListenedTrack;
        if (!listened) {
            source = AudioManager.get().createPlayer();
            source.addListener(new SourceEnds());
            if (track instanceof VideoCapableTrack video) {
                pictures = new PictureFanOut(source::isPaused, target -> {
                    if (source.getPlayingTrack() instanceof VideoCapableTrack playing) playing.setPictureTarget(target);
                });
                video.setVideoSink(pictures);
            }
        }
        life.on();
        for (Receiver receiver : selection.receivers()) join((ReceiverHandle) receiver);
        if (life.members().isEmpty()) {
            finish(BroadcastLife.NO_RECEIVER);
            return;
        }
        LOGGER.info("A broadcast of {} began on {} receiver(s)", TrackText.title(track.getInfo()),
                life.members().size());
        if (listened) {
            life.heard(this);
            return;
        }
        source.startTrack(track, false);
        DaemonThreads.create("Soundstage-Broadcast-" + id, this::pump).start();
    }

    boolean wants(ReceiverHandle receiver) {
        return life.wants(receiver) && selection.matches(receiver);
    }

    boolean tunes(ReceiverHandle receiver) {
        Member member = life.member(receiver);
        return member != null && member.receiver.loaded() && playsOurs(member);
    }

    private boolean playsOurs(Member member) {
        TrackScheduler scheduler = AudioManager.get().getScheduler(member.receiver.pos(), member.receiver.level());
        return scheduler != null && member.track != null && scheduler.getPlayer().getPlayingTrack() == member.track;
    }

    // Plays over the receiver's queue as a station does; a gate may refuse it for that receiver alone.
    void join(ReceiverHandle receiver) {
        if (life.state() != State.ON) return;
        TrackScheduler scheduler = AudioManager.get().wake(receiver.pos(), receiver.level());
        if (scheduler == null) return;
        Member member = new Member(receiver);
        AudioTrack track;
        if (listened) {
            track = loaded.makeClone();
        } else {
            AudioTrackInfo info = loaded.getInfo();
            member.session = new LiveInputSession(null, TrackText.title(info), receiver.level(), receiver.pos(),
                    scheduler, member);
            AudioTrackInfo leg = new AudioTrackInfo(TrackText.title(info), TrackText.artist(info), Long.MAX_VALUE,
                    ApiTracks.BROADCAST_PREFIX + id, true, link);
            if (pictures != null) member.picture = pictures.member();
            track = member.picture != null ? new BroadcastPictureTrack(leg, member.session, member.picture)
                    : new LiveInputTrack(leg, member.session);
        }
        member.track = track;
        if (!scheduler.tuneIn(track, new Start(StartCause.BROADCAST, null, null),
                reason -> onServer(() -> left(member, reason)))) {
            if (member.picture != null) member.picture.leave();
            return;
        }
        life.joined(receiver, member);
        IAudioReceiver block = receiver.block();
        if (block != null) block.setPlaying(scheduler.isActivelyPlaying());
    }

    // The receiver moved off its leg (a player's pick, Stop, Skip, a newer broadcast) or went.
    private void left(Member member, LiveEnd reason) {
        if (!life.left(member.receiver, member, reason)) return;
        member.close(reason);
        if (life.deserted()) finish(null);
    }

    private void sourceEnded(AudioTrack track) {
        if (life.state() == State.ENDED) return;
        AudioTrack playing = source.getPlayingTrack();
        if (playing != null && playing != track) return;
        finish(life.sourceEnded());
    }

    private void pump() {
        try (OpusCodec.Encoder encoder = new OpusCodec.Encoder()) {
            long next = System.nanoTime();
            while (life.state() == State.ON) {
                AudioFrame frame = source.provide();
                if (frame != null) {
                    byte[] packet = encoder.encodeBigEndian(frame.getData());
                    long stamp = frame.getTimecode();
                    if (packet != null) {
                        for (Member member : life.members()) member.offer(packet, stamp);
                        life.heard(this);
                    }
                }
                if (pictures != null) {
                    retakes.look(source.getPlayingTrack(), ReceiverDirectory.server(), this::retake);
                }
                next += AudibleClock.FRAME_NANOS;
                long wait = next - System.nanoTime();
                if (wait > 0) LockSupport.parkNanos(wait);
                else if (wait < -10 * AudibleClock.FRAME_NANOS) next = System.nanoTime();
            }
        } catch (RuntimeException e) {
            LOGGER.warn("A broadcast stopped: {}", e.toString());
            onServer(() -> finish(life.sourceEnded()));
        }
    }

    // The picture asks for its copy to start again (a new size, a screen, a changed pass) as a receiver's would; the
    // broadcast's one source does it, and every member's displays follow.
    private void retake(AudioTrack track, boolean surround, VideoCapableTrack.PictureRetake picture) {
        if (life.state() != State.ON || source == null || source.getPlayingTrack() != track) return;
        if (picture == VideoCapableTrack.PictureRetake.SEEK && track.isSeekable()) {
            LOGGER.info("A broadcast starts its copy again for its picture");
            track.setPosition(track.getPosition());
        } else if (picture != VideoCapableTrack.PictureRetake.NONE) {
            LOGGER.info("A broadcast plays its link again from where it is, for its picture");
            AudioTrack again = track.makeClone();
            if (track.isSeekable()) again.setPosition(track.getPosition());
            ((VideoCapableTrack) track).setVideoSink(null);
            ((VideoCapableTrack) again).setPictureTarget(pictures.target());
            ((VideoCapableTrack) again).setVideoSink(pictures);
            source.startTrack(again, false);
        }
    }

    @Override
    public String link() {
        return link;
    }

    @Override
    public State state() {
        return life.state();
    }

    @Override
    public CompletionStage<Broadcast> started() {
        return life.started();
    }

    @Override
    public List<Receiver> receivers() {
        ReceiverDirectory.onServerThread();
        List<Receiver> out = new ArrayList<>();
        for (Member member : life.members()) {
            if (member.receiver.loaded() && playsOurs(member)) out.add(member.receiver);
        }
        return out;
    }

    @Override
    public void end() {
        ReceiverDirectory.onServerThread();
        finish(null);
    }

    // Ends once, on the server thread: each loaded receiver goes back to what it did before.
    void finish(@Nullable String failure) {
        List<Member> out = close(failure);
        if (out != null) for (Member member : out) leave(member);
    }

    // The server stops: nothing starts, and its save keeps what each receiver would go back to. The answer ends the
    // legs, once every receiver has stopped.
    Runnable serverStopping() {
        List<Member> out = close(null);
        if (out == null) return () -> { };
        return () -> ServerStop.each(out, member -> member.close(LiveEnd.SERVER_STOPPING), "ending a broadcast's leg");
    }

    private @Nullable List<Member> close(@Nullable String failure) {
        List<Member> out = life.end(failure);
        if (out == null) return null;
        ReceiverBroadcasts.ended(this);
        if (source != null && source.getPlayingTrack() instanceof VideoCapableTrack video) video.setVideoSink(null);
        if (source != null) source.destroy();
        if (failure == null) LOGGER.info("A broadcast ended");
        else LOGGER.info("A broadcast ended: {}", failure);
        return out;
    }

    private void leave(Member member) {
        if (!member.receiver.loaded()) return;
        TrackScheduler scheduler = AudioManager.get().getScheduler(member.receiver.pos(), member.receiver.level());
        if (scheduler == null) return;
        scheduler.tuneOut(member.track);
        IAudioReceiver block = member.receiver.block();
        if (block != null) block.setPlaying(scheduler.isActivelyPlaying());
        scheduler.persistNow();
    }

    private static void onServer(Runnable task) {
        MinecraftServer server = ReceiverDirectory.server();
        if (server != null) ServerTasks.post(server, task);
    }
}
