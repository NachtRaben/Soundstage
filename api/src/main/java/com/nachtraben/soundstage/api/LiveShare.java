package com.nachtraben.soundstage.api;

/**
 * A share {@link LiveAudio#start} started. Soundstage implements this interface; an add-on calls it and never
 * implements it, not even in its tests, since methods may be added within 1.x. Any thread may call it.
 */
public interface LiveShare {
    /** Names the share while the server runs; never reused before it restarts. */
    long id();

    /** Whether the share has ended, by {@link #end}, by its feed, or by Soundstage. */
    boolean ended();

    /** Ends the share; its feed's {@link LiveFeed#ended} follows. Ending an ended share does nothing. */
    void end(LiveEnd reason);
}
