package com.nachtraben.soundstage.core.video;

public final class PictureMemory {

    public static final long MAX_CODED_PIXELS = 4096L * 1088;
    public static final long NATIVE_MAX_CODED_PIXELS = 4096L * 2304;

    private final VideoMemoryBudget.Share share;
    private final int pictures;
    private H264Headers.Needs largest = H264Headers.Needs.NONE;
    private H264Headers.Needs refused = H264Headers.Needs.NONE;
    private boolean reserved;
    private long slotBytes;
    private long releases;
    private long maxPixels = MAX_CODED_PIXELS;

    public PictureMemory(VideoMemoryBudget budget, int pictures) {
        this.share = budget.share();
        this.pictures = pictures;
    }

    public boolean reserve(H264Headers.Needs declared) {
        H264Headers.Needs wanted = largest.atLeast(declared);
        largest = wanted;
        reserved = fits(wanted) && share.hold(need(wanted, slotBytes));
        refused = reserved ? H264Headers.Needs.NONE : wanted;
        return reserved;
    }

    // A receiver in the wait line asks again for what it was last refused, even after its stream restarted.
    public boolean retry() {
        return reserve(refused);
    }

    public static final int EXTRA_PICTURES = 16;

    public void maxPixels(long pixels) {
        maxPixels = Math.max(1, pixels);
    }

    public long maxPixels() {
        return maxPixels;
    }

    public H264Headers.Needs limit() {
        return reserved ? largest : H264Headers.Needs.NONE;
    }

    // A receiver waiting for room asks next for the new stream's expected need, never for none: that would wake it with
    // no room. One it could never hold wakes it, so the stream's first keyframe is refused as too large.
    public void newRun(H264Headers.Needs expected) {
        largest = H264Headers.Needs.NONE;
        if (refused != H264Headers.Needs.NONE && expected != H264Headers.Needs.NONE) {
            refused = fits(expected) ? expected : H264Headers.Needs.NONE;
        }
    }

    private boolean fits(H264Headers.Needs needs) {
        return needs.pixels() <= maxPixels && needs.references() <= H264Headers.MAX_REFERENCES + EXTRA_PICTURES;
    }

    public boolean slotGrew(long growth) {
        long slots = slotBytes + growth;
        if (!share.hold(reserved ? need(largest, slots) : slots)) return false;
        slotBytes = slots;
        return true;
    }

    public void slotDropped(long bytes) {
        slotBytes -= bytes;
        share.hold(reserved ? need(largest, slotBytes) : slotBytes);
    }

    public void release(long freedSlotBytes) {
        slotBytes -= freedSlotBytes;
        reserved = false;
        releases++;
        share.hold(slotBytes);
    }

    public void close() {
        share.release();
        slotBytes = 0;
        reserved = false;
        releases++;
    }

    public long releases() {
        return releases;
    }

    public long held() {
        return share.held();
    }

    private long need(H264Headers.Needs needs, long slots) {
        return Math.max(VideoMemoryBudget.decodingBytes(needs.pixels(), pictures, needs.references()),
                slots + VideoMemoryBudget.decoderBytes(needs.pixels(), needs.references()));
    }
}
