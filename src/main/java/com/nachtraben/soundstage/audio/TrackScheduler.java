package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.api.LiveEnd;
import com.nachtraben.soundstage.api.receiver.EndReason;
import com.nachtraben.soundstage.api.receiver.StartCause;
import com.nachtraben.soundstage.audio.video.SoundChoices;
import com.nachtraben.soundstage.audio.video.VideoCapableTrack;
import com.nachtraben.soundstage.audio.video.VideoRelay;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.core.TrackText;
import com.nachtraben.soundstage.core.QueueUndo;
import com.nachtraben.soundstage.core.LoadFailureMessage;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.hive365.StationFeeds;
import com.nachtraben.soundstage.hive365.StationsLibrary;
import com.nachtraben.soundstage.core.QueueLoopPolicy;
import com.nachtraben.soundstage.core.hive365.FeaturedStation;
import com.nachtraben.soundstage.core.hive365.FeaturedStations;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;
import com.nachtraben.soundstage.core.PlayState;
import com.nachtraben.soundstage.core.ShownPosition;
import com.nachtraben.soundstage.core.SourceKey;
import com.nachtraben.soundstage.core.StreamRedial;
import com.nachtraben.soundstage.core.TrackDuration;
import com.nachtraben.soundstage.core.TrackQueue;
import com.nachtraben.soundstage.core.YoutubeThumbnail;
import com.nachtraben.soundstage.core.video.AudioChoice;
import com.nachtraben.soundstage.core.view.ReceiverView;
import com.nachtraben.soundstage.core.video.SubtitleChoice;
import com.nachtraben.soundstage.network.NowPlayingS2CPacket;
import com.nachtraben.soundstage.network.ReceiverNoticeS2CPacket.Severity;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.player.event.AudioEventAdapter;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackEndReason;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.track.TrackMarker;
import com.sedmelluq.discord.lavaplayer.track.TrackMarkerHandler;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Function;

public class TrackScheduler extends AudioEventAdapter {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    public static final class QueueEntry {
        private final TrackQueue.Entry delegate;
        QueueEntry(TrackQueue.Entry delegate) { this.delegate = delegate; }
        public long id() { return delegate.id(); }
        public AudioTrack track() { return delegate.track(); }
        public String encoded() { return delegate.encoded(); }
        public UUID addedBy() { return delegate.addedBy(); }
    }

    @lombok.Getter
    private final AudioPlayer player;

    private final TrackQueue queue;
    private final QueueUndo undo = new QueueUndo();
    private final Function<AudioTrack, String> encoder;
    // A broadcast's leg: the station or share it interrupted, whether the receiver was playing, who is told when the
    // receiver leaves it, and whether how it left is settled yet.
    record Leg(AudioTrack track, @Nullable AudioTrack interrupted, boolean wasPlaying, Consumer<LiveEnd> left,
               AtomicBoolean settled) {
        Leg(AudioTrack track, @Nullable AudioTrack interrupted, boolean wasPlaying, Consumer<LiveEnd> left) {
            this(track, interrupted, wasPlaying, left, new AtomicBoolean());
        }

        // True for the one change or end that settles it; an end that waited for a change the leg did not survive
        // still settles it then, so the broadcast is always told.
        boolean settle() {
            return settled.compareAndSet(false, true);
        }

        // What the receiver goes back to when the broadcast ends; with none, its queue carries on if it was playing.
        @Nullable AudioTrack back() {
            return resumable(interrupted) ? interrupted : null;
        }

        boolean plays() {
            return back() != null || wasPlaying;
        }
    }
    private volatile Leg leg;
    private final ReceiverEvents events;
    private final PlaybackReport report;
    // Refusals in a row, while the queue moves on by itself, after which the receiver stops with the rest queued.
    static final int REFUSALS_BEFORE_STOP = 3;

    private final BlockPos pos;
    private final Home home;
    private final ServerLevel level;
    private final IAudioReceiver receiver;

    @Nullable
    private final VideoRelay videoRelay;

    private final SoundChoices soundChoices =
            new SoundChoices() {
                @Override
                public String language() {
                    return receiver == null ? null : receiver.audioLanguage();
                }

                @Override
                public String trackChoice(String identifier) {
                    return TrackScheduler.this.trackChoice(identifier);
                }

                @Override
                public void offered() {
                    syncMetadata();
                }

                @Override
                public void unread(String identifier) {
                    announceOnce(identifier, "chat.soundstage.track.unread");
                }

                @Override
                public void undecodable(String identifier) {
                    announceOnce(identifier, "chat.soundstage.track.no_sound_decoder");
                }
            };

    private volatile String unreadAnnounced;

    // The player who last started a track or a share here, the one who hears of it when no page is open.
    private volatile UUID starter;

    public UUID starter() {
        return starter;
    }

    public void starter(UUID player) {
        starter = player;
    }

    public void refuse(ServerPlayer player, PlayerText text) {
        if (level != null) ReceiverNotices.toPlayer(level, pos, player, text, Severity.REFUSED);
    }

    // Once for a track, so a repeat or a replay of the same file does not say it again.
    private void announceOnce(String identifier, String key) {
        if (level == null || identifier == null || identifier.equals(unreadAnnounced)) return;
        unreadAnnounced = identifier;
        AudioManager.get().notifyReceiver(pos, level, this, PlayerText.of(key), Severity.WARNING);
    }

    private String trackChoice(String identifier) {
        if (receiver == null || identifier == null) return null;
        String choice = receiver.audioChoices().get(identifier);
        return SubtitleChoice.AUTO.equals(choice) ? null : choice;
    }

    private AudioChoice.Offer audioOffer(AudioTrack track) {
        if (receiver == null || track == null) return null;
        List<AudioChoice.Entry> entries =
                track instanceof VideoCapableTrack video ? video.audioEntries() : null;
        String language = receiver.audioLanguage();
        if ((entries == null || entries.isEmpty()) && language == null) return null;
        return AudioChoice.offer(entries, language,
                trackChoice(track.getIdentifier()));
    }

    // Where a scheduler stands with the game: still its receiver's session, still the current one, and the server
    // thread its saved state and pages are written on. AudioManager answers for the sessions it makes.
    interface Home {
        boolean registered(TrackScheduler scheduler);

        boolean current(TrackScheduler scheduler);

        void onServerThread(Runnable task);
    }

    public TrackScheduler(AudioPlayer player, BlockPos pos, ServerLevel level,
                          IAudioReceiver receiver,
                          @Nullable VideoRelay videoRelay, Function<AudioTrack, String> encoder, Home home) {
        this(player, pos, level, receiver, videoRelay, encoder, ReceiverEvents.NONE, home);
    }

