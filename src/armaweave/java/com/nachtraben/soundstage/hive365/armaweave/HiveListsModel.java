package com.nachtraben.soundstage.hive365.armaweave;

import com.nachtraben.soundstage.core.hive365.HiveAgo;
import com.nachtraben.soundstage.core.hive365.HiveLists;
import com.nachtraben.soundstage.core.hive365.HivePictures;
import com.nachtraben.soundstage.core.hive365.HiveSchedule;
import lombok.Getter;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

// What the History, Top 40 and Schedule pages show for one player: the station's lists, that player's chosen day and
// the row their last press landed on. Every text is bound as text, never as markup.
@Getter
public final class HiveListsModel {
    public interface Words {
        String get(String key, Object... args);
    }

    public record Recent(String id, String title, String artist, String art, String ago, boolean focused) {}

    public record Top(String id, String place, boolean podium, String title, String artist, String art,
                      boolean focused) {}

    public record DayChip(String id, String label, String number, boolean today, boolean selected) {}

    // One agenda row; kind is show, continued, gap or allday, and only the fields its kind draws are set.
    public record Agenda(String id, String kind, String time, boolean plusOne, boolean onAir, boolean upNext,
                         boolean past, String title, String dj, String art, String initial, String line,
                         boolean focused) {}

    public record Coming(String id, String when, String title, String dj, String art, String initial,
                         boolean focused) {}

    private List<Recent> recent = List.of();
    private List<Top> top40 = List.of();
    private String recentState = "loading";
    private String topState = "loading";
    private List<DayChip> days = List.of();
    private List<Agenda> agenda = List.of();
    private List<Coming> coming = List.of();
    private String scheduleState = "loading";
    private String zone = "";

    private int day;
    private String focus = "";
    private boolean comingShown;

    // The History page from Listen's Up next card focuses its first played row; from the Top 40 card, the first place.
    public void openHistory(boolean onTop40) {
        focus = onTop40 ? "top-0" : "recent-0";
    }

    // The row a day opens at, as the app scrolls it: Today at its first show not yet ended, another day at its start.
    public int firstCurrent() {
        if (day != 0) return 0;
        for (int i = 0; i < agenda.size(); i++) {
            Agenda a = agenda.get(i);
            if ((a.kind().equals("show") || a.kind().equals("continued")) && !a.past()) return i;
        }
        return 0;
    }

    public void openSchedule() {
        day = 0;
        focus = "";
    }

    // A press on one of these pages' rows or day chips, by the rows' shared id and the row's place among them; true
    // when it was one of theirs. The pressed row takes the focus ring, as the TV app's focus does.
    public boolean press(String id, int ordinal) {
        switch (id) {
            case "day" -> {
                if (ordinal < 0 || ordinal >= HiveSchedule.DAYS) return false;
                day = ordinal;
                focus = "";
            }
            case "recent-row" -> focus = "recent-" + ordinal;
            case "top-row" -> focus = "top-" + ordinal;
            case "agenda-row" -> focus = "agenda-" + ordinal;
            case "coming-row" -> focus = "coming-" + ordinal;
            default -> {
                return false;
            }
        }
        return true;
    }

    // Rebuilds the rows from the lists; art is named only once its picture is held.
    public void set(HiveLists lists, boolean recentHeard, boolean topHeard, boolean scheduleHeard, long now,
                    ZoneId zoneId, Locale locale, Words words, Predicate<String> artReady) {
        List<Recent> r = new ArrayList<>();
        for (int i = 0; i < lists.recent().size(); i++) {
            HiveLists.Played p = lists.recent().get(i);
            r.add(new Recent("recent-" + i, p.title(), p.artist(), tile(p.art(), artReady),
                    ago(HiveAgo.of(p.playedAtMillis(), now), words), focus.equals("recent-" + i)));
        }
        recent = r;
        recentState = state(recentHeard, lists.recent().isEmpty());
        List<Top> t = new ArrayList<>();
        for (int i = 0; i < lists.top40().size(); i++) {
            HiveLists.Top40 e = lists.top40().get(i);
            t.add(new Top("top-" + i, String.format(locale, "%d", e.place()), e.place() <= 3, e.title(), e.artist(),
                    tile(e.art(), artReady), focus.equals("top-" + i)));
        }
        top40 = t;
        topState = state(topHeard, lists.top40().isEmpty());
        schedule(lists.schedule(), scheduleHeard, now, zoneId, locale, words, artReady);
    }

