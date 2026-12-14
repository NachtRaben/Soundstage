package com.nachtraben.soundstage.api;

/**
 * The sound of a live share, given to {@link LiveAudio#start}. An add-on implements it; methods added within 1.x are
 * default methods. {@link #poll()}, {@link #wentQuiet(long)} and {@link #rejoin()} are called on one of Soundstage's
 * playback threads, which every receiver shares: each must answer at once from what has already arrived, and never
 * block or wait on the network.
 */
public interface LiveFeed {
    int FRAME_MILLIS = 20;
    int SAMPLE_RATE = 48_000;
    int CHANNELS = 2;
    int MAX_PACKET_BYTES = 1275;

    /**
     * The next 20 millisecond Opus packet, 48 kHz stereo and at most {@link #MAX_PACKET_BYTES} bytes, or null when
     * nothing has arrived: Soundstage then plays silence for that frame. Called every {@link #FRAME_MILLIS}
     * milliseconds while the share plays.
     */
    byte[] poll();

    /**
     * Asked before each frame: true ends the share as {@link LiveEnd#WENT_QUIET}, for a sharer whose sound stopped
     * arriving. The default never ends it.
     *
     * @param nanoTime {@link System#nanoTime()} at the call
     */
    default boolean wentQuiet(long nanoTime) {
        return false;
    }

    /**
     * Called each time Soundstage begins reading the feed: when the share starts, and again when the receiver starts
     * it over. Drop what is buffered, so the sound carries on from now.
     */
    default void rejoin() {
    }

    /**
     * The share ended, for the reason given. Called once, on the server thread, and never before
     * {@link LiveAudio#start} has returned. When the server stops, it comes as {@link LiveEnd#SERVER_STOPPING}
     * before the receivers' {@code serverStopping} event.
     */
    default void ended(LiveEnd reason) {
    }
}
