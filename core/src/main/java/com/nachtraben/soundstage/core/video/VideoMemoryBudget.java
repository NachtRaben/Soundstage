package com.nachtraben.soundstage.core.video;

public final class VideoMemoryBudget {

    // Room for one 2160p 10-bit picture's planes and its decoder, about 400 MB, beside a few smaller films.
    public static final long CLIENT_BYTES = 512L * 1024 * 1024;

    private final long limit;
    private long held;

    public VideoMemoryBudget(long limit) {
        if (limit <= 0) throw new IllegalArgumentException("a budget holds something: " + limit);
        this.limit = limit;
    }

    public static long decodingBytes(long codedPixels, int pictures) {
        return decodingBytes(codedPixels, pictures, 1);
    }

    public static long decodingBytes(long codedPixels, int pictures, int references) {
        if (codedPixels <= 0) return 0;
        return codedPixels * 3 * pictures / 2 + decoderBytes(codedPixels, references);
    }

    public static long decoderBytes(long codedPixels, int references) {
        if (codedPixels <= 0) return 0;
        return codedPixels * 3 * (Math.max(1, references) + 1) / 2;
    }

    public long limit() {
        return limit;
    }

    public synchronized long held() {
        return held;
    }

    public Share share() {
        return new Share();
    }

    public final class Share {
        private long bytes;

        private Share() {
        }

        public boolean hold(long wanted) {
            if (wanted < 0) throw new IllegalArgumentException("a share holds no less than nothing: " + wanted);
            synchronized (VideoMemoryBudget.this) {
                long growth = wanted - bytes;
                if (growth > 0 && held + growth > limit()) return false;
                held += growth;
                bytes = wanted;
                return true;
            }
        }

        public long held() {
            synchronized (VideoMemoryBudget.this) {
                return bytes;
            }
        }

        public void release() {
            hold(0);
        }
    }
}
