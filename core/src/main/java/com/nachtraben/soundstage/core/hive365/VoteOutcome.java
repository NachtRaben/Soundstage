package com.nachtraben.soundstage.core.hive365;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.channels.UnresolvedAddressException;

public enum VoteOutcome {
    VOTED,
    // The station had a vote for this song or DJ from the same connection already.
    COUNTED,
    REFUSED,
    FAILED,
    // The station answered but did not store the vote.
    NOT_COUNTED,
    SERVER,
    TIMEOUT,
    OFFLINE;

    public static VoteOutcome of(int status) {
        if (status == 202) return NOT_COUNTED;
        if (status >= 200 && status < 300) return VOTED;
        if (status == 429) return COUNTED;
        if (status >= 500) return SERVER;
        return REFUSED;
    }

    public boolean cast() {
        return this == VOTED || this == COUNTED;
    }

    public static VoteOutcome of(Throwable error) {
        if (error instanceof SocketTimeoutException || timedOutConnecting(error)) return TIMEOUT;
        if (error instanceof ConnectException || error instanceof UnresolvedAddressException
                || error instanceof UnknownHostException) return OFFLINE;
        return FAILED;
    }

    // The transport's connect timeout is a ConnectException subclass from a library this module doesn't see.
    private static boolean timedOutConnecting(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t.getClass().getSimpleName().equals("ConnectTimeoutException")) return true;
        }
        return false;
    }
}
