package com.nachtraben.soundstage.api.receiver;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/**
 * One receiver or party box on the server, as {@link Receivers} and every event hand it out. Soundstage implements
 * this interface; an add-on calls it and never implements it, not even in its tests, since methods may be added
 * within 1.x.
 *
 * <p>Call it on the server thread only (in a listener, a gate, a command, or a task given to
 * {@link Receivers#onServerThread(Runnable)}); from any other thread every method but {@link #key()} throws
 * {@link IllegalStateException}. A handle stays valid after its receiver unloads: {@link #loaded()} turns false, reads
 * answer as for a stopped receiver with an empty queue, and controls do nothing.
 *
 * <p>Controls act with the server's authority: a lock does not stop them, and nor does the server's limit on receivers
 * playing at once, which bounds what players start. Only {@link #resume()}, {@link #skip(String)} and {@link #add} can
 * start a track, and the start gates are asked about it as {@link StartCause#ADDON}, with no player. A reason is shown
 * to the players its sound reaches, as it is written; a blank one shows nothing.
 *
 * <p>Soundstage lets a receiver nobody has used for a while rest, keeping its track and queue saved. Reading
 * {@link #queue()} of a resting receiver with a saved queue, or {@link #resume()} on one with something saved to play,
 * wakes it as opening its page does (a sound player and its threads, until it rests again); the other reads and
 * controls do not wake it.
 *
 * <pre>{@code
 * for (Receiver receiver : receivers.all().receivers()) {
 *     if (receiver.playback() == Playback.PLAYING) receiver.pause("Paused while the stream is live");
 * }
 * }</pre>
 */
public interface Receiver {
    /** The highest {@link #volume()}, in percent; above 100 the sound is boosted. */
    int MAX_VOLUME = 200;

    /** Where it is; a speaker a player carries has a key of its own, as {@link ReceiverKey} says. */
    ReceiverKey key();

    /**
     * Where its sound comes from now, for a gate that judges by place: the same as {@link #key()} for a receiver in a
     * block, and for a speaker a player carries, the block that player stands in when this is called.
     */
    default ReceiverKey where() {
        return key();
    }

    /** True for a party box, a receiver and speaker in one block. */
    boolean partyBox();

    /** Whether its chunk is loaded now; controls on a receiver that is not do nothing, and reads give empty answers. */
    boolean loaded();

    /** The player who placed it, or null. */
    UUID owner();

    /** Whether the player who placed it locked it, so only they and operators may change it; controls ignore it. */
    boolean locked();

    /** Whether it plays, is paused or is stopped. */
    Playback playback();

    /** The track playing or paused, or null when stopped. */
    Track playing();

    /** The queue in the order it plays (shuffle aside). The list is a copy. */
    List<QueuedTrack> queue();

    /**
     * The players its sound reaches, by Soundstage's own rule for who hears a receiver (in reach of its speakers),
     * leaving out players a {@link ListenerMute} mutes. A copy; empty when it is not loaded.
     */
    Set<UUID> hearers();

    /** The broadcast it is tuned into, or null. */
    Broadcast broadcast();

    /** Stops what plays; the queue is kept. A broadcast it was tuned into goes on elsewhere. */
    void stop(String reason);

    /** Holds the track at its place, as the Pause button does. */
    void pause(String reason);

    /** Plays again after a pause, or plays the queue when stopped; a track not yet heard here asks the start gates. */
    void resume();

    /**
     * Moves to the next queued track, or stops when the queue is empty; a start gate refusing the next track leaves the
     * current one playing.
     */
    void skip(String reason);

    /** Empties the queue; what plays goes on. */
    void clearQueue(String reason);

    /** Removes one queued entry; false when no entry has that id. */
    boolean remove(long entryId, String reason);

    /**
     * Fetches a link, or an identifier an add-on's resolver claims, and adds it as a player's link would be added, by
     * the server's link rules, queue limits and playlist rules. A playlist adds its tracks in order, as many as fit. A
     * track that starts at once asks the start gates as {@link StartCause#ADDON}, with no player; the server's limit on
     * receivers playing at once does not apply, as for {@link #resume()}. A featured station, or another item that
     * plays over the queue, takes over whatever the placement.
     *
     * <p>The answer completes on the server thread, after this call has returned: with the tracks added, a playlist's
     * in order, or exceptionally with an {@link IllegalStateException} whose message says why in words a player
     * understands: the link is refused, nothing was found, it failed to load, the queue is full, a start gate refused
     * it, the receiver unloaded, or eight loads are already in flight for this receiver. Nothing is shown to players.
     *
     * @param link      the link or identifier, as a player would type it; never null
     * @param placement where it goes; never null
     */
    CompletionStage<List<Track>> add(String link, Placement placement);

    /** The volume in percent, from 0 to {@link #MAX_VOLUME}; a fresh receiver starts at 50. */
    int volume();

    /** Sets the volume, as the receiver's slider does; a value outside 0 to {@link #MAX_VOLUME} is clamped. */
    void setVolume(int percent);

    /** Where the playing or paused track is, in milliseconds from its start; 0 when nothing plays. */
    long positionMillis();

    /**
     * Moves the playing or paused track to a place, as the seek bar does; past the end it goes to the end.
     *
     * @param millis the place, in milliseconds from the track's start; a negative one is 0
     * @return false when nothing plays, or the track cannot seek, as a live stream cannot
     */
    boolean seek(long millis);

    /** What happens when a track ends; {@link Loop#OFF} for a receiver that is not loaded. */
    Loop loop();

    /** Sets what happens when a track ends, as the Loop button does; never null. */
    void setLoop(Loop loop);

    /** Whether the queue plays in a shuffled order. */
    boolean shuffle();

    /** Turns shuffle on or off, as the Shuffle button does. */
    void setShuffle(boolean shuffle);
}
