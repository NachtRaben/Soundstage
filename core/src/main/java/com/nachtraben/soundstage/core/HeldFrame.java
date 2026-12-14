package com.nachtraben.soundstage.core;

import java.nio.ByteBuffer;

// The frame a speaker's stream holds back one read, so a frame that turns out to be the last can still fade out.
public final class HeldFrame {

    private final HandedFrameMap map;
    private final PcmHandoff handoff;
    private float[] frame;
    private boolean fadesIn;
    private boolean fadedOut = true;
    private boolean tailHanded;

    public HeldFrame(HandedFrameMap map, PcmHandoff handoff) {
        this.map = map;
        this.handoff = handoff;
    }

    public boolean holding() {
        return frame != null;
    }

    // A frame taken after a fade-out fades in, so the stream never restarts at full level.
    public void take(float[] rendered, long sequence, long groupFrame, ByteBuffer out) {
        boolean fadeIn = fadedOut;
        fadedOut = false;
        if (frame != null) hand(out, false);
        frame = rendered;
        fadesIn = fadeIn;
        map.hold(sequence, groupFrame);
    }

    public void handPlain(ByteBuffer out) {
        hand(out, false);
    }

    // Nothing followed in time, so the frame fades out instead of ending in a click.
    public void handFadingOut(ByteBuffer out) {
        hand(out, true);
        fadedOut = true;
    }

    public boolean handTail(ByteBuffer out) {
        if (frame == null || tailHanded) return false;
        tailHanded = true;
        hand(out, true);
        return true;
    }

    private void hand(ByteBuffer out, boolean fadeOut) {
        map.produceHeld();
        handoff.write(frame, fadesIn, fadeOut, out);
        frame = null;
    }
}