    public TrackScheduler(AudioPlayer player, BlockPos pos, ServerLevel level, IAudioReceiver receiver,
                          @Nullable VideoRelay videoRelay, Function<AudioTrack, String> encoder,
                          ReceiverEvents events, Home home) {
        this.home = home;
        this.events = events;
        this.report = new PlaybackReport(new PlaybackReport.Sink() {
            @Override
            public void started(AudioTrack track, Start start) {
                events.started(track, start);
            }

            @Override
            public void paused(AudioTrack track, Start start) {
                events.paused(track, start == null ? null : start.addedBy());
            }

            @Override
            public void resumed(AudioTrack track, Start start) {
                events.resumed(track, start == null ? null : start.addedBy());
            }

            @Override
            public void ended(AudioTrack track, Start start, EndReason reason) {
                events.ended(track, start == null ? null : start.addedBy(), reason);
            }
        });
        this.player = player;
        this.encoder = encoder;
        this.queue = new TrackQueue(encoder);
        this.pos = pos;
        this.level = level;
        this.receiver = receiver;
        this.videoRelay = videoRelay;
        if (videoRelay != null) videoRelay.followPlay(this::playState, this::heldPosition);
    }

    @Nullable
    public VideoRelay videoRelay() {
        return videoRelay;
    }

    boolean ownsReceiver(IAudioReceiver candidate) {
        return receiver != null && receiver == candidate;
    }

    private volatile int loopMode = 0;

    private volatile boolean currentTrackFailed = false;
    private volatile boolean shuffle = false;
    private volatile long pendingSeek = -1;

    // Every change of track holds this. LavaPlayer reports every event inside its own lock, which a change holding this
    // may be waiting for, so what it reports takes this only when free and is otherwise finished on the server thread.
    private final ReentrantLock transitions = new ReentrantLock();
    // The track the last change moved away from; a natural end handled after that change does not requeue it again.
    private AudioTrack lastLeft;
    // A track that ended while a change held the lock, until the server thread handles it or a change takes it over.
    private volatile AudioTrack ended;

    private volatile String lastAnnouncedIdentifier;

    // "Failure, skip; a run of failures, stop": this many tracks in a row failing before any sound pauses the receiver.
    public static final int FAILED_RUN_STOPS = 3;

    private final AtomicInteger failedInARow =
            new AtomicInteger();

    private volatile String lastFailureDetail = "";
    private volatile String lastFailureSource = SourceKey.UNKNOWN;

    private static String sourceOf(AudioTrack track) {
        return track == null
                ? SourceKey.UNKNOWN
                : SourceKey.forUrl(track.getInfo().uri);
    }

    private static final long SILENT_FAILURE_MILLIS = 3000;

    private volatile AudioTrack windowReachedBy;

    public int getLoopMode() { return loopMode; }
    public void setLoopMode(int mode) { this.loopMode = mode; }
    public boolean isShuffle() { return shuffle; }
    public void setShuffle(boolean shuffle) { this.shuffle = shuffle; }
    public void setPendingSeek(long position) {
        this.pendingSeek = position;
        if (position > 0) {
            shownPosition.seek(position);
        }
    }

    // Where a track went: into the queue, straight to playing, or nowhere (a gate refused it, or the session has gone).
    enum Landed { QUEUED, PLAYING, REFUSED }

    Landed land(AudioTrack track, Start start) {
        if (!isActiveSession()) {
            return Landed.REFUSED;
        }
        UUID addedBy = start.addedBy();
        TrackQueue.Entry entry = null;
        transitions.lock();
        try {
            if (player.getPlayingTrack() == null) {
                if (!admit(track, start)) return Landed.REFUSED;
                player.setPaused(false);
                player.startTrack(track, false);
            } else {
                entry = queue.add(track, addedBy);
            }
        } finally {
            transitions.unlock();
        }
        if (entry != null) events.queued(entry.id(), track, addedBy);
        syncMetadata();
        return entry != null ? Landed.QUEUED : Landed.PLAYING;
    }

    public int queueAll(List<AudioTrack> tracks, @Nullable UUID addedBy) {
        return landAll(tracks, Start.by(StartCause.PLAYER, addedBy));
    }

    // Many tracks at once: an idle receiver asks the gates once, for the first, and a refusal queues none.
    // How many were taken, the one that starts included.
    int landAll(List<AudioTrack> tracks, Start start) {
        if (tracks.isEmpty() || !isActiveSession()) return 0;
        UUID addedBy = start.addedBy();
        List<TrackQueue.Entry> added = new ArrayList<>(tracks.size());
        int from = 0;
        transitions.lock();
        try {
            if (player.getPlayingTrack() == null) {
                if (!admit(tracks.get(0), start)) return 0;
                player.setPaused(false);
                player.startTrack(tracks.get(0), false);
                from = 1;
            }
            for (int i = from; i < tracks.size(); i++) added.add(queue.add(tracks.get(i), addedBy));
        } finally {
            transitions.unlock();
        }
        for (int i = 0; i < added.size(); i++) events.queued(added.get(i).id(), tracks.get(from + i), addedBy);
        syncMetadata();
        return tracks.size();
    }

    // A reclaimed track comes back as the one it was: listeners hear it carry on, and no gate is asked again.
    public void revive(AudioTrack track) {
        transitions.lock();
        try {
            report.carry(track);
            if (!player.startTrack(track, true)) queue.add(track);
        } finally {
            transitions.unlock();
        }
        syncMetadata();
    }

    // A saved receiver comes back as it was left: its track ready at its place with the queue behind it; stopped with
    // its queue; or, saved playing with no track to restore (a share, a track that no longer loads), playing its queue.
    public void restore(@Nullable AudioTrack current, long position, List<TrackQueue.Kept> queued, boolean playing,
                        boolean resumesFirst) {
        transitions.lock();
        try {
            queue.addSaved(queued, resumesFirst && current == null);
            Start restored = new Start(StartCause.RESTORE, null, null);
            if (current != null) {
                // Refused, it waits first in the queue at its place, and the receiver comes back stopped.
                if (player.isPaused() || admit(current, restored)) {
                    if (position > 0) setPendingSeek(position);
                    player.startTrack(current, false);
                } else {
                    if (position > 0 && current.isSeekable()) current.setPosition(position);
                    queue.resumeFirst(current);
                }
            } else if (playing) {
                advance(restored, queue.save(), null, null);
            }
        } finally {
            transitions.unlock();
        }
        syncMetadata();
    }

    Landed landNext(AudioTrack track, boolean now, Start start) {
        if (!isActiveSession()) {
            return Landed.REFUSED;
        }
        UUID addedBy = start.addedBy();
        TrackQueue.Entry entry;
        transitions.lock();
        try {
            if (player.getPlayingTrack() == null) {
                return land(track, start);
            }
            TrackQueue.Saved before = queue.save();
            entry = queue.add(track, addedBy);
            queue.move(entry.id(), 0);
            if (now) {
                // A refused Play now leaves the queue as it was, without the track.
                if (playNow(entry.id(), start.cause(), start.asker())) return Landed.PLAYING;
                queue.restore(before);
                return Landed.REFUSED;
            }
        } finally {
            transitions.unlock();
        }
        events.queued(entry.id(), track, addedBy);
        syncMetadata();
        persistToReceiver();
        return Landed.QUEUED;
    }

    // A featured station or a live share plays over the queue as an app does, and is never one of its entries.
    public static boolean takesOver(AudioTrack track) {
        if (track instanceof LiveInputTrack) return true;
        AudioTrackInfo info = track == null ? null : track.getInfo();
        return info != null && (StationsLibrary.takesOver(info.uri) || StationsLibrary.takesOver(info.identifier));
    }

