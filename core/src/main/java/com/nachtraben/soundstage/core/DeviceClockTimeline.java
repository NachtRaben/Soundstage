package com.nachtraben.soundstage.core;

import java.util.Arrays;
import java.util.Collection;
import java.util.OptionalDouble;

public final class DeviceClockTimeline {

    private DeviceClockTimeline() {}

    public record Point(double groupSample, long deviceClockNanos) {}

    public static OptionalDouble medianAt(Collection<Point> points, long targetClockNanos,
                                          int sampleRate, long maximumAgeNanos) {
        if (points == null || points.isEmpty() || sampleRate <= 0 || maximumAgeNanos < 0) {
            return OptionalDouble.empty();
        }

        // Unboxed: a sort of doubles orders them as Double's own comparison does.
        double[] projected = new double[points.size()];
        int count = 0;
        for (Point point : points) {
            if (point == null || !Double.isFinite(point.groupSample())) continue;
            long age = targetClockNanos - point.deviceClockNanos();
            if (age < 0 || age > maximumAgeNanos) continue;
            // A collection another thread adds to can hold more than its size said.
            if (count == projected.length) projected = Arrays.copyOf(projected, count * 2 + 1);
            projected[count++] =point.groupSample() + age * (sampleRate / 1_000_000_000.0);
        }
        if (count == 0) return OptionalDouble.empty();

        Arrays.sort(projected, 0, count);
        int middle = count / 2;
        double median = count % 2 == 0
                ? (projected[middle - 1] + projected[middle]) / 2.0
                : projected[middle];
        return OptionalDouble.of(median);
    }
}
