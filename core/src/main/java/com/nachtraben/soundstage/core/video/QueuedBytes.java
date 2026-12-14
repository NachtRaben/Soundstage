package com.nachtraben.soundstage.core.video;

// The bytes of the chunks handed to a decoder's queue and not taken yet; the queue lets its oldest go first.
public final class QueuedBytes {
    private int[] sizes = new int[64];
    private int head;
    private int count;
    private long bytes;

    // `queued` is how many chunks the queue holds before this one; returns the bytes held with it.
    public long add(int size, int queued) {
        trim(queued);
        if (count == sizes.length) grow();
        sizes[(head + count) % sizes.length] = size;
        count++;
        bytes += size;
        return bytes;
    }

    public long held(int queued) {
        trim(queued);
        return bytes;
    }

    public void clear() {
        head = 0;
        count = 0;
        bytes = 0;
    }

    private void trim(int queued) {
        while (count > Math.max(0, queued)) {
            bytes -= sizes[head];
            head = (head + 1) % sizes.length;
            count--;
        }
    }

    private void grow() {
        int[] wider = new int[sizes.length * 2];
        for (int i = 0; i < count; i++) wider[i] = sizes[(head + i) % sizes.length];
        sizes = wider;
        head = 0;
    }
}
