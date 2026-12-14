package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.core.video.WatchState;

// When a receiver's picture textures leave the graphics card: a while after its pictures were released, so a viewer
// back within the keep still sees the last picture while the next keyframe comes. Main thread, once a tick.
final class TextureKeep {
    static final long AFTER_RELEASE_NANOS = 20_000_000_000L;
    private static final long NONE = Long.MIN_VALUE;

    private long releasedNanos = NONE;

    // True while the textures should be gone: the pictures have been released this long.
    boolean due(WatchState.Phase phase, long nowNanos) {
        if (phase != WatchState.Phase.RELEASED) {
            releasedNanos = NONE;
            return false;
        }
        if (releasedNanos == NONE) releasedNanos = nowNanos;
        return nowNanos - releasedNanos >= AFTER_RELEASE_NANOS;
    }
}
