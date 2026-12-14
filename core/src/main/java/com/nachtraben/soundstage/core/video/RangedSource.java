package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.container.ByteSource;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

// A far file read by bounded ranges, counted per start and against the play's tally; a read inside the last range asks
// for nothing. A fetch still failing after a few tries, or a refused read, ends the source; failure() says why.
public final class RangedSource implements ByteSource, FailingSource {

    public interface Ranges {
        // At most length bytes from `from`, and the file's whole size when the answer names it (else -1).
        Piece fetch(long from, int length) throws IOException;
    }

    public record Piece(byte[] bytes, long total) {}

    // The largest request, the requests one start may make, and how often a failed fetch is tried again, the first
    // wait doubling each time.
    public record Limits(int requestBytes, int requests, int retries, long retryMillis) {
        // A whole film's subtitle track asks for a few thousand blocks; a library's disk can take seconds to wake.
        public static final Limits LIBRARY = new Limits(4 * 1024 * 1024, 16_384, 3, 1_000);
    }

    private static final byte[] NONE = new byte[0];
    private static final Kept NOTHING_KEPT = new Kept(0, NONE);
    static final long PART_NANOS = 30_000_000_000L;
    private static final long WAIT_STEP_MILLIS = 100;

    private final Ranges ranges;
    private final Limits limits;
    private final FetchTally tally;
    private final BooleanSupplier wanted;
    // Read without the lock a fetch and its waits between tries hold, so closing, asking why and the stats never wait.
    private volatile long length = -1;
    private volatile Kept kept = NOTHING_KEPT;
    private volatile long fetched;
    private volatile int requests;
    private volatile IOException failure;
    private volatile boolean fetchFailed;

    public RangedSource(Ranges ranges, Limits limits, FetchTally tally, BooleanSupplier wanted) {
        this.ranges = ranges;
        this.limits = limits;
        this.tally = tally;
        this.wanted = wanted;
    }

    // Unknown until the first answer names it.
    @Override
    public long length() {
        return length < 0 ? Long.MAX_VALUE : length;
    }

    // The file's size as its host named it, or -1 when no answer has.
    public long knownLength() {
        return length;
    }

    @Override
    public synchronized byte[] read(long offset, int len) {
        if (failure != null || offset < 0 || len <= 0) return NONE;
        if (length >= 0) {
            if (offset >= length) return NONE;
            len = (int) Math.min(len, length - offset);
        }
        Kept last = kept;
        if (offset >= last.at() && offset - last.at() <= last.bytes().length - len) {
            int from = (int) (offset - last.at());
            return Arrays.copyOfRange(last.bytes(), from, from + len);
        }
        if (len > limits.requestBytes()) return refuse("a read of " + len + " bytes is more than this mod asks for");
        if (offset > Long.MAX_VALUE - len) return refuse("a read past the end of any file");
        for (int attempt = 0; ; attempt++) {
            if (failure != null) return NONE;
            if (!wanted.getAsBoolean()) return refuse("it was stopped");
            if (requests >= limits.requests()) {
                return refuse("its subtitles made " + requests
                        + " requests since they started, the most this mod makes");
            }
            String over = tally.reserve(len);
            if (over != null) return refuse(over);
            requests++;
            Piece piece;
            try {
                piece = ranges.fetch(offset, len);
            } catch (IOException | RuntimeException e) {
                tally.settle(len, 0);
                if (attempt < limits.retries() && waited(limits.retryMillis() << attempt)) {
                    tally.retried(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                    continue;
                }
                failure = e instanceof IOException io ? io : new IOException(e.toString(), e);
                fetchFailed = true;
                return NONE;
            }
            byte[] bytes = piece.bytes().length > len ? Arrays.copyOf(piece.bytes(), len) : piece.bytes();
            tally.settle(len, bytes.length);
            fetched += bytes.length;
            if (piece.total() > 0) length = piece.total();
            kept = new Kept(offset, bytes);
            return bytes.clone();
        }
    }

    // False when the reader stopped wanting the file during the wait.
    private boolean waited(long millis) {
        long until = System.nanoTime() + millis * 1_000_000L;
        try {
            for (long left = millis; left > 0; left = (until - System.nanoTime()) / 1_000_000L) {
                if (!wanted.getAsBoolean()) return false;
                Thread.sleep(Math.min(left, WAIT_STEP_MILLIS));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        return wanted.getAsBoolean();
    }

    // A file on one host, each part asked for by its own Range request: a redirect to any other host is refused, and no
    // more of an answer is read than the part asked for, whatever the host sends.
    public static Ranges http(HttpTransport transport, URI file, RangedReader.Ask ask) {
        RangedReader reader = new RangedReader(transport, file, ask, at -> WebMediaFetch.sameOrigin(file, at));
        return (from, length) -> {
            WebMediaFetch.Body body = reader.open(from, from + length - 1, RangedReader.Whole.REFUSE);
            try {
                byte[] bytes = readUpTo(body.stream(), length, System.nanoTime() + PART_NANOS);
                // An answer read to its stated end hands its connection back for the next request instead of closing.
                if (bytes.length == length && body.length() == length) body.stream().read();
                return new Piece(bytes, body.total());
            } finally {
                body.close();
            }
        };
    }

    static byte[] readUpTo(InputStream in, int length, long deadlineNanos) throws IOException {
        byte[] bytes = new byte[length];
        int got = 0;
        while (got < length) {
            int n = in.read(bytes, got, Math.min(64 * 1024, length - got));
            if (n < 0) break;
            got += n;
            if (System.nanoTime() - deadlineNanos > 0) throw new IOException("a part of the file took over 30 seconds");
        }
        return got == length ? bytes : Arrays.copyOf(bytes, got);
    }

    private byte[] refuse(String why) {
        failure = new IOException(why);
        return NONE;
    }

    @Override
    public IOException failure() {
        return failure;
    }

    // True when the source ended because fetching failed, which may pass; false when a limit or a stop ended it.
    public boolean fetchFailed() {
        return fetchFailed;
    }

    @Override
    public long fetchedBytes() {
        return fetched;
    }

    public int requests() {
        return requests;
    }

    public long keptBytes() {
        return kept.bytes().length;
    }

    @Override
    public long fetchedEnd(long offset) {
        Kept last = kept;
        long end = last.at() + last.bytes().length;
        return offset >= last.at() && offset <= end ? end : offset;
    }

    // A read in progress sees the failure at its next try and gives up; what it kept goes with the source.
    @Override
    public void close() {
        if (failure == null) failure = new IOException("it was closed");
    }

    private record Kept(long at, byte[] bytes) {
    }
}
