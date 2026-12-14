package com.nachtraben.soundstage.network;

import dev.armadeus.armalib.core.network.RequestBudget;
import dev.armadeus.armalib.platform.network.PlayerBudgets;

import java.util.UUID;

// Every per-player budget a client's requests meet: a burst at once, then a steady rate a second, each forgotten when
// its player leaves. A request over its budget is dropped unread, before any lookup or work.
public enum ClientBudget {
    // A person clicks a receiver's controls or lets go of a slider a few times a second at most.
    CONTROLS(16, 4),
    // Pages and remotes ask for a receiver's view when they open or are drawn, and again when an ask goes unanswered.
    VIEWS(16, 4),
    // A game says it is watching when a display comes into view and stops a second after it leaves.
    WATCHING(16, 4),
    // A game reports a picture it cannot decode once for each picture it is sent.
    DECODE_FAILURES(8, 0.5),
    // A game reports what its decoder can show when it joins and again once its checks finish.
    DECODER_REPORTS(4, 1 / 60.0),
    // A burst covers a browse page asking every library at once.
    LIBRARY_PAGES(8, 4),
    // A listing walks the media folder off the server thread: one a second is plenty for a person browsing.
    MEDIA_LISTINGS(1, 1),
    // Votes and requests to a station: a player sends a few a song at most.
    STATION_REQUESTS(3, 0.5),
    // A person starts sharing their audio with a button, whichever add-on asked.
    LIVE_STARTS(4, 0.5),
    // A start refused as too soon is told at most this often, so a client starting in a loop gets no line per try.
    LIVE_REFUSALS_TOLD(1, 0.5),
    // An operator's tuning page sends one change per edit.
    TUNING(8, 4);

    private final int burst;
    private final double perSecond;
    private final RequestBudget<UUID> budget;

    ClientBudget(int burst, double perSecond) {
        this.burst = burst;
        this.perSecond = perSecond;
        this.budget = PlayerBudgets.budget(burst, perSecond);
    }

    public boolean take(UUID player, long nowNanos) {
        return budget.take(player, nowNanos);
    }

    public int burst() {
        return burst;
    }

    // How long a spent budget takes to allow one more request.
    public long refillNanos() {
        return Math.round(1e9 / perSecond);
    }
}
