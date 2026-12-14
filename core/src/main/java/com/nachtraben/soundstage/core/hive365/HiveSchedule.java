package com.nachtraben.soundstage.core.hive365;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

// The app's agenda: a day from local midnight to the next, with AutoDJ filling the hours between live shows.
public final class HiveSchedule {
    public static final int DAYS = 7;
    public static final int COMING_UP = 3;

    public enum Kind { SHOW, CONTINUED, GAP, AUTODJ_BEFORE, AUTODJ_AFTER, AUTODJ_ALL_DAY }

    // One row of a day: a show, the tail of the previous evening's show, or the AutoDJ between them.
    public record Row(Kind kind, HiveLists.Show show, long startMillis, long endMillis, boolean onAir,
                      boolean endsNextDay, boolean past, DayOfWeek fromDay) {}

    public record Day(LocalDate date, List<Row> rows, String zoneLabel) {}

    private HiveSchedule() {}

    public static List<LocalDate> week(long nowMillis, ZoneId zone) {
        LocalDate today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate();
        List<LocalDate> out = new ArrayList<>(DAYS);
        for (int i = 0; i < DAYS; i++) out.add(today.plusDays(i));
        return out;
    }

    // A show crossing midnight is on both days; on today, AutoDJ rows that have ended are dropped and past shows stay.
    public static Day plan(List<HiveLists.Show> all, LocalDate date, ZoneId zone, long nowMillis, Locale locale) {
        long dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli();
        long dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        List<HiveLists.Show> today = all.stream().filter(HiveLists.Show::liveShow)
                .filter(s -> s.startMillis() < dayEnd && s.endMillis() > dayStart)
                .sorted(Comparator.comparingLong(HiveLists.Show::startMillis)).toList();
        boolean isToday = nowMillis >= dayStart && nowMillis < dayEnd;
        List<Row> rows = new ArrayList<>();
        long prevEnd = -1;
        for (HiveLists.Show s : today) {
            long start = Math.max(s.startMillis(), dayStart);
            if (prevEnd < 0 && start > dayStart) filler(rows, isToday, nowMillis,
                    new Row(Kind.AUTODJ_BEFORE, null, dayStart, start, false, false, false, null));
            if (prevEnd >= 0 && prevEnd < start) filler(rows, isToday, nowMillis,
                    new Row(Kind.GAP, null, prevEnd, start, false, false, false, null));
            boolean onAir = s.onAir(nowMillis);
            boolean past = isToday && s.endMillis() <= nowMillis;
            if (s.startMillis() < dayStart) {
                DayOfWeek from = Instant.ofEpochMilli(s.startMillis()).atZone(zone).getDayOfWeek();
                rows.add(new Row(Kind.CONTINUED, s, s.startMillis(), s.endMillis(), onAir, false, past, from));
            } else {
                rows.add(new Row(Kind.SHOW, s, s.startMillis(), s.endMillis(), onAir, s.endMillis() > dayEnd, past,
                        null));
            }
            prevEnd = Math.max(prevEnd, Math.min(s.endMillis(), dayEnd));
        }
        if (prevEnd >= 0 && prevEnd < dayEnd) filler(rows, isToday, nowMillis,
                new Row(Kind.AUTODJ_AFTER, null, prevEnd, dayEnd, false, false, false, null));
        if (rows.isEmpty()) rows.add(new Row(Kind.AUTODJ_ALL_DAY, null, dayStart, dayEnd, false, false, false, null));
        return new Day(date, List.copyOf(rows), zoneLabel(date, zone, locale));
    }

    private static void filler(List<Row> rows, boolean isToday, long nowMillis, Row row) {
        if (!(isToday && row.endMillis() <= nowMillis)) rows.add(row);
    }

    // The next live shows after the day, below its own.
    public static List<HiveLists.Show> comingUp(List<HiveLists.Show> all, LocalDate date, ZoneId zone) {
        long dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        return all.stream().filter(s -> s.liveShow() && s.startMillis() >= dayEnd)
                .sorted(Comparator.comparingLong(HiveLists.Show::startMillis)).limit(COMING_UP).toList();
    }

    // Today's next show not yet on air, which the app tags "UP NEXT".
    public static Row upNext(Day today) {
        for (Row r : today.rows()) if (r.kind() == Kind.SHOW && !r.past() && !r.onAir()) return r;
        return null;
    }

    // The zone's short name at noon on the date, so a daylight-saving change shows from the right day.
    public static String zoneLabel(LocalDate date, ZoneId zone, Locale locale) {
        return ZonedDateTime.of(date, LocalTime.NOON, zone).format(DateTimeFormatter.ofPattern("zzz", locale));
    }

    public static String clock(long millis, ZoneId zone, boolean is24Hour, Locale locale) {
        ZonedDateTime t = Instant.ofEpochMilli(millis).atZone(zone);
        if (is24Hour) return t.format(DateTimeFormatter.ofPattern("HH:mm", locale));
        return t.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
                .replace(' ', ' ');
    }

    public static DayOfWeek day(long millis, ZoneId zone) {
        return Instant.ofEpochMilli(millis).atZone(zone).getDayOfWeek();
    }
}