    // A broadcast's leg is never queue material, whatever kind of track carries it.
    private boolean takesOverHere(@Nullable AudioTrack track) {
        Leg on = leg;
        return takesOver(track) || on != null && track != null && on.track() == track;
    }

    // The track it interrupts goes back to the head of the queue at its place, so the queue carries on once it is gone.
    public boolean takeOver(AudioTrack track, Start start) {
        return takeOver(track, start, null);
    }

    // A broadcast tunes the receiver in as a station does, keeping a station or share it interrupts to go back to; left
    // is told once when the receiver moves off the leg by any way but tuneOut.
    public boolean tuneIn(AudioTrack track, Start start, Consumer<LiveEnd> left) {
        return takeOver(track, start, left);
    }

    // A receiver unloaded, replaced or stopped with the server takes nothing over and asks no gate.
    private boolean takeOver(AudioTrack track, Start start, @Nullable Consumer<LiveEnd> left) {
        Leg replaced = null;
        transitions.lock();
        try {
            if (!isActiveSession() || !admit(track, start)) return false;
            boolean wasPlaying = isActivelyPlaying();
            AudioTrack current = takeCurrent();
            AudioTrack held = takeHeldStream();
            if (current == null) current = held;
            Leg was = leg;
            AudioTrack interrupted = null;
            if (was != null && was.track() == current && was.settle()) {
                replaced = was;
                interrupted = was.interrupted();
            } else if (left != null && resumable(current)) {
                interrupted = current;
            } else if (current != null && !takesOverHere(current)) {
                AudioTrack resume = current.makeClone();
                if (current.isSeekable()) resume.setPosition(heading(current));
                queue.resumeFirst(resume, report.addedBy(current));
            }
            report.ended(current, EndReason.REPLACED);
            leaving(current);
            clearFailedRun();
            leg = left == null ? null : new Leg(track, interrupted, wasPlaying, left);
            if (left == null && interrupted instanceof LiveInputTrack share) {
                share.session().end(movedOff(share, track), false);
            }
            player.setPaused(false);
            player.startTrack(track, false);
        } finally {
            transitions.unlock();
        }
        if (replaced != null) replaced.left().accept(LiveEnd.REPLACED);
        syncMetadata();
        persistToReceiver();
        return true;
    }

    // The broadcast ended: back to the station or share it interrupted, else the queue carries on when the receiver was
    // playing, else it stops with its queue kept. Nothing changes when the receiver already moved off the leg.
    public void tuneOut(AudioTrack track) {
        boolean stops = false;
        AudioTrack dropped = null;
        transitions.lock();
        try {
            Leg was = leg;
            if (was == null || was.track() != track || !was.settle()) return;
            leg = null;
            report.ended(track, EndReason.FINISHED);
            AudioTrack back = was.back() != null ? was.back().makeClone() : null;
            if (back != null && admit(back, new Start(StartCause.RESTORE, null, null))) {
                leaving(track);
                player.setPaused(false);
                player.startTrack(back, false);
            } else {
                dropped = was.interrupted();
                if (was.wasPlaying()) {
                    advance(Start.NEXT, null, null, null);
                } else {
                    stops = true;
                }
            }
        } finally {
            transitions.unlock();
        }
        if (dropped instanceof LiveInputTrack share) share.session().end(LiveEnd.RECEIVER_MOVED_ON);
        if (stops) {
            stop(false);
        } else {
            syncMetadata();
            persistToReceiver();
        }
    }

    // A station, or a player's share still on, that a broadcast may hand back when it ends.
    private static boolean resumable(@Nullable AudioTrack track) {
        if (track instanceof LiveInputTrack share) {
            return share.session().sharer() != null && !share.session().ended();
        }
        return track != null && takesOver(track);
    }

    // The leg's track ended, by Stop, Skip or itself: unless a change settled the leg first, the broadcast is told and
    // a held share let go, even if the leg was replaced meanwhile. From LavaPlayer it waits on the server thread.
    private void legEnded(Leg was, boolean onServer) {
        if (onServer) {
            transitions.lock();
        } else if (!transitions.tryLock()) {
            onServerThread(() -> legEnded(was, true));
            return;
        }
        boolean settles;
        try {
            if (leg == was) leg = null;
            settles = was.settle();
        } finally {
            transitions.unlock();
        }
        if (!settles) return;
        if (was.interrupted() instanceof LiveInputTrack share) share.session().end(LiveEnd.RECEIVER_MOVED_ON);
        was.left().accept(LiveEnd.RECEIVER_MOVED_ON);
    }

    // The playing track, or one that ended while a change held the lock and is not handled yet: the change takes it
    // over.
    private AudioTrack takeCurrent() {
        AudioTrack current = player.getPlayingTrack();
        if (current != null) return current;
        AudioTrack unhandled = ended;
        ended = null;
        return unhandled;
    }

    private void leaving(AudioTrack track) {
        if (track != null) lastLeft = track;
    }

    private QueueEntry pollNext() {
        TrackQueue.Entry next = queue.pollNext(shuffle);
        return next == null ? null : new QueueEntry(next);
    }

    // The next queued track the gates allow, played at once, or a stop. Moving on by itself (before is null) passes a
    // refused track over; a player's move that is refused puts the queue back as before.
    private boolean advance(Start how, @Nullable TrackQueue.Saved before, @Nullable AudioTrack leaving,
                            @Nullable EndReason leftAs) {
        int refused = 0;
        while (true) {
            QueueEntry next = pollNext();
            if (next != null && !admit(next.track(), new Start(how.cause(), how.asker(), next.addedBy()))) {
                if (before != null) {
                    queue.restore(before);
                    return false;
                }
                if (++refused < REFUSALS_BEFORE_STOP) continue;
                next = null;
            }
            if (leaving != null) report.ended(leaving, leftAs);
            leaving(player.getPlayingTrack());
            if (next != null) player.setPaused(false);
            player.startTrack(next == null ? null : next.track(), false);
            return true;
        }
    }

    // A refused next track leaves the current one playing.
    public void skipTrack(@Nullable UUID asker) {
        skipBy(Start.by(StartCause.PLAYER, asker));
    }

    public void skipBy(Start how) {
        transitions.lock();
        try {
            AudioTrack endedBefore = ended;
            AudioTrack heldBefore = heldStream;
            AudioTrack current = takeCurrent();
            AudioTrack held = takeHeldStream();
            if (current == null) current = held;
            UUID addedBy = report.addedBy(current);
            if (loopMode == 1 && current != null && queue.isEmpty() && !takesOverHere(current)) {
                AudioTrack again = current.makeClone();
                if (!admit(again, new Start(how.cause(), how.asker(), addedBy))) {
                    ended = endedBefore;
                    heldStream = heldBefore;
                    return;
                }
                report.ended(current, EndReason.SKIPPED);
                leaving(current);
                player.startTrack(again, false);
                player.setPaused(false);
                syncMetadata();
                return;
            }
            TrackQueue.Saved before = queue.save();
            requeueCurrent(current, addedBy,
                    QueueLoopPolicy.Transition.SKIPPED);
            if (!advance(how, before, current, EndReason.SKIPPED)) {
                ended = endedBefore;
                heldStream = heldBefore;
                return;
            }
            leaving(current);
        } finally {
            transitions.unlock();
        }
        syncMetadata();
    }