    private void schedule(List<HiveLists.Show> shows, boolean heard, long now, ZoneId zoneId, Locale locale,
                          Words words, Predicate<String> artReady) {
        List<LocalDate> week = HiveSchedule.week(now, zoneId);
        List<DayChip> chips = new ArrayList<>();
        for (int i = 0; i < week.size(); i++) {
            LocalDate d = week.get(i);
            String label = i == 0 ? words.get("gui.soundstage.hive.schedule.today")
                    : d.getDayOfWeek().getDisplayName(TextStyle.SHORT, locale).toUpperCase(locale);
            chips.add(new DayChip("day-" + i, label, String.format(locale, "%d", d.getDayOfMonth()), i == 0,
                    i == day));
        }
        days = chips;
        LocalDate date = week.get(Math.min(day, week.size() - 1));
        HiveSchedule.Day plan = HiveSchedule.plan(shows, date, zoneId, now, locale);
        zone = words.get("gui.soundstage.hive.schedule.zone", plan.zoneLabel());
        scheduleState = heard ? "rows" : "loading";
        HiveSchedule.Row upNext = day == 0 ? HiveSchedule.upNext(plan) : null;
        String autoDj = words.get("gui.soundstage.hive.autodj");
        String beekeeper = words.get("gui.soundstage.hive.beekeeper");
        List<Agenda> rows = new ArrayList<>();
        List<HiveSchedule.Row> all = plan.rows();
        for (int i = 0; i < all.size(); i++) {
            HiveSchedule.Row row = all.get(i);
            String id = "agenda-" + i;
            boolean focused = focus.equals(id);
            String start = HiveSchedule.clock(row.startMillis(), zoneId, false, locale);
            String end = HiveSchedule.clock(row.endMillis(), zoneId, false, locale);
            String range = words.get("gui.soundstage.hive.range", start, end);
            HiveLists.Show s = row.show();
            rows.add(switch (row.kind()) {
                case SHOW -> new Agenda(id, "show", range, row.endsNextDay(), row.onAir(), row == upNext, row.past(),
                        s.title(), s.dj(), art(s.djArt(), artReady), initial(s.dj()), "", focused);
                case CONTINUED -> new Agenda(id, "continued", "", false, row.onAir(), false, row.past(), s.title(),
                        s.dj(), art(s.djArt(), artReady), initial(s.dj()),
                        words.get("gui.soundstage.hive.schedule.continues", dayName(row.fromDay(), locale), end),
                        focused);
                case GAP -> gap(id, range, beekeeper, autoDj, words, focused);
                case AUTODJ_BEFORE -> gap(id, words.get("gui.soundstage.hive.schedule.until", end), beekeeper,
                        autoDj, words, focused);
                case AUTODJ_AFTER -> gap(id, words.get("gui.soundstage.hive.schedule.from", start), beekeeper,
                        autoDj, words, focused);
                case AUTODJ_ALL_DAY -> new Agenda(id, "allday", "", false, false, false, false, "", "", "", "B",
                        words.get(day == 0 ? "gui.soundstage.hive.schedule.no_live_today"
                                : "gui.soundstage.hive.schedule.no_live_day", autoDj), focused);
            });
        }
        List<Coming> next = new ArrayList<>();
        List<HiveLists.Show> comingUp = HiveSchedule.comingUp(shows, date, zoneId);
        for (int i = 0; i < comingUp.size(); i++) {
            HiveLists.Show s = comingUp.get(i);
            String when = words.get("gui.soundstage.hive.schedule.coming_row",
                    dayName(HiveSchedule.day(s.startMillis(), zoneId), locale),
                    HiveSchedule.clock(s.startMillis(), zoneId, false, locale));
            next.add(new Coming("coming-" + i, when, s.title(), s.dj(), art(s.djArt(), artReady), initial(s.dj()),
                    focus.equals("coming-" + i)));
        }
        agenda = rows;
        coming = next;
        comingShown = !next.isEmpty();
    }

    private static Agenda gap(String id, String when, String beekeeper, String autoDj, Words words,
                              boolean focused) {
        return new Agenda(id, "gap", "", false, false, false, false, "", "", "", "B",
                words.get("gui.soundstage.hive.schedule.gap", when, beekeeper, autoDj), focused);
    }

    private static String state(boolean heard, boolean empty) {
        return !heard ? "loading" : empty ? "empty" : "rows";
    }

    private static String ago(HiveAgo ago, Words words) {
        return switch (ago.unit()) {
            case NOW -> words.get("gui.soundstage.hive.ago.now");
            case MINUTES -> words.get("gui.soundstage.hive.ago.minutes", ago.count());
            case HOURS -> words.get("gui.soundstage.hive.ago.hours", ago.count());
            case DAYS -> words.get("gui.soundstage.hive.ago.days", ago.count());
        };
    }

    private static String dayName(DayOfWeek d, Locale locale) {
        return d == null ? "" : d.getDisplayName(TextStyle.FULL, locale);
    }

    private static String initial(String name) {
        String letter = StationTvModel.initial(name);
        return letter.isEmpty() ? "?" : letter;
    }

    // A song's tile follows the app: its small cover, else the Beekeeper, which also stands in while the cover loads.
    private static String tile(String url, Predicate<String> ready) {
        String shown = HivePictures.shown(url, ready);
        return shown.isEmpty() ? "" : "mc:art:" + shown;
    }

    private static String art(String url, Predicate<String> ready) {
        return url == null || url.isEmpty() || !ready.test(url) ? "" : "mc:art:" + url;
    }
}
