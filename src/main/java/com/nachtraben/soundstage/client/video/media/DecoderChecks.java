package com.nachtraben.soundstage.client.video.media;

// When this computer's decoders are claimed and proved again. Claims follow the settings and whether deep pictures
// can be shown; one proof runs at a time, and one that never ends gives way to the next change after a while.
final class DecoderChecks {
    static final long CHECK_TIMEOUT_NANOS = 120_000_000_000L;

    private boolean claimed;
    private long claimedPrint;
    private boolean claimedDeep;
    private int running;
    private int lastId;
    private long startedNanos;
    private boolean checked;
    private long checkedPrint;

    // True when the settings differ from those last claimed, or nothing was claimed yet.
    synchronized boolean settingsChanged(long print) {
        return !claimed || print != claimedPrint;
    }

    synchronized boolean claimStale(long print, boolean deep) {
        return settingsChanged(print) || deep != claimedDeep;
    }

    synchronized void claimed(long print, boolean deep) {
        claimed = true;
        claimedPrint = print;
        claimedDeep = deep;
    }

    // The proof to start now, or 0. Settings already proved, or stuck in a proof past its time, are not proved again.
    synchronized int startCheck(long print, long nowNanos) {
        if (running != 0 && nowNanos - startedNanos < CHECK_TIMEOUT_NANOS) return 0;
        if (checked && checkedPrint == print) return 0;
        lastId = lastId == Integer.MAX_VALUE ? 1 : lastId + 1;
        running = lastId;
        startedNanos = nowNanos;
        checked = true;
        checkedPrint = print;
        return running;
    }

    // True when this proof is the current one, so what it found applies; one overtaken after its time does not.
    synchronized boolean ended(int id) {
        if (id != running) return false;
        running = 0;
        return true;
    }
}
