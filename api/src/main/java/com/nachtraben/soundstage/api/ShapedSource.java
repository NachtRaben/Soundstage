package com.nachtraben.soundstage.api;

/**
 * A library server that makes a copy of an item to order, at the height, audio track and channels Soundstage asks for,
 * as an HLS stream. Given with {@link Resolved.Builder#shaped}. Soundstage asks for a new copy when the players
 * watching need another height, a player chooses another audio track, or the picture is given up; each stream it
 * opened is closed through {@link #close} once nothing reads it.
 *
 * <p>The playback reports ({@link #started}, {@link #progress}, {@link #stopped}) let a library server show what is
 * playing and where, as its own players do. They come on one of Soundstage's add-on threads, never the server or audio
 * thread, and an exception from one is logged and ignored. Positions are milliseconds from the item's start.
 */
public interface ShapedSource {
    /**
     * Opens the stream for a request, on Soundstage's add-on threads with a 15 second timeout. A new request for the
     * same item (another height, channel count or audio track) opens a new stream; the old one is closed through
     * {@link #close}. A stream that opens after the timeout is closed at once.
     *
     * @return the stream; null, or an exception, when it cannot be made
     */
    ShapedStream open(ShapedRequest request) throws Exception;

    /**
     * Ends a stream this source opened, so the library server can stop making it. Called once for each stream, on
     * Soundstage's add-on threads, after its {@link #stopped} when it had started.
     */
    void close(ShapedStream stream);

    /**
     * The request's sound alone (its audio track and channels), asked for once a film's picture is given up, so the
     * library stops making a picture nobody sees. Called as {@link #open} is. Null where the library cannot; it is
     * closed through {@link #close}.
     */
    default ShapedStream openSound(ShapedRequest request) throws Exception {
        return null;
    }

    /** The stream began to play, at a position. */
    default void started(ShapedStream stream, long positionMillis) {
    }

    /** Where the stream is, about every 10 seconds while it plays, and at once when it pauses or resumes. */
    default void progress(ShapedStream stream, long positionMillis, boolean paused) {
    }

    /** The stream stopped playing at a position, just before its {@link #close}. */
    default void stopped(ShapedStream stream, long positionMillis) {
    }
}
