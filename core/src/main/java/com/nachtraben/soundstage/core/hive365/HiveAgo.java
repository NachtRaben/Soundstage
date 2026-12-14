package com.nachtraben.soundstage.core.hive365;

// How long ago a song played, in the app's units: just now, minutes, hours, then days.
public record HiveAgo(Unit unit, long count) {
    public enum Unit { NOW, MINUTES, HOURS, DAYS }

    public static HiveAgo of(long playedAtMillis, long nowMillis) {
        long min = Math.max(0, (nowMillis - playedAtMillis) / 60_000);
        if (min < 1) return new HiveAgo(Unit.NOW, 0);
        if (min < 60) return new HiveAgo(Unit.MINUTES, min);
        if (min < 24 * 60) return new HiveAgo(Unit.HOURS, min / 60);
        return new HiveAgo(Unit.DAYS, min / (24 * 60));
    }
}
