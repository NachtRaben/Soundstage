package com.nachtraben.soundstage.hive365.client;

import com.nachtraben.soundstage.client.video.SubtitleLanguage;
import com.nachtraben.soundstage.core.hive365.HiveLists;
import com.nachtraben.soundstage.core.hive365.HiveLocale;
import com.nachtraben.soundstage.core.hive365.HivePictures;
import com.nachtraben.soundstage.core.hive365.ScrollWatch;
import com.nachtraben.soundstage.hive365.armaweave.StationTvModel;
import dev.armadeus.armalib.ui.ArtworkCache;
import net.minecraft.network.chat.Component;

import java.util.BitSet;
import java.util.Set;
import java.util.HashSet;
import java.time.ZoneId;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Predicate;

// Brings one screen's History, Top 40 and Schedule pages up to the client's store, the clock's minute and the art
// held, rebuilding only when one of them changed. Art is asked for the rows in sight and each list's first screenful.
final class HiveListsView {
    private static final String STATION = "hive365";
    private long stamp = Long.MIN_VALUE;
    private long minute = Long.MIN_VALUE;
    private int ready = -1;
    private String page = "";
    private boolean showArt;
    private int newsIndex = -1;
    private long checked;
    private final ScrollWatch scroll = new ScrollWatch();

    // The scroll offset of the list holding a row, by the row's id; NaN when it is not on show.
    interface Offsets {
        float of(String id);
    }

    // A press changed what the rows show; the next update rebuilds them.
    void invalidate() {
        stamp = Long.MIN_VALUE;
        checked = 0;
    }

    boolean update(StationTvModel model, boolean art, int shownNews, Function<String, BitSet> inView, boolean arrived,
                  Offsets offsets) {
        long now = System.currentTimeMillis();
        String on = model.getPage();
        // A picture landing, a scroll or anything the player did shows at once; rows in sight are otherwise asked for
        // each second.
        boolean listed = on.equals("history") || on.equals("top40");
        boolean scrolled = listed && scroll.moved(offsets.of("recent-row-0"), offsets.of("top-row-0"));
        if (!listed) scroll.reset();
        if (!arrived && !scrolled && now - checked < 1000 && HiveListsClient.stamp() == stamp && on.equals(page)
                && shownNews == newsIndex && art == showArt) {
            return false;
        }
        checked = now;
        HiveLists lists = HiveListsClient.get(STATION);
        long st = HiveListsClient.stamp();
        // Lists new to this page, or pictures just switched on: History and Top 40 start fetching while another page
        // is on show, since the cover archive takes seconds a picture.
        if (art) {
            boolean fresh = st != stamp || !showArt;
            for (String url : HivePictures.asked(lists, on, () -> inView.apply("recent-row"),
                    () -> inView.apply("top-row"), fresh, ArtworkCache::failed)) {
                ArtworkCache.get(url);
            }
        }
        Set<String> shown = pictures(lists, on);
        Predicate<String> wanted = url -> art && url != null && !url.isEmpty() && shown.contains(url)
                && ArtworkCache.holds(url);
        int held = 0;
        for (String url : shown) if (wanted.test(url)) held++;
        if (st == stamp && now / 60_000 == minute && held == ready && on.equals(page) && art == showArt
                && shownNews == newsIndex) {
            return false;
        }
        stamp = st;
        minute = now / 60_000;
        ready = held;
        page = on;
        showArt = art;
        newsIndex = shownNews;
        Locale locale = HiveLocale.forGameLanguage(SubtitleLanguage.gameLanguage());
        ZoneId zone = ZoneId.systemDefault();
        model.getLists().set(lists, HiveListsClient.heard(STATION, HiveLists.Part.RECENT),
                HiveListsClient.heard(STATION, HiveLists.Part.TOP40),
                HiveListsClient.heard(STATION, HiveLists.Part.SCHEDULE), now, zone, locale,
                (key, args) -> Component.translatable(key, args).getString(), wanted);
        return true;
    }

    // The pictures the page in view can show; one held is shown, whether or not its row is in sight.
    private static Set<String> pictures(HiveLists lists, String page) {
        Set<String> out = new HashSet<>();
        switch (page) {
            case "history", "top40" -> {
                for (HiveLists.Played p : lists.recent()) out.addAll(HivePictures.chain(p.art()));
                for (HiveLists.Top40 t : lists.top40()) out.addAll(HivePictures.chain(t.art()));
            }
            case "schedule" -> {
                for (HiveLists.Show s : lists.schedule()) out.add(s.djArt());
            }
            default -> {
            }
        }
        return out;
    }
}
