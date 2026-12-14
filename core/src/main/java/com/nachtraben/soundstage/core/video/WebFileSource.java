package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.container.ByteSource;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

// A web file read by range on its reader's own thread. The demuxers read in aligned 32 KiB blocks; each read is served
// from a fetched piece of whole blocks, and the first piece is kept for the run.
public final class WebFileSource implements ByteSource, FailingSource {

    static final int DEMUX_BLOCK = 32 << 10;
    public static final int PIECE = 8 * DEMUX_BLOCK;
    private static final int KEPT = 4;
    private static final int READ_BYTES = 64 << 10;
    // A piece that fails is asked for again this many times, a little apart, before the read fails.
    static final int RETRIES = 2;
    private static final long RETRY_MILLIS = 500;

    private final WebFile file;
    private final long length;
    private final byte[] first;
    private final long[] keptAt = new long[KEPT];
    private final byte[][] kept = new byte[KEPT][];
    private int next;
    private volatile long fetched;
    private volatile boolean closed;
    private volatile IOException failure;

    // The first piece comes with the file's length, so opening costs one request.
    WebFileSource(WebFile file) throws IOException {
        this.file = file;
        try (WebMediaFetch.Body body = file.open(0, PIECE - 1)) {
            // A host that answers no ranges states no size a later piece could be asked against.
            long total = body.ranged() ? body.total() : -1;
            long sent = body.length() < 0 ? PIECE : Math.min(body.length(), PIECE);
            this.length = total >= 0 ? total : sent;
            if (length <= 0) throw new IOException("the host gave no length");
            if (total < 0 && length >= PIECE) throw new IOException("the host cannot answer by range");
            this.first = answer(body, 0, (int) Math.min(PIECE, length), file.name());
        }
        if (first.length < Math.min(PIECE, length)) throw new IOException("the host ended the first piece early");
        fetched = first.length;
        Arrays.fill(keptAt, -1);
    }

    @Override
    public long length() {
        return length;
    }

    @Override
    public synchronized byte[] read(long offset, int len) {
        if (closed || failure != null || offset < 0 || offset >= length || len <= 0) return new byte[0];
        int n = (int) Math.min(len, length - offset);
        byte[] out = new byte[n];
        int done = 0;
        while (done < n) {
            long at = offset + done;
            long start = at - at % PIECE;
            byte[] block = piece(start);
            if (block == null) return Arrays.copyOf(out, done);
            int from = (int) (at - start);
            int take = Math.min(n - done, block.length - from);
            if (take <= 0) return Arrays.copyOf(out, done);
            System.arraycopy(block, from, out, done, take);
            done += take;
        }
        return out;
    }

    @Override
    public long fetchedBytes() {
        return fetched;
    }

    @Override
    public IOException failure() {
        return failure;
    }

    @Override
    public void close() {
        closed = true;
    }

    private byte[] piece(long start) {
        if (start == 0) return first;
        for (int i = 0; i < KEPT; i++) {
            if (keptAt[i] == start) return kept[i];
        }
        byte[] data = fetch(start, Math.min(length, start + PIECE) - 1);
        if (data == null) return null;
        fetched += data.length;
        keptAt[next] = start;
        kept[next] = data;
        next = (next + 1) % KEPT;
        return data;
    }

    // A whole piece, or null once it failed every try; the failure is kept, so the run ends with it, not as at an end.
    private byte[] fetch(long start, long end) {
        int n = (int) (end - start + 1);
        for (int attempt = 0; ; attempt++) {
            if (closed || file.closed()) return null;
            try (WebMediaFetch.Body body = file.open(start, end)) {
                byte[] data = answer(body, start, n, file.name());
                if (data.length == n) return data;
                throw new IOException("the host ended a piece early");
            } catch (WebMediaFetch.Refused e) {
                failure = e;
                return null;
            } catch (IOException | RuntimeException e) {
                if (closed || file.closed()) return null;
                if (attempt >= RETRIES || !pause(RETRY_MILLIS << attempt)) {
                    failure = e instanceof IOException io ? io : new IOException(e.toString(), e);
                    return null;
                }
            }
        }
    }

    // Up to n bytes from the answer; one read on past them hands an answer read to its end back for the next piece.
    private static byte[] answer(WebMediaFetch.Body body, long start, int n, String name) throws IOException {
        InputStream in = body.stream();
        byte[] data = new byte[n];
        int done = 0;
        while (done < n) {
            long readFrom = System.nanoTime();
            int got = in.read(data, done, Math.min(READ_BYTES, n - done));
            long waited = (System.nanoTime() - readFrom) / 1_000_000L;
            if (waited >= StallLog.MIN_MILLIS) StallLog.note("library bytes", name, "byte " + (start + done), waited);
            if (got < 0) return Arrays.copyOf(data, done);
            done += got;
        }
        if (body.length() == n) in.read();
        return data;
    }

    private static boolean pause(long millis) {
        try {
            Thread.sleep(millis);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
