package com.nachtraben.soundstage.core;

// OpenAL Soft fades a paused sound out over its next mix and keeps the position where that fade began, so a resume
// plays the faded stretch again. Before 1.23 the fade is the whole mix, at most 1024 samples; from 1.23 at most 64.
public final class PauseFade {

    static final int MAX_MIX_SAMPLES = 1024;
    static final int SHORT_FADE_SAMPLES = 64;
    private static final String SOFT = "ALSOFT ";
    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    private PauseFade() {
    }

    // The faded stretch in the device's time; 0 when the engine is not OpenAL Soft or the device doesn't say how fast
    // and how often it mixes.
    public static long nanos(String alVersion, int frequency, int refreshHz) {
        if (alVersion == null || frequency <= 0 || refreshHz <= 0) return 0L;
        int at = alVersion.indexOf(SOFT);
        if (at < 0) return 0L;
        int start = at + SOFT.length();
        int majorEnd = digitsEnd(alVersion, start);
        if (majorEnd == start || majorEnd >= alVersion.length() || alVersion.charAt(majorEnd) != '.') return 0L;
        int minorEnd = digitsEnd(alVersion, majorEnd + 1);
        if (minorEnd == majorEnd + 1) return 0L;
        int major = Integer.parseInt(alVersion, start, majorEnd, 10);
        int minor = Integer.parseInt(alVersion, majorEnd + 1, minorEnd, 10);
        int mix = Math.min(MAX_MIX_SAMPLES, Math.round((float) frequency / refreshHz));
        boolean shortFade = major > 1 || minor >= 23;
        int samples = shortFade ? Math.min(mix, SHORT_FADE_SAMPLES) : mix;
        return samples * NANOS_PER_SECOND / frequency;
    }

    // The same stretch in a source's own samples, for a source played at its own rate.
    public static int sourceSamples(long fadeNanos, float sampleRate) {
        if (fadeNanos <= 0L || !(sampleRate > 0f)) return 0;
        return (int) Math.round(fadeNanos * (double) sampleRate / NANOS_PER_SECOND);
    }

    private static int digitsEnd(String text, int from) {
        int end = from;
        while (end < text.length() && end - from < 4 && text.charAt(end) >= '0' && text.charAt(end) <= '9') end++;
        return end;
    }
}