    private void requeueCurrent(AudioTrack track, @Nullable UUID addedBy,
                                QueueLoopPolicy.Transition transition) {
        if (track != null && !takesOverHere(track) && QueueLoopPolicy.shouldRequeue(loopMode == 2, transition)) {
            queue.addNextRound(track.makeClone(), addedBy);
        }
    }

    // keepPicture: the relay keeps the room's picture place for the new run, and the encoder hears it as a restart.
    private void replay(boolean keepPicture, boolean retake) {
        transitions.lock();
        try {
            AudioTrack current = player.getPlayingTrack();
            if (current != null && !(current instanceof LiveInputTrack)) {
                AudioTrack again = current.makeClone();
                if (current.isSeekable()) again.setPosition(heading(current));
                leaving(current);
                report.carry(again);
                if (keepPicture) {
                    jumps.restartRequested(retake);
                    if (videoRelay != null) videoRelay.carryPlace(current);
                }
                player.startTrack(again, false);
            }
        } finally {
            transitions.unlock();
        }
        syncMetadata();
    }

    // A track that can carry no picture plays on untouched when the picture is turned on or off.
    public void replayForPicture() {
        if (player.getPlayingTrack() instanceof VideoCapableTrack) replay(false, false);
        else syncMetadata();
    }

    // A player's change to the queue that Undo can take back: the token naming it, or 0 when the queue is as it was.
    public long undoable(UUID by, Runnable change) {
        transitions.lock();
        try {
            TrackQueue.Saved before = queue.save();
            change.run();
            return undo.offer(before, queue.revision(), by, System.nanoTime());
        } finally {
            transitions.unlock();
        }
    }

    public QueueUndo.Outcome undo(long token, UUID player) {
        QueueUndo.Outcome outcome;
        transitions.lock();
        try {
            QueueUndo.Taken taken = undo.take(token, player, queue.revision(), System.nanoTime());
            outcome = taken.outcome();
            if (outcome == QueueUndo.Outcome.RESTORED) queue.restore(taken.saved());
        } finally {
            transitions.unlock();
        }
        if (outcome == QueueUndo.Outcome.RESTORED) {
            syncMetadata();
            persistToReceiver();
        }
        return outcome;
    }

    public void expireUndo(long now) {
        undo.expire(now);
    }

    public void clearQueue() {
        queue.clear();
        syncMetadata();
        persistToReceiver();
    }

    public boolean moveEntry(long entryId, int targetIndex) {
        if (!queue.move(entryId, targetIndex)) return false;
        syncMetadata();
        persistToReceiver();
        return true;
    }

    public boolean removeEntry(long entryId) {
        if (!queue.remove(entryId)) return false;
        syncMetadata();
        persistToReceiver();
        return true;
    }

    public boolean playNow(long entryId, @Nullable UUID asker) {
        return playNow(entryId, StartCause.PLAYER, asker);
    }

    // A refused track stays queued where it was, and the current one plays on.
    private boolean playNow(long entryId, StartCause cause, @Nullable UUID asker) {
        transitions.lock();
        try {
            TrackQueue.Saved before = queue.save();
            TrackQueue.Entry target = queue.take(entryId);
            if (target == null) return false;
            if (!admit(target.track(), new Start(cause, asker, target.addedBy()))) {
                queue.restore(before);
                return false;
            }
            AudioTrack current = takeCurrent();
            requeueCurrent(current, report.addedBy(current),
                    QueueLoopPolicy.Transition.PLAY_NOW);
            report.ended(current, EndReason.REPLACED);
            leaving(current);
            clearFailedRun();
            player.setPaused(false);
            player.startTrack(target.track(), false);
        } finally {
            transitions.unlock();
        }
        syncMetadata();
        persistToReceiver();
        return true;
    }

    private final ShownPosition shownPosition = new ShownPosition();

    // Who asked for a jump decides whether the sound waits for the picture: a user's jump does, the server's retake
    // not.
    public interface JumpListener {
        void seekRequested(long position, boolean retake);

        void restartRequested(boolean retake);

        // A track started or the player was unpaused: an encoder waiting with nothing to play goes on at once.
        default void playable() {
        }

        // Stop, or a cancelled share: the listeners drop the sound they hold instead of playing it out.
        default void cutRequested() {
        }
    }

    private static final JumpListener NO_JUMPS = new JumpListener() {
        @Override
        public void seekRequested(long position, boolean retake) {
        }

        @Override
        public void restartRequested(boolean retake) {
        }
    };

    private volatile JumpListener jumps = NO_JUMPS;

    public void attach(AudioEncoder encoder) {
        jumps = encoder;
        encoder.setShownPosition(shownPosition);
    }

    public PlayState playState() {
        return PlayState.of(player.getPlayingTrack() != null, player.isPaused(), shownPosition.waiting());
    }

    public long heldPosition() {
        return shownPosition.waiting() ? shownPosition.shown(0) : -1;
    }

    // Clamped to the track's length: a target past the end yields no frame near it, and its mute would never end.
    public long seek(long position) {
        AudioTrack track = player.getPlayingTrack();
        long target = track != null && TrackDuration.isKnown(track.getDuration())
                ? Math.min(position, track.getDuration()) : position;
        seek(target, false);
        return target;
    }

    // Where a restart resumes: a seek's target until its sound plays, since the track reports its last frame until
    // then.
    private long heading(AudioTrack track) {
        return shownPosition.shown(track.getPosition());
    }

    private void seek(long position, boolean retake) {
        AudioTrack track = player.getPlayingTrack();
        if (track != null && track.isSeekable()) {
            jumps.seekRequested(position, retake);
            if (videoRelay != null) videoRelay.seeking(track);
            shownPosition.seek(position);
            track.setPosition(position);
            syncMetadata();
        }
    }

    public boolean chooseAudio(String choice) {
        AudioTrack track = player.getPlayingTrack();
        AudioChoice.Offer offer = audioOffer(track);
        if (!AudioChoice.accepts(offer, choice)) return false;
        String memoryKey = track.getIdentifier();
        if (choice.equals(AudioChoice.DEFAULT)) {
            receiver.setAudioLanguage(null);
            receiver.audioChoices().put(memoryKey, SubtitleChoice.AUTO);
        } else if (choice.startsWith(AudioChoice.LANGUAGE)) {
            receiver.setAudioLanguage(choice.substring(AudioChoice.LANGUAGE.length()));
            receiver.audioChoices().put(memoryKey, SubtitleChoice.AUTO);
        } else {
            receiver.audioChoices().put(memoryKey, choice);
        }
        VideoCapableTrack.PictureRetake retake =
                track instanceof VideoCapableTrack video
                        ? video.applyAudio() : VideoCapableTrack.PictureRetake.NONE;
        if (retake == VideoCapableTrack.PictureRetake.REPLAY) {
            LOGGER.info("Receiver {} plays its track again from where it is, in the audio chosen",
                    pos.toShortString());
            replay(true, false);
            return true;
        }
        if (retake == VideoCapableTrack.PictureRetake.SEEK && track.isSeekable()) {
            LOGGER.info("Receiver {} starts its copy again in the audio chosen", pos.toShortString());
            seek(heading(track));
            return true;
        }
        syncMetadata();
        return true;
    }


