package com.nachtraben.soundstage.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class SpeakerDispatch {

    private SpeakerDispatch() {
    }

    // targets in the order voices are offered, each once; wanted holds the same speakers, so a lookup needs no scan.
    public static <K> void reconcile(SpeakerHost<K> host, List<K> targets, Set<K> wanted) {
        List<K> leaving = null;
        for (K speaker : host.heldSpeakers()) {
            if (!wanted.contains(speaker) || host.needsRestart(speaker)) {
                if (leaving == null) leaving = new ArrayList<>();
                leaving.add(speaker);
            }
        }
        // Released once the walk is done, in its order: a release changes what is held.
        if (leaving != null) {
            for (K speaker : leaving) host.release(speaker);
        }

        for (K target : targets) {
            boolean holds = host.holds(target);

            if (holds && host.hasLostItsChannel(target)) {
                host.release(target);
                holds = false;
            }

            if (!holds) host.begin(target);
        }

        host.keepAlive();
    }
}
