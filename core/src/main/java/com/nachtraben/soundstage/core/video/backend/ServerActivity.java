package com.nachtraben.soundstage.core.video.backend;

import com.nachtraben.soundstage.core.video.UploadCap;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

// Counted as it happens, so the panel can say what happened while it was closed; read only while it is open.
public final class ServerActivity {

    public static final ServerActivity SERVER = new ServerActivity();

    // Two reads closer together than this, an operator's change pushed between seconds, keep the last rates.
    static final long MIN_SAMPLE_NANOS = 500_000_000L;

    private final LongAdder conversions = new LongAdder();
    private final LongAdder passes = new LongAdder();
    private final LongAdder stepsDown = new LongAdder();
    private final LongAdder heldOut = new LongAdder();
    private final LongAdder givenUp = new LongAdder();
    private final LongAdder failed = new LongAdder();
    private final AtomicInteger mostAtOnce = new AtomicInteger();
    private final LongAdder pictureBytes = new LongAdder();
    private final LongAdder soundBytes = new LongAdder();

    private long sampledNanos = -1;
    private long sampledPictureBytes;
    private long sampledSoundBytes;
    private Rates rates = Rates.NONE;

    public record Totals(long conversions, long passes, long stepsDown, long heldOut, long givenUp, long failed,
                         int mostAtOnce) {
        public static final Totals NONE = new Totals(0, 0, 0, 0, 0, 0, 0);
    }

    // `capBytesPerSecond` is the server's upload cap for pictures, 0 when none is set.
    public record Rates(long pictureBytesPerSecond, long pictureBytesPeak, long soundBytesPerSecond,
                       long soundBytesPeak, long capBytesPerSecond) {
        public static final Rates NONE = new Rates(0, 0, 0, 0);

        public Rates(long pictureBytesPerSecond, long pictureBytesPeak, long soundBytesPerSecond, long soundBytesPeak) {
            this(pictureBytesPerSecond, pictureBytesPeak, soundBytesPerSecond, soundBytesPeak, 0);
        }
    }

    public synchronized void reset() {
        conversions.reset();
        passes.reset();
        stepsDown.reset();
        heldOut.reset();
        givenUp.reset();
        failed.reset();
        mostAtOnce.set(0);
        pictureBytes.reset();
        soundBytes.reset();
        sampledNanos = -1;
        sampledPictureBytes = 0;
        sampledSoundBytes = 0;
        rates = Rates.NONE;
    }

    public void conversionStarted() {
        conversions.increment();
    }

    public void passStarted() {
        passes.increment();
    }

    public void steppedDown() {
        stepsDown.increment();
    }

    public void heldOut() {
        heldOut.increment();
    }

    public void gaveUp() {
        givenUp.increment();
    }

    public void runFailed() {
        failed.increment();
    }

    public void converting(int atOnce) {
        mostAtOnce.accumulateAndGet(atOnce, Math::max);
    }

    public void pictureSent(long bytes) {
        if (bytes > 0) pictureBytes.add(bytes);
    }

    public void soundSent(long bytes) {
        if (bytes > 0) soundBytes.add(bytes);
    }

    public Totals totals() {
        return new Totals(conversions.sum(), passes.sum(), stepsDown.sum(), heldOut.sum(), givenUp.sum(),
                failed.sum(), mostAtOnce.get());
    }

    public synchronized Rates rates(long nowNanos) {
        long pictures = pictureBytes.sum();
        long sound = soundBytes.sum();
        if (sampledNanos < 0) {
            sampledNanos = nowNanos;
            sampledPictureBytes = pictures;
            sampledSoundBytes = sound;
            return rates;
        }
        long elapsed = nowNanos - sampledNanos;
        if (elapsed < MIN_SAMPLE_NANOS) return rates;
        long picturesNow = perSecond(pictures - sampledPictureBytes, elapsed);
        long soundNow = perSecond(sound - sampledSoundBytes, elapsed);
        rates = new Rates(picturesNow, Math.max(rates.pictureBytesPeak(), picturesNow), soundNow,
                Math.max(rates.soundBytesPeak(), soundNow), UploadCap.SERVER.bytesPerSecond());
        sampledNanos = nowNanos;
        sampledPictureBytes = pictures;
        sampledSoundBytes = sound;
        return rates;
    }

    private static long perSecond(long bytes, long nanos) {
        return nanos <= 0 ? 0 : Math.round(Math.max(0, bytes) * 1e9 / nanos);
    }
}