    public void retake(boolean surround, VideoCapableTrack.PictureRetake picture) {
        AudioTrack track = player.getPlayingTrack();
        if (track == null) return;
        if (picture == VideoCapableTrack.PictureRetake.REPLAY) {
            LOGGER.info("Receiver {} plays its track again from where it is, for its picture",
                    pos.toShortString());
            replay(true, true);
            return;
        }
        if (!track.isSeekable()) return;
        boolean display = picture == VideoCapableTrack.PictureRetake.SEEK;
        LOGGER.info("Receiver {} starts its copy again for {}", pos.toShortString(),
                display && surround ? "its picture and speakers linked part-way" : display ? "its picture"
                        : "speakers linked part-way");
        seek(heading(track), true);
    }

    private long reportedPosition(AudioTrack track) {
        return shownPosition.shown(track.getPosition());
    }

    // Where the playing or paused track is as players are shown it; 0 when nothing plays.
    long position() {
        AudioTrack track = player.getPlayingTrack();
        return track == null ? 0 : reportedPosition(track);
    }

    public void stop() {
        stop(true);
    }

    // A cancelled share is replaced at once by what it interrupted, or by silence, so none of its buffered sound plays
    // out; a newer track on the receiver is left playing, and the share's own end, if late, moves nothing again.
    void cutShare(LiveInputSession share) {
        onServerThread(() -> {
            transitions.lock();
            try {
                if (!isActiveSession()) return;
                if (!(player.getPlayingTrack() instanceof LiveInputTrack now) || now.session() != share) return;
                advance(Start.NEXT, null, now, EndReason.STOPPED);
                leaving(now);
            } finally {
                transitions.unlock();
            }
            jumps.cutRequested();
            syncMetadata();
        });
    }

    // Stop over an ordinary track ends it and, when clearsQueue, its queue; over a takeover, or with nothing on, the
    // queue stays.
    public void stop(boolean clearsQueue) {
        transitions.lock();
        try {
            AudioTrack current = takeCurrent();
            boolean ordinary = (current != null || reclaimed || heldStream != null) && !takeoverOn(current);
            report.ended(report.current(), EndReason.STOPPED);
            leaving(current);
            if (ordinary && clearsQueue) queue.clear();
            player.stopTrack();
        } finally {
            transitions.unlock();
        }
        jumps.cutRequested();
        player.setPaused(false);
        reclaimed = false;
        reclaimedTrack = null;
        heldStream = null;
        if (videoRelay != null) videoRelay.endPicture();
        shownPosition.clear();
        syncMetadata();
    }

    public void resume(boolean byPlayer) {
        resume(byPlayer, null);
    }

    // A player's Play takes a live stream back to its live edge; the game's own unpause carries on with what it holds.
    // False when a gate refuses a track not yet heard here (one restored paused), which then stays paused.
    public boolean resume(boolean byPlayer, @Nullable UUID asker) {
        return resumeBy(byPlayer, Start.by(StartCause.PLAYER, asker));
    }

    public boolean resumeBy(boolean byPlayer, Start how) {
        transitions.lock();
        try {
            AudioTrack held = heldStream;
            AudioTrack current = player.getPlayingTrack();
            if (!admitUnheard(held != null ? held : current, how)) return false;
            takeHeldStream();
            player.setPaused(false);
            if (held != null) {
                leaving(current);
                report.carry(held);
                player.startTrack(held, false);
            } else if (byPlayer && current != null && current.getInfo().isStream) {
                leaving(current);
                AudioTrack edge = current.makeClone();
                report.carry(edge);
                player.startTrack(edge, false);
            } else if (byPlayer && current == null && !queue.isEmpty()) {
                advance(how, queue.save(), null, null);
            }
        } finally {
            transitions.unlock();
        }
        syncMetadata();
        return true;
    }

    // Unpauses what the player holds, asking the gates first when it was never heard here.
    public boolean unpause(@Nullable UUID asker) {
        return unpauseBy(Start.by(StartCause.PLAYER, asker));
    }

    public boolean unpauseBy(Start how) {
        transitions.lock();
        try {
            if (!admitUnheard(player.getPlayingTrack(), how)) return false;
            player.setPaused(false);
            return true;
        } finally {
            transitions.unlock();
        }
    }

    private boolean admitUnheard(@Nullable AudioTrack track, Start how) {
        return track == null || report.heard(track)
                || admit(track, new Start(how.cause(), how.asker(), report.addedBy(track)));
    }

    // The one place every start asks the add-ons' gates; a refusal is told to the player who asked, else to the page.
    private boolean admit(AudioTrack track, Start start) {
        PlayerText refused = events.refusal(track, start);
        if (refused == null) {
            report.starting(track, start);
            return true;
        }
        LOGGER.info("Receiver at {} did not start a track: an add-on refused it ({})", pos, start.cause());
        events.refused(this, start, refused);
        return false;
    }

    // Who added the track listeners know as playing now, or null.
    public @Nullable UUID addedBy(@Nullable AudioTrack track) {
        return report.addedBy(track);
    }

    public List<QueueEntry> getQueue() {
        List<QueueEntry> out = new ArrayList<>();
        for (TrackQueue.Entry e : queue.snapshot()) out.add(new QueueEntry(e));
        return out;
    }

    @Override
    public void onTrackEnd(AudioPlayer player, AudioTrack track, AudioTrackEndReason endReason) {
        if (!isActiveSession()) {
            return;
        }
        FriendlyException endedBy = track instanceof VideoCapableTrack video ? video.endedBy() : null;
        if (endedBy != null && !currentTrackFailed) trackFailed(track, endedBy);
        LOGGER.info("Receiver at {} track ended: reason={} mayStartNext={} loop={} failed={} queue={} position={} "
                        + "paused={}", pos, endReason, endReason.mayStartNext, loopMode, currentTrackFailed,
                queue.size(), track == null ? -1 : track.getPosition(), player.isPaused());

        Leg on = leg;
        if (on != null && on.track() == track) legEnded(on, false);
        if (videoRelay != null) videoRelay.detach(track, endReason == AudioTrackEndReason.CLEANUP);
        leaveStation();

        if (track instanceof LiveInputTrack share) {
            shareLeft(share, endReason);
        } else if (endReason == AudioTrackEndReason.CLEANUP) {
            reclaimed = true;
            persistSnapshot(track);
            return;
        }

        if (!endReason.mayStartNext) {
            report.ended(track, endReason == AudioTrackEndReason.REPLACED ? EndReason.REPLACED : EndReason.STOPPED);
            syncMetadata();
            persistToReceiver();
            return;
        }
        if (transitions.tryLock()) {
            try {
                afterEnd(track, endReason);
            } finally {
                transitions.unlock();
            }
            return;
        }
        ended = track;
        onServerThread(() -> afterEndLate(track, endReason));
    }

