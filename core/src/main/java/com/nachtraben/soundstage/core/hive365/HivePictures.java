package com.nachtraben.soundstage.core.hive365;

import java.util.BitSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

// Which pictures a station's pages show first, and the sizes asked of the cover art archive, as the Hive365 app does:
// a list tile is the 250 px copy, and a song with no cover of its own shows the Beekeeper.
public final class HivePictures {
    // The rows of each list a page shows before it is scrolled.
    public static final int FIRST_ROWS = 8;
    private static final String[] ARCHIVES = {"https://coverartarchive.org/", "http://coverartarchive.org/"};
    private static final String[] TYPES = {".jpg", ".jpeg", ".png"};
    private static final String[] SIZES = {"-250", "-500", "-1200"};
    public static final String BEEKEEPER = FeaturedStations.HIVE365.autoDjArt();

    private HivePictures() {
    }

    // The archive's 500 px copy, which the pages draw large; any other address is used as given.
    public static String cover(String url) {
        return sized(url, "-500");
    }

    // The archive's 250 px copy, which a list tile draws; any other address is used as given.
    public static String tile(String url) {
        return sized(url, "-250");
    }

    // As the Hive365 app does: an archive picture at any size, or none, is asked at this one; nothing else changes.
    private static String sized(String url, String size) {
        if (url == null || !archive(url) || url.indexOf('?') >= 0 || url.indexOf('#') >= 0) return url;
        int dot = url.lastIndexOf('.');
        String type = dot < 0 ? "" : url.substring(dot);
        if (!oneOf(type, TYPES)) return url;
        String stem = url.substring(0, dot);
        for (String s : SIZES) {
            if (stem.endsWith(s)) {
                stem = stem.substring(0, stem.length() - s.length());
                break;
            }
        }
        return stem + size + type;
    }

    private static boolean archive(String url) {
        for (String a : ARCHIVES) if (url.regionMatches(true, 0, a, 0, a.length())) return true;
        return false;
    }

    private static boolean oneOf(String type, String[] types) {
        for (String t : types) if (t.equalsIgnoreCase(type)) return true;
        return false;
    }

    // What a tile asks for, in order: its small copy, the address as given, then the Beekeeper.
    public static List<String> chain(String url) {
        Set<String> out = new LinkedHashSet<>();
        if (url != null && !url.isBlank()) {
            out.add(tile(url));
            out.add(url);
            // The archive lacks small copies of some covers; the full picture is still there.
            out.add(sized(url, ""));
        }
        out.add(BEEKEEPER);
        return List.copyOf(out);
    }

    // The first picture of a tile's chain that is held: the cover once it has arrived, the Beekeeper until then.
    public static String shown(String url, Predicate<String> held) {
        for (String candidate : chain(url)) if (held.test(candidate)) return candidate;
        return "";
    }

    // The one picture a tile asks for: the first of its chain that hasn't failed, so a missing small copy falls back to
    // the address as given and then the Beekeeper.
    public static String asking(String url, Predicate<String> failed) {
        List<String> chain = chain(url);
        for (String candidate : chain) if (!failed.test(candidate)) return candidate;
        return chain.get(chain.size() - 1);
    }

    // Now playing, the DJ, and up next (or the last song played when nothing is queued), as the card shows them.
    public static List<String> first(StationNowPlaying np, Predicate<String> failed) {
        Set<String> out = new LinkedHashSet<>();
        if (!np.placeholderArt()) add(out, np.art());
        add(out, np.djArt());
        add(out, asking(footer(np), failed));
        return List.copyOf(out);
    }

    // Which of the card's pictures are held, a bit each (now playing, the DJ, the footer's song); the card is rebuilt
    // whenever this changes, so each picture shows as it arrives.
    public static int cardHeld(StationNowPlaying np, Predicate<String> held, Predicate<String> failed) {
        return bit(np.placeholderArt() ? "" : np.art(), held, 1) | bit(np.djArt(), held, 2)
                | bit(asking(footer(np), failed), held, 4);
    }

    // The song the card's footer shows: up next while no DJ is live, otherwise the last song played.
    private static String footer(StationNowPlaying np) {
        boolean upNext = !np.live() && !np.nextTitle().isEmpty();
        return upNext ? np.nextArt() : np.history().isEmpty() ? "" : np.history().get(0).art();
    }

    private static int bit(String url, Predicate<String> held, int bit) {
        return url == null || url.isEmpty() || held.test(url) ? bit : 0;
    }

    // Which picture each of a list's first rows shows, two bits a row by its place in the row's chain (0: none held),
    // so a cover replacing the Beekeeper changes it.
    public static int tilesShown(List<HiveLists.Top40> rows, int first, Predicate<String> held) {
        int key = 0;
        for (int i = 0; i < Math.min(first, rows.size()); i++) key |= place(rows.get(i).art(), held) << 2 * i;
        return key;
    }

    private static int place(String url, Predicate<String> held) {
        List<String> chain = chain(url);
        for (int i = 0; i < chain.size(); i++) if (held.test(chain.get(i))) return i + 1;
        return 0;
    }

    // The first screenful of History, Top 40 and the schedule, top rows first; never a whole list.
    public static List<String> first(HiveLists lists, Predicate<String> failed) {
        Set<String> out = new LinkedHashSet<>();
        add(out, BEEKEEPER);
        for (int i = 0; i < FIRST_ROWS; i++) {
            if (i < lists.recent().size()) add(out, asking(lists.recent().get(i).art(), failed));
            if (i < lists.top40().size()) add(out, asking(lists.top40().get(i).art(), failed));
        }
        for (int i = 0; i < Math.min(FIRST_ROWS, lists.schedule().size()); i++) add(out,
                lists.schedule().get(i).djArt());
        return List.copyOf(out);
    }

    // What a station page asks for, top rows first: on History or Top 40 the rows in sight (the first screenful before
    // the page has drawn), on the schedule its shows; then, for lists new to the page, each list's first screenful.
    public static List<String> asked(HiveLists lists, String page, Supplier<BitSet> recentInSight,
                                     Supplier<BitSet> topInSight, boolean fresh, Predicate<String> failed) {
        Set<String> out = new LinkedHashSet<>();
        switch (page) {
            case "history", "top40" -> {
                BitSet recent = recentInSight.get(), top = topInSight.get();
                int rows = Math.max(lists.recent().size(), lists.top40().size());
                for (int i = 0; i < rows; i++) {
                    if (i < lists.recent().size() && sighted(recent, i)) {
                        add(out, asking(lists.recent().get(i).art(), failed));
                    }
                    if (i < lists.top40().size() && sighted(top, i)) {
                        add(out, asking(lists.top40().get(i).art(), failed));
                    }
                }
            }
            case "schedule" -> {
                for (HiveLists.Show s : lists.schedule()) add(out, s.djArt());
            }
            default -> {
            }
        }
        if (fresh) out.addAll(first(lists, failed));
        return List.copyOf(out);
    }

    private static boolean sighted(BitSet rows, int i) {
        return rows == null ? i < FIRST_ROWS : rows.get(i);
    }

    private static void add(Set<String> out, String url) {
        if (url != null && !url.isEmpty()) out.add(url);
    }
}
