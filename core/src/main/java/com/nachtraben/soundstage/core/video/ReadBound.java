package com.nachtraben.soundstage.core.video;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.function.LongSupplier;

// How much of a host's answer one read may take, in bytes and in time, so what a host sends never sizes the
// server's memory or holds its threads. Each wait on the host is bounded apart by the transport's idle wait.
public final class ReadBound {

    // Why a read stopped: the answer was larger, or took longer, than its kind of fetch allows.
    public static final class Exceeded extends IOException {
        Exceeded(String message) {
            super(message);
        }
    }

    private final long maxBytes;
    private final long maxNanos;
    private final long start;
    private final LongSupplier clock;
    private long taken;

    public ReadBound(long maxBytes, Duration within) {
        this(maxBytes, within, System::nanoTime);
    }

    ReadBound(long maxBytes, Duration within, LongSupplier clock) {
        this.maxBytes = maxBytes;
        this.maxNanos = within.toNanos();
        this.clock = clock;
        this.start = clock.getAsLong();
    }

    // Before a read waits on the host.
    public void check() throws Exceeded {
        if (clock.getAsLong() - start > maxNanos) {
            throw new Exceeded("took longer than " + maxNanos / 1_000_000 + " ms");
        }
    }

    // After a read took `bytes`; one byte past the limit is enough to know it is passed.
    public void took(long bytes) throws Exceeded {
        taken += Math.max(0, bytes);
        if (taken > maxBytes) throw new Exceeded("larger than " + maxBytes + " bytes");
        check();
    }

    // At most this many bytes may be asked for by one read, to see the limit passed by one byte.
    public int allowance(int wanted) {
        if (wanted <= 0) return wanted;
        return (int) Math.max(1, Math.min(wanted, maxBytes - taken + 1));
    }

    public InputStream wrap(InputStream in) {
        return new FilterInputStream(in) {
            @Override
            public int read() throws IOException {
                check();
                int b = super.read();
                if (b >= 0) took(1);
                return b;
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                check();
                int read = super.read(buffer, offset, allowance(length));
                if (read > 0) took(read);
                return read;
            }

            @Override
            public long skip(long count) throws IOException {
                check();
                long skipped = super.skip(Math.min(count, allowance(Integer.MAX_VALUE)));
                took(skipped);
                return skipped;
            }
        };
    }
}