    // A track that ended while a change held the lock: that change may have moved on from it already.
    private void afterEndLate(AudioTrack track, AudioTrackEndReason endReason) {
        transitions.lock();
        try {
            if (!isActiveSession() || ended != track) return;
            ended = null;
            if (lastLeft == track) {
                report.ended(track, EndReason.FINISHED);
                return;
            }
            if (player.getPlayingTrack() == null) {
                afterEnd(track, endReason);
                return;
            }
            UUID addedBy = report.addedBy(track);
            report.ended(track, EndReason.FINISHED);
            requeueCurrent(track, addedBy, QueueLoopPolicy.Transition.FINISHED);
        } finally {
            transitions.unlock();
        }
        syncMetadata();
        persistToReceiver();
    }

    private void afterEnd(AudioTrack track, AudioTrackEndReason endReason) {
        // A share is never a failure, redialled, repeated or requeued: what it interrupted carries on.
        if (track instanceof LiveInputTrack) {
            report.ended(track, endReason == AudioTrackEndReason.LOAD_FAILED ? EndReason.FAILED : EndReason.FINISHED);
            advance(Start.NEXT, null, null, null);
            syncMetadata();
            persistToReceiver();
            return;
        }
        long playedTime = track == null ? 0 : Math.max(0, track.getPosition());
        if (track != null && track == windowReachedBy) playedTime = Math.max(playedTime, SILENT_FAILURE_MILLIS);
        // What the source says it is: a file whose length is unknown ends like a file, and is not dialled again.
        boolean live = track != null && track.getInfo().isStream;
        boolean endedEarly = endReason == AudioTrackEndReason.FINISHED
                && track != null
                && playedTime < SILENT_FAILURE_MILLIS
                && (live || track.getDuration() > SILENT_FAILURE_MILLIS);

        boolean failedBeforeAudio = endedEarly || endReason == AudioTrackEndReason.LOAD_FAILED;
        if (failedBeforeAudio && !currentTrackFailed) {
            noteFailure(sourceOf(track), endedEarly
                    ? "Tracks are ending immediately without playing."
                    : "A track failed before it played.");
        }

        boolean failed = currentTrackFailed || failedBeforeAudio;
        if (playedTime >= SILENT_FAILURE_MILLIS) {
            failedInARow.set(0);
        } else if (failed && failedInARow.incrementAndGet() >= FAILED_RUN_STOPS) {
            currentTrackFailed = false;
            report.ended(track, EndReason.FAILED);
            stopAfterFailedRun();
            persistToReceiver();
            return;
        }

        if (track != null && StreamRedial.shouldRedial(
                live, playedTime, SILENT_FAILURE_MILLIS)) {
            currentTrackFailed = false;
            AudioTrack again = track.makeClone();
            report.carry(again);
            if (player.isPaused()) {
                heldStream = again;
                persistSnapshot(track);
                LOGGER.info("Receiver at {} holding live stream for resume after {} ms (reason={})",
                        pos, playedTime, endReason);
            } else {
                LOGGER.info("Receiver at {} reconnecting live stream after {} ms of playback (reason={})",
                        pos, playedTime, endReason);
                player.startTrack(again, false);
                player.setPaused(false);
            }
            syncMetadata();
            persistToReceiver();
            return;
        }

        currentTrackFailed = false;
        UUID addedBy = report.addedBy(track);
        report.ended(track, failed ? EndReason.FAILED : EndReason.FINISHED);

        AudioTrack again = loopMode == 1 && !failed ? track.makeClone() : null;
        if (again != null && admit(again, new Start(StartCause.NEXT, null, addedBy))) {
            player.startTrack(again, false);
        } else if (loopMode == 1) {
            if (failed && level != null) {
                AudioManager.get().notifyReceiver(pos, level, this,
                        PlayerText.of("chat.soundstage.track.skipping_repeat"), Severity.WARNING);
            }
            advance(Start.NEXT, null, null, null);
            syncMetadata();
        } else {
            if (failed && level != null) {
                AudioManager.get().notifyReceiver(pos, level, this,
                        PlayerText.of("chat.soundstage.track.skipped"), Severity.WARNING);
            }
            requeueCurrent(track, addedBy, failed
                    ? QueueLoopPolicy.Transition.FAILED
                    : QueueLoopPolicy.Transition.FINISHED);
            advance(Start.NEXT, null, null, null);
            syncMetadata();
        }
        persistToReceiver();
    }

    // A share's track ended: its session ends with it unless a clone of it plays on or a broadcast holds it.
    private void shareLeft(LiveInputTrack share, AudioTrackEndReason endReason) {
        currentTrackFailed = false;
        if (endReason == AudioTrackEndReason.CLEANUP) {
            share.session().end(LiveEnd.PAUSED);
        } else if (!(player.getPlayingTrack() instanceof LiveInputTrack now
                && now.session() == share.session()) && !held(share)) {
            share.session().end(movedOff(share, player.getPlayingTrack()), false);
        }
    }

    // A share the receiver moved off ends as replaced when what it moved to is its own sharer's newer share.
    private static LiveEnd movedOff(LiveInputTrack share, @Nullable AudioTrack next) {
        UUID sharer = share.session().sharer();
        return sharer != null && next instanceof LiveInputTrack newer && newer.session() != share.session()
                && sharer.equals(newer.session().sharer()) ? LiveEnd.REPLACED : LiveEnd.RECEIVER_MOVED_ON;
    }

    // A share a broadcast's leg interrupted stays on, to be handed back when the broadcast ends.
    private boolean held(LiveInputTrack share) {
        Leg on = leg;
        return on != null && on.interrupted() instanceof LiveInputTrack kept && kept.session() == share.session();
    }

    @Override
    public void onTrackException(AudioPlayer player, AudioTrack track,
                                 FriendlyException exception) {
        if (!isActiveSession()) {
            return;
        }
        boolean playing = track == player.getPlayingTrack();
        if (playing && !(track instanceof LiveInputTrack)) {
            trackFailed(track, exception);
            return;
        }
        // Counted as it ended when the track told its failure then: LavaPlayer can end a track before saying why.
        if (!playing && track instanceof VideoCapableTrack video && video.endedBy() == exception) return;
        String detail = detail(exception);
        if (level != null) AudioManager.get().youtubeFailed(level.getServer(), sourceOf(track), detail);
        if (playing) return;
        lastFailureSource = sourceOf(track);
        lastFailureDetail = "Playback failed: " + detail;
    }

    private void trackFailed(AudioTrack track, FriendlyException exception) {
        String detail = detail(exception);
        if (level != null) AudioManager.get().youtubeFailed(level.getServer(), sourceOf(track), detail);
        currentTrackFailed = true;
        noteFailure(sourceOf(track), "Playback failed: " + detail);
        syncMetadata();
    }

