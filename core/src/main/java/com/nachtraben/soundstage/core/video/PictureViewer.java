package com.nachtraben.soundstage.core.video;

import java.util.random.RandomGenerator;

// One player's pictures from every receiver together: what waits for them and whether their connection keeps up
// belong to the player, so stepping out of a receiver's range or watching a second one changes neither.
public final class PictureViewer<K> {

    private final ViewerBacklog backlog = new ViewerBacklog();
    private final ViewerLink<K> link = new ViewerLink<>();

    public void sent(K receiver, long bytes, long nowNanos) {
        backlog.sent(bytes, nowNanos);
        link.sent(receiver, bytes, nowNanos);
    }

    public long mark(long nowNanos, RandomGenerator random) {
        return backlog.mark(nowNanos, random);
    }

    public void echoed(long marker) {
        backlog.echoed(marker);
    }

    public long waiting() {
        return backlog.waiting();
    }

    public ViewerLink<K> link() {
        return link;
    }

    // Judged against everything going to this player, at least the receiver's own rate. A kept picture gives way once
    // a second of that rate waits; markers every 250 ms and a round trip keep an ordinary backlog well under it.
    public boolean maySend(K receiver, long receiverBytesPerSecond, long nowNanos, boolean kept) {
        long rate = Math.max(backlog.bytesPerSecond(), receiverBytesPerSecond);
        long waiting = backlog.waiting();
        if (kept && waiting >= rate * KEPT_BACKLOG_NANOS / 1_000_000_000L) return false;
        return link.maySend(receiver, waiting, rate, nowNanos);
    }

    static final long KEPT_BACKLOG_NANOS = 1_000_000_000L;
}
