package com.nachtraben.soundstage.core;

public final class StreamSyncState {

    public static final long DESYNC_THRESHOLD_MILLIS = 600;

    public static final long PUMP_GRANULARITY_FRAMES = 5;

    public static final long SIBLING_DRIFT_TOLERANCE_FRAMES = 8;

    public static final long DRIFT_CONFIRM_MILLIS = 1000;

    public static final int PREROLL_FRAMES = 25;
    // More than this without a frame and the next one says the sound resumed after a gap.
    public static final long RESUME_GAP_NANOS = 200_000_000L;

    public enum Gap {
        END_OF_STREAM,
        PAD
    }

    private long nextSequence = -1;
    private long lastRealDataMillis;
    private long behindSinceMillis = -1;

    private int appliedDelayFrames = 0;

    private int pendingSilenceFrames = 0;

    public boolean consumeSilenceFrame() {
        if (pendingSilenceFrames <= 0) return false;
        pendingSilenceFrames--;
        return true;
    }

    public int pendingSilenceFrames() {
        return pendingSilenceFrames;
    }

    public int realisedDelayFrames() {
        return appliedDelayFrames - pendingSilenceFrames;
    }

    public void beginPump(long referenceHead, long groupStart, long lowestSequence,
                          long highestSequence, int delayFrames, int latenessFrames, long nowMillis) {
        long entrySequence = nextSequence;
        if (nextSequence == -1) {
            appliedDelayFrames = delayFrames;
            long anchor = groupStart != -1 ? groupStart : referenceHead;
            if (anchor != -1) {
                nextSequence = anchor - delayFrames;
                lastRealDataMillis = nowMillis;
            }
        } else if (delayFrames > appliedDelayFrames) {
            pendingSilenceFrames += (delayFrames - appliedDelayFrames);
            appliedDelayFrames = delayFrames;
            behindSinceMillis = -1;
        } else if (delayFrames < appliedDelayFrames) {
            int reduction = appliedDelayFrames - delayFrames;
            int cancelled = Math.min(pendingSilenceFrames, reduction);
            pendingSilenceFrames -= cancelled;
            nextSequence += (reduction - cancelled);
            appliedDelayFrames = delayFrames;
            behindSinceMillis = -1;
        }

        if (lowestSequence != -1 && nextSequence < lowestSequence) {
            long clamped = lowestSequence - nextSequence;
            if (entrySequence != -1) {
                fellOffRingCount++;
            } else {
                // A first pump the floor cuts short still owes its delay: the cut part is paid in silence.
                pendingSilenceFrames += (int) Math.min(clamped, appliedDelayFrames);
            }
            nextSequence = lowestSequence;
        }

        if (referenceHead == -1) {
            behindSinceMillis = -1;
            return;
        }

        if (highestSequence != -1 && referenceHead > highestSequence) {
            referenceHead = highestSequence;
        }

        long target = referenceHead - delayFrames;
        if (nextSequence < target - SIBLING_DRIFT_TOLERANCE_FRAMES - Math.max(0, latenessFrames)) {
            if (behindSinceMillis == -1) {
                behindSinceMillis = nowMillis;
            } else if (nowMillis - behindSinceMillis > DRIFT_CONFIRM_MILLIS) {
                repositionTo(target);
                behindSinceMillis = -1;
            }
        } else {
            behindSinceMillis = -1;
        }
    }

    private long repositionCount;

    private long fellOffRingCount;

    public long fellOffRingCount() { return fellOffRingCount; }

    private void repositionTo(long sequence) {
        repositionCount++;
        nextSequence = sequence;
    }

    public long repositionCount() { return repositionCount; }

    public long nextSequence() {
        return nextSequence;
    }

    public void frameConsumed(long nowMillis) {
        nextSequence++;
        lastRealDataMillis = nowMillis;
    }

    public static final long PAD_SLOT_FRESH_MILLIS = 250;

    public boolean padConsumesSlot(long nowMillis, long lastPacketMillis) {
        if (nowMillis - lastPacketMillis <= PAD_SLOT_FRESH_MILLIS) {
            nextSequence++;
            return true;
        }
        return false;
    }

    public static boolean notYetProduced(long wanted, long highestSequence) {
        return highestSequence != -1 && wanted > highestSequence;
    }

    // The cut is this plus the group's lead: a fixed cut fired just as a group holding a long lead ran dry.
    public static final long END_OF_STREAM_MILLIS = 1500;

    public Gap frameMissing(long nowMillis, long lastPacketMillis, long resyncTarget,
                            long endOfStreamMillis) {
        if (nowMillis - lastPacketMillis > endOfStreamMillis) {
            return Gap.END_OF_STREAM;
        }

        boolean packetsStillArriving = nowMillis - lastPacketMillis <= DESYNC_THRESHOLD_MILLIS;
        if (packetsStillArriving && nowMillis - lastRealDataMillis > DESYNC_THRESHOLD_MILLIS) {
            if (resyncTarget != -1 && resyncTarget != nextSequence) {
                repositionTo(resyncTarget);
            }
            lastRealDataMillis = nowMillis;
        }
        return Gap.PAD;
    }

}
