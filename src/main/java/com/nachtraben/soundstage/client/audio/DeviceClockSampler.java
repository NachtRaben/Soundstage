package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.core.DeviceClockMap;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.SOFTDeviceClock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;

public final class DeviceClockSampler {

    private DeviceClockSampler() {}

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    public record DeviceTime(long heardOffsetNanos, long latencyNanos) {}

    static final long RETRY_NANOS = 5_000_000_000L;


    private static final DeviceClockMap MAP = new DeviceClockMap();
    private static final long[] READING = new long[2];
    private static long device;
    private static boolean described;
    private static long retryAtNanos;
    private static int refusals;
    private static int lastRefusal;

    private static volatile DeviceTime current;

    public static DeviceTime current() {
        return current;
    }

    public static void sample() {
        if (!JitterAudioStream.readsDeviceClock()) return;
        long context = ALC10.alcGetCurrentContext();
        long active = context == 0L ? 0L : ALC10.alcGetContextsDevice(context);
        if (active == 0L) return;
        if (active != device) {
            device = active;
            MAP.reset();
            described = false;
            current = null;
            retryAtNanos = 0L;
            refusals = 0;
        }
        if (retryAtNanos != 0L && System.nanoTime() < retryAtNanos) return;
        ALC10.alcGetError(active);
        SOFTDeviceClock.alcGetInteger64vSOFT(active, SOFTDeviceClock.ALC_DEVICE_CLOCK_LATENCY_SOFT, READING);
        long now = System.nanoTime();
        int error = ALC10.alcGetError(active);
        if (error != ALC10.ALC_NO_ERROR) {
            refusals++;
            lastRefusal = error;
            retryAtNanos = now + RETRY_NANOS;
            if (refusals == 1) {
                LOGGER.warn("the audio device refused its clock and latency (ALC error {}); speaker "
                        + "animation and screens follow the fill estimate until it answers, asked again every {} s",
                        error, RETRY_NANOS / 1_000_000_000L);
            }
            return;
        }
        if (refusals > 0) {
            LOGGER.info(
                    "the audio device reports its clock again, after {} refusal(s), the last ALC error {}",
                    refusals, lastRefusal);
            refusals = 0;
        }
        retryAtNanos = 0L;
        long reported = READING[1];
        if (!described) {
            described = true;
            String millis = String.format(Locale.ROOT, "%.1f", reported / 1e6);
            if (reported > DeviceClockMap.MAX_LATENCY_NANOS) {
                LOGGER.info("the sound device plays sound {} ms after mixing it; speakers allow for {} ms "
                        + "at most", millis, DeviceClockMap.MAX_LATENCY_NANOS / 1_000_000L);
            } else {
                LOGGER.info("the sound device plays sound {} ms after mixing it", millis);
            }
        }
        MAP.offer(READING[0], reported, now);
        long offset = MAP.heardOffsetNanos();
        if (offset != DeviceClockMap.UNKNOWN) {
            long mapLatency = MAP.latencyNanos();
            DeviceTime published = current;
            if (published == null || published.heardOffsetNanos() != offset
                    || published.latencyNanos() != mapLatency) {
                current = new DeviceTime(offset, mapLatency);
            }
        }
    }
}