    private static String detail(FriendlyException exception) {
        return exception.getMessage() == null ? "unknown error" : exception.getMessage();
    }

    @Override
    public void onTrackStuck(AudioPlayer player, AudioTrack track, long thresholdMs) {
        if (!isActiveSession() || track instanceof LiveInputTrack) {
            return;
        }
        currentTrackFailed = true;
        noteFailure(sourceOf(track), "A track stopped responding and was skipped.");
        syncMetadata();
    }

    // What the failed-run notice names as the last failure.
    private void noteFailure(String source, String detail) {
        lastFailureSource = source;
        lastFailureDetail = detail;
    }

    private void stopAfterFailedRun() {
        failedInARow.set(0);
        player.setPaused(true);
        String detail = lastFailureDetail;
        LOGGER.warn("Receiver at {} stopped after {} tracks in a row failed to play; the last: {}", pos,
                FAILED_RUN_STOPS, detail);
        if (level != null) {
            AudioManager.get().notifyReceiver(pos, level, this, PlayerText.of("chat.soundstage.track.stopped",
                    FAILED_RUN_STOPS,
                    ReceiverNotices.reason(LoadFailureMessage.forPlayer(lastFailureSource, detail))),
                    Severity.REFUSED);
        }
        syncMetadata();
    }

    // A deliberate action starts the count of failures in a row again.
    public void clearFailedRun() {
        failedInARow.set(0);
    }

    public int queueSize() {
        return queue.size();
    }

    @Override
    public void onTrackStart(AudioPlayer player, AudioTrack track) {
        if (!isActiveSession()) {
            return;
        }
        report.started(track, player.isPaused());
        if (track instanceof VideoCapableTrack video) {
            video.setSoundChoices(soundChoices);
        }
        if (videoRelay != null) videoRelay.attach(track, artworkFor(track));
        followStation(track);
        track.addMarker(new TrackMarker(SILENT_FAILURE_MILLIS, state -> {
            if (state == TrackMarkerHandler.MarkerState.REACHED
                    || state == TrackMarkerHandler.MarkerState.BYPASSED
                    || state == TrackMarkerHandler.MarkerState.LATE) {
                windowReachedBy = track;
            }
        }));
        reclaimed = false;
        reclaimedTrack = null;
        heldStream = null;
        currentTrackFailed = false;
        LOGGER.info("Receiver at {} track started: {} (seekable={}, pendingSeek={})",
                pos, track.getInfo().title, track.isSeekable(), pendingSeek);
        shownPosition.seek(pendingSeek >= 0 && track.isSeekable() ? pendingSeek : track.getPosition());
        if (pendingSeek >= 0) {
            if (track.isSeekable()) track.setPosition(pendingSeek);
            pendingSeek = -1;
        }
        syncMetadata();
        persistToReceiver();
        announceIfChanged(track);
        jumps.playable();
    }

    @Override
    public void onPlayerPause(AudioPlayer player) {
        if (isActiveSession()) report.pausedNow();
    }

    @Override
    public void onPlayerResume(AudioPlayer player) {
        if (isActiveSession()) report.resumedNow();
        jumps.playable();
    }

    // Whether a station or share is on in place of the queue, asked of what holds the receiver's place: the playing
    // track, a held stream, or the track the game reclaimed while paused, which leaves no current one.
    private boolean takeoverOn(@Nullable AudioTrack current) {
        if (current != null) return takesOverHere(current);
        AudioTrack held = heldStream;
        if (held != null) return takesOverHere(held);
        ReclaimedTrack gone = reclaimedTrack;
        return reclaimed && gone != null && gone.takesOver();
    }

    private void announceIfChanged(AudioTrack track) {
        if (track == null || player.isPaused() || track == stationTrack) return;
        String identifier = track.getIdentifier();
        if (identifier != null && identifier.equals(lastAnnouncedIdentifier)) return;
        lastAnnouncedIdentifier = identifier;
        broadcastNowPlaying(track);
    }

    private void broadcastNowPlaying(AudioTrack track) {
        if (level == null || track == null) return;
        AudioTrackInfo info = track.getInfo();
        NowPlayingS2CPacket packet =
                new NowPlayingS2CPacket(pos, TrackText.title(info), TrackText.artist(info), artworkFor(track));
        AudioManager.get().broadcastToNearby(pos, level, this,
                player -> Network.sendToPlayer(player, packet));
    }

    private volatile StationFeeds.Subscription stationFeed;
    private volatile AudioTrack stationTrack;
    private volatile StationNowPlaying stationNow;
    private volatile long stationAt;
    private volatile FeaturedStation stationFollowed;

    public FeaturedStation featuredStation() {
        return stationTrack == null ? null : stationFollowed;
    }

    private void followStation(AudioTrack track) {
        leaveStation();
        AudioTrackInfo info = track.getInfo();
        FeaturedStation station = FeaturedStations.playing(info.uri, info.identifier);
        if (station == null) return;
        LOGGER.info("Receiver at {} is playing the featured station {}", pos, station.name());
        stationTrack = track;
        stationFollowed = station;
        // The look shows from the first moment; the song fills in when the station's info arrives.
        if (videoRelay != null) {
            videoRelay.station(new StationNowPlaying(station.id(), info.title, station.name(), "", true, false,
                    station.name(), "", station.autoDjArt(), "", "", 0, 0, "", "", List.of()), "");
        }
        stationFeed = StationFeeds.join(station, now -> onServerThread(() -> stationSong(track, now)));
    }

    private void leaveStation() {
        StationFeeds.Subscription feed = stationFeed;
        stationFeed = null;
        stationTrack = null;
        stationFollowed = null;
        stationNow = null;
        if (feed != null) feed.close();
    }

    private void stationSong(AudioTrack track, StationNowPlaying now) {
        if (track != stationTrack || player.getPlayingTrack() != track) return;
        StationNowPlaying before = stationNow;
        stationNow = now;
        stationAt = System.currentTimeMillis();
        if (videoRelay != null) videoRelay.station(now, stationArt(now));
        syncMetadata();
        if (now.sameSong(before) || level == null || player.isPaused()) return;
        NowPlayingS2CPacket packet = new NowPlayingS2CPacket(pos, now.title(), now.artist(), stationArt(now));
        AudioManager.get().broadcastToNearby(pos, level, this, p -> Network.sendToPlayer(p, packet));
    }

    // The station's placeholder art shows the DJ while one is live, and the AutoDJ's picture otherwise.
    private static String stationArt(StationNowPlaying now) {
        return now.placeholderArt() ? now.djArt() : now.art();
    }

    // A thumbnail from the address only for YouTube's own tracks: another link may merely look like one.
    public static String artworkFor(AudioTrack track) {
        AudioTrackInfo info = track.getInfo();
        if (track.getSourceManager() instanceof YoutubeAudioSourceManager) {
            String derived = YoutubeThumbnail.forTrack(info.identifier, info.uri);
            if (!derived.isEmpty()) return derived;
        }
        return info.artworkUrl == null ? "" : info.artworkUrl;
    }

    private volatile boolean tearingDown = false;

    private volatile AudioTrack heldStream;

