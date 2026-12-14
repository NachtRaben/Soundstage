package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.ProviderAttempt;
import java.util.Arrays;
import java.util.List;
import java.util.function.LongSupplier;

// This computer's pictures over two minutes, per second: shown, missed, skipped catching up, longest held, how early,
// decoder and copy time per picture, and decoder runs lost and taken up again.
public final class DecodeMetrics {

    public static final int SECONDS = 120;

    public record Snapshot(int shown, double frameMs, long missed, long caughtUp, double longestHoldMs,
                           double readyAheadMs, double decodeMs, double copyMs, double handMs,
                           double handWorstMs, long reopened, long stops,
                           String provider, List<ProviderAttempt> skipped, int[] shownPerSecond, int[] missedPerSecond,
                           int[] providerPerSecond, String[] providers) {

        public double filmRate() {
            return frameMs > 0 ? 1000 / frameMs : Double.NaN;
        }
    }

    private final LongSupplier nanos;
    private final int[] shown = new int[SECONDS];
    private final int[] missed = new int[SECONDS];
    private final int[] caughtUp = new int[SECONDS];
    private final double[] longestHold = new double[SECONDS];
    private final double[] readyAhead = new double[SECONDS];
    private final double[] frameMs = new double[SECONDS];
    private final long[] decodeNanos = new long[SECONDS];
    private final int[] decodes = new int[SECONDS];
    private final int[] reopened = new int[SECONDS];
    private final long[] copyNanos = new long[SECONDS];
    private final int[] copies = new int[SECONDS];
    // The render thread's time on each picture this second and the last whole one, for a median and a worst.
    private long[] handNow = new long[256];
    private long[] handLast = new long[256];
    private int handNowCount;
    private int handLastCount;
    private final int[] providerAt = new int[SECONDS];
    private final String[] providers = new String[8];
    private int providerCount;
    private int provider = -1;
    private long second = Long.MIN_VALUE;
    private long stops;
    private List<ProviderAttempt> skipped = List.of();

    public DecodeMetrics(LongSupplier nanos) {
        this.nanos = nanos;
        Arrays.fill(providerAt, -1);
        Arrays.fill(longestHold, Double.NaN);
        Arrays.fill(readyAhead, Double.NaN);
        Arrays.fill(frameMs, Double.NaN);
    }

    // A picture put on the screen; `holdMs` is how long the one before it stayed up, NaN when not steady.
    public synchronized void shown(double holdMs, double filmFrameMs) {
        int i = slot();
        shown[i]++;
        if (!Double.isNaN(holdMs) && !(holdMs <= longestHold[i])) longestHold[i] = holdMs;
        if (!Double.isNaN(filmFrameMs)) frameMs[i] = filmFrameMs;
    }

    public synchronized void missed(long count) {
        missed[slot()] += (int) Math.max(0, count);
    }

    public synchronized void caughtUp(long count) {
        caughtUp[slot()] += (int) Math.max(0, count);
    }

    // How long before its time a picture was ready; below zero is late.
    public synchronized void ready(double aheadMs) {
        int i = slot();
        if (!(aheadMs >= readyAhead[i])) readyAhead[i] = aheadMs;
    }

    // One picture's time through the decoder; -1 where a decoder can't say.
    public synchronized void decoded(long nanos) {
        if (nanos < 0) return;
        int i = slot();
        decodeNanos[i] += nanos;
        decodes[i]++;
    }

    public synchronized void reopened(long count) {
        reopened[slot()] += (int) Math.max(0, count);
    }

    // Why the decoders before the one in use were passed over, each provider's last attempt; empty when none were.
    public synchronized void skipped(List<ProviderAttempt> why) {
        skipped = why == null ? List.of() : List.copyOf(why);
    }

    public synchronized void copied(long nanos) {
        int i = slot();
        copyNanos[i] += Math.max(0, nanos);
        copies[i]++;
    }

    // The render thread's own time to put one picture on its texture.
    public synchronized void handed(long nanos) {
        slot();
        if (handNowCount < handNow.length) handNow[handNowCount++] = Math.max(0, nanos);
    }

    public synchronized void stopped() {
        slot();
        stops++;
    }

    // The module's provider now decoding; a name not seen before takes the next of a few kept names.
    public synchronized void provider(String id) {
        if (id == null) return;
        for (int k = 0; k < providerCount; k++) {
            if (providers[k].equals(id)) {
                provider = k;
                providerAt[slot()] = k;
                return;
            }
        }
        if (providerCount == providers.length) return;
        providers[providerCount] = id;
        provider = providerCount++;
        providerAt[slot()] = provider;
    }

    // The single figures are of the last whole second, the counts of two minutes.
    public synchronized Snapshot snapshot() {
        slot();
        long now = second;
        // The whole seconds only: the one under way would always show as empty.
        int[] shownAt = new int[SECONDS - 1];
        int[] missedAt = new int[SECONDS - 1];
        int[] who = new int[SECONDS - 1];
        long missedAll = 0;
        long caughtUpAll = 0;
        long reopenedAll = 0;
        double film = Double.NaN;
        for (int age = SECONDS - 1; age >= 1; age--) {
            int i = index(now - age);
            int out = SECONDS - 1 - age;
            shownAt[out] = shown[i];
            missedAt[out] = missed[i];
            who[out] = providerAt[i];
            missedAll += missed[i];
            caughtUpAll += caughtUp[i];
            reopenedAll += reopened[i];
            if (!Double.isNaN(frameMs[i])) film = frameMs[i];
        }
        int last = index(now - 1);
        double copy = copies[last] == 0 ? Double.NaN : copyNanos[last] / 1e6 / copies[last];
        double decode = decodes[last] == 0 ? Double.NaN : decodeNanos[last] / 1e6 / decodes[last];
        long[] hand = Arrays.copyOf(handLast, handLastCount);
        Arrays.sort(hand);
        double handMs = hand.length == 0 ? Double.NaN : hand[hand.length / 2] / 1e6;
        double handWorstMs = hand.length == 0 ? Double.NaN : hand[hand.length - 1] / 1e6;
        return new Snapshot(shown[last], film, missedAll, caughtUpAll, longestHold[last], readyAhead[last], decode,
                copy, handMs, handWorstMs, reopenedAll, stops, provider < 0 ? null : providers[provider], skipped,
                shownAt, missedAt, who, Arrays.copyOf(providers, providerCount));
    }

    // The bucket of the current second, emptying those passed over since the last call.
    private int slot() {
        long now = Math.floorDiv(nanos.getAsLong(), 1_000_000_000L);
        if (second == Long.MIN_VALUE) second = now - SECONDS;
        long gap = Math.min(SECONDS, now - second);
        if (gap > 0) {
            long[] last = handLast;
            handLast = handNow;
            handNow = last;
            handLastCount = gap == 1 ? handNowCount : 0;
            handNowCount = 0;
        }
        for (long s = 1; s <= gap; s++) {
            int i = index(second + s);
            shown[i] = 0;
            missed[i] = 0;
            caughtUp[i] = 0;
            longestHold[i] = Double.NaN;
            readyAhead[i] = Double.NaN;
            frameMs[i] = Double.NaN;
            decodeNanos[i] = 0;
            decodes[i] = 0;
            reopened[i] = 0;
            copyNanos[i] = 0;
            copies[i] = 0;
            providerAt[i] = s == gap ? provider : -1;
        }
        if (now > second) second = now;
        return index(second);
    }

    private static int index(long second) {
        return (int) Math.floorMod(second, SECONDS);
    }
}
