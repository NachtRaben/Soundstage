package com.nachtraben.soundstage.core;

import java.util.Collection;

public interface SpeakerHost<K> {

    // The speakers holding a voice now; the dispatch reads it through before it releases or begins any.
    Collection<K> heldSpeakers();

    boolean holds(K speaker);

    boolean needsRestart(K speaker);

    boolean hasLostItsChannel(K speaker);


    void release(K speaker);

    void begin(K speaker);

    void keepAlive();
}
