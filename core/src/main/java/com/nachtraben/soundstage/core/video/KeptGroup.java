package com.nachtraben.soundstage.core.video;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

// The pictures from a keyframe on, kept so a viewer can start there: the server keeps them for a new watcher, and a
// client that looked away keeps them to decode on its return without asking the server again.
public final class KeptGroup {

    // Enough for a passed-through film's group; a larger one is given up rather than grown.
    public static final long MOST_BYTES = 24L * 1024 * 1024;
    // Pictures this far behind the position with nothing newer come from a stream that stopped arriving.
    public static final long STALE_MILLIS = 2000;

    public record Picture(long ptsMillis, boolean keyframe, byte[] data) {}

    private final ArrayDeque<Picture> pictures = new ArrayDeque<>();
    private long bytes;
    private boolean valid;
    private final HeldBytes.Part held;

    public KeptGroup() {
        this(new HeldBytes(Long.MAX_VALUE).part());
    }

    // `held` counts what every relay on the server holds, so the groups they keep share one bound.
    KeptGroup(HeldBytes.Part held) {
        this.held = held;
    }

    // A unit in decode order; false when keeping it would pass a bound, and the group then holds nothing.
    public boolean add(long ptsMillis, boolean keyframe, boolean afterGap, byte[] data) {
        if (keyframe) {
            if (!valid) clear();
            valid = true;
        } else if (afterGap || !valid) {
            clear();
            return true;
        }
        if (bytes + data.length > MOST_BYTES) {
            clear();
            return false;
        }
        pictures.addLast(new Picture(ptsMillis, keyframe, data));
        bytes += data.length;
        held.add(data.length);
        // The same rule as the relay's queue: over the server's bound, only a relay over its share gives its group up.
        if (held.overShare()) {
            clear();
            return false;
        }
        return true;
    }

    // Keeps from the newest keyframe at least `behindMillis` before the position, and nothing of a stream gone stale.
    public void keepFrom(long positionMillis, long behindMillis) {
        Picture last = pictures.peekLast();
        if (last != null && last.ptsMillis() < positionMillis - STALE_MILLIS) {
            clear();
            return;
        }
        int newest = -1;
        int index = 0;
        for (Picture picture : pictures) {
            if (index > 0 && picture.keyframe() && picture.ptsMillis() <= positionMillis - behindMillis) {
                newest = index;
            }
            index++;
        }
        for (int i = 0; i < newest; i++) {
            long length = pictures.pollFirst().data().length;
            bytes -= length;
            held.add(-length);
        }
    }

    // A keyframe before the newest unit a decoder was given is the server sending its group again, never a live unit:
    // a live keyframe comes after everything decoded before it.
    public static boolean replayStarts(long ptsMillis, boolean keyframe, long newestFedMillis) {
        return keyframe && ptsMillis < newestFedMillis;
    }

    // A decoder's queue holds the newest units of the group, the
    // same arrays, so the larger of the two counts each once.
    public static long heldOnce(long queuedBytes, long groupBytes) {
        return Math.max(queuedBytes, groupBytes);
    }

    public void clear() {
        pictures.clear();
        held.add(-bytes);
        bytes = 0;
        valid = false;
    }

    public List<Picture> pictures() {
        return valid ? new ArrayList<>(pictures) : List.of();
    }

    public long bytes() {
        return bytes;
    }
}
