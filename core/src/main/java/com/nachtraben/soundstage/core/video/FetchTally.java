package com.nachtraben.soundstage.core.video;

// What one play fetches from a far file for its subtitles, in bytes and in requests. Each request is reserved before it
// is sent, so readers running side by side never pass the limits together.
public final class FetchTally {

    private final long maxBytes;
    private final long maxRequests;
    private long bytes;
    private long requests;
    private int retries;
    private String lastRetry;

    public FetchTally(long maxBytes, long maxRequests) {
        this.maxBytes = maxBytes;
        this.maxRequests = maxRequests;
    }

    // Null when a request for length bytes fits, else why it does not; settle() then says what it used.
    public synchronized String reserve(int length) {
        if (requests >= maxRequests) {
            return "its subtitles have made " + requests + " requests for the film, the most this mod makes";
        }
        if (bytes + length > maxBytes) {
            return "its subtitles have fetched " + bytes + " bytes of the film, the most this mod fetches";
        }
        requests++;
        bytes += length;
        return null;
    }

    // Gives back what a reserved request did not use.
    public synchronized void settle(int reserved, int used) {
        bytes -= reserved - used;
    }

    // A failed fetch tried again, counted for the play's one line when it ends.
    public synchronized void retried(String reason) {
        retries++;
        lastRetry = reason;
    }

    public synchronized int retries() {
        return retries;
    }

    public synchronized String lastRetry() {
        return lastRetry;
    }

    public synchronized long bytes() {
        return bytes;
    }

    public synchronized long requests() {
        return requests;
    }
}