    public AudioTrack takeHeldStream() {
        AudioTrack held = heldStream;
        heldStream = null;
        return held;
    }

    // After any change in flight, so a track's end racing the teardown starts its next on a player still to be
    // destroyed, and every later end finds the session gone.
    public void beginTeardown() {
        Leg was;
        transitions.lock();
        try {
            was = tearDown();
        } finally {
            transitions.unlock();
        }
        if (was != null) was.left().accept(LiveEnd.RECEIVER_GONE);
    }

    // The server stops: the last save and the teardown in one hold of transitions, so a share or leg that ends after
    // starts nothing and saves nothing. A receiver on a leg is saved as the broadcast's end would leave it.
    public void stopWithServer() {
        Leg was;
        RuntimeException saveFailed = null;
        transitions.lock();
        try {
            try {
                persist(true);
            } catch (RuntimeException e) {
                saveFailed = e;
            }
            // Torn down even when the save failed, so nothing the stop ends next can start a track here.
            was = tearDown();
        } finally {
            transitions.unlock();
        }
        if (was != null) was.left().accept(LiveEnd.RECEIVER_GONE);
        if (saveFailed != null) throw saveFailed;
    }

    // The leg to tell the receiver went, or null when there is none or it was settled already.
    private @Nullable Leg tearDown() {
        report.ended(report.current(), EndReason.UNLOADED);
        tearingDown = true;
        leaveStation();
        Leg was = leg;
        leg = null;
        return was != null && was.settle() ? was : null;
    }

    private boolean isActiveSession() {
        return !tearingDown && home.registered(this);
    }

    private void persistSnapshot(AudioTrack track) {
        if (track == null) {
            LOGGER.warn("Receiver at {} was reclaimed with no track to save", pos);
            return;
        }
        String encoded = encoder.apply(track);
        long trackPosition = track.getPosition();

        reclaimedTrack = new ReclaimedTrack(
                TrackText.title(track.getInfo()),
                TrackText.artist(track.getInfo()),
                artworkFor(track),
                trackPosition,
                TrackDuration.reported(track.getDuration()),
                takesOver(track));

        home.onServerThread(() -> {
            if (!isActiveSession() || !home.current(this)) {
                return;
            }
            IAudioReceiver cbe = ReceiverDirectory.receiver(level, pos);
            if (cbe != null) {
                cbe.setCurrentTrackData(encoded);
                cbe.setCurrentTrackPosition(trackPosition);
                LOGGER.info("Receiver at {} reclaimed while idle; snapshotted at {}ms for revival.",
                        pos, trackPosition);
            } else {
                LOGGER.warn("Receiver at {} was reclaimed but its block entity is gone; nothing saved.", pos);
            }
        });
    }

    private volatile boolean reclaimed = false;

    public boolean isReclaimed() {
        return reclaimed;
    }

    private record ReclaimedTrack(String title, String artist, String thumbnail,
                                  long position, long duration, boolean takesOver) {}

    private volatile ReclaimedTrack reclaimedTrack = null;

    private void onServerThread(Runnable task) {
        home.onServerThread(task);
    }

    public void persistToReceiver() {
        onServerThread(this::persistNow);
    }

    // The one way a receiver's state is saved; called on the server thread.
    public void persistNow() {
        persist(false);
    }

    // The track a save keeps, where, and whether the receiver plays.
    record Kept(@Nullable AudioTrack track, long position, boolean playing) {}

    Kept kept(boolean stopping) {
        AudioTrack current = player.getPlayingTrack();
        Leg on = leg;
        if (stopping && on != null && on.track() == current) return new Kept(on.back(), 0, on.plays());
        return new Kept(current, current == null ? 0 : current.getPosition(), isActivelyPlaying());
    }

    private void persist(boolean stopping) {
        if (!isActiveSession() || !home.current(this)) {
            return;
        }
        IAudioReceiver cbe = ReceiverDirectory.receiver(level, pos);
        if (cbe != null) {
            Kept kept = kept(stopping);
            AudioTrack current = kept.track();
            if (current instanceof LiveInputTrack) {
                cbe.setCurrentTrackData("");
                cbe.setCurrentTrackPosition(0);
            } else if (current != null) {
                cbe.setCurrentTrackData(encoder.apply(current));
                cbe.setCurrentTrackPosition(kept.position());
            } else if (!reclaimed && heldStream == null) {
                cbe.setCurrentTrackData("");
                cbe.setCurrentTrackPosition(0);
            }
            List<String> dataList = new ArrayList<>();
            for (QueueEntry entry : getQueue()) {
                if (!entry.encoded().isEmpty()) dataList.add(entry.encoded());
            }
            cbe.setQueueData(dataList);
            cbe.setQueueResumes(queue.resumesFirst());
            cbe.setLoopMode(loopMode);
            cbe.setShuffle(shuffle);
            cbe.setPlaying(kept.playing());
        }
    }

    public boolean isActivelyPlaying() {
        return player.getPlayingTrack() != null && !player.isPaused();
    }

    // The pages showing this receiver are sent what changed at the end of the tick.
    public void syncMetadata() {
        onServerThread(() -> ReceiverViews.changed(level, pos));
    }

    // What the receiver's page shows of the track, on the server thread; null while this session is not the receiver's.
    @Nullable
    ReceiverView.Track viewTrack() {
        if (!isActiveSession() || !home.current(this)) return null;
        AudioTrack track = player.getPlayingTrack();
        StationNowPlaying station = stationNow;
        AudioChoice.Offer audio = audioOffer(track);
        int seeks = shownPosition.seeks();
        if (track != null && station != null && track == stationTrack) {
            long duration = station.durationMillis();
            long position = Math.min(duration > 0 ? duration : Long.MAX_VALUE,
                    station.elapsedMillis() + System.currentTimeMillis() - stationAt);
            return new ReceiverView.Track(station.title(), station.artist(), stationArt(station), playState(),
                    position, duration, seeks, audio);
        }
        if (track != null) {
            return new ReceiverView.Track(TrackText.title(track.getInfo()), TrackText.artist(track.getInfo()),
                    artworkFor(track), playState(), reportedPosition(track),
                    TrackDuration.reported(track.getDuration()), seeks, audio);
        }
        ReclaimedTrack held = reclaimedTrack;
        if (held == null) return new ReceiverView.Track("", "", "", playState(), 0, 0, seeks, audio);
        return new ReceiverView.Track(held.title(), held.artist(), held.thumbnail(), playState(), held.position(),
                held.duration(), seeks, audio);
    }

    // Moves whenever the queue does, so its rows are made again only then.
    long queueRevision() {
        return queue.revision();
    }

    List<ReceiverView.QueueRow> viewQueue() {
        List<ReceiverView.QueueRow> rows = new ArrayList<>();
        for (TrackQueue.Entry entry : queue.snapshot()) {
            AudioTrackInfo info = entry.track().getInfo();
            rows.add(new ReceiverView.QueueRow(entry.id(), TrackText.title(info), TrackText.artist(info),
                    TrackDuration.reported(entry.track().getDuration())));
        }
        return rows;
    }
}
