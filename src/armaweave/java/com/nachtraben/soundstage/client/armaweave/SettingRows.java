package com.nachtraben.soundstage.client.armaweave;

import dev.armadeus.armalib.ui.surface.Synced;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

// Every plain setting the receiver page shows, declared once: its words, who it is changed for, where it sits, and how
// it is read and changed. The topics draw these through setting-row.html.
public final class SettingRows {
    public static final String RECEIVER = "receiver";
    public static final String LOOK = "look";
    public static final String NOTICES = "notices";
    public static final String DECODERS = "decoders";
    public static final String SPEAKERS = "speakers";
    public static final String DISPLAYS = "displays";

    private static final BooleanSupplier ALWAYS = () -> true;

    public enum Scope { SHARED, PERSONAL }

    // A custom entry is hand-laid in its topic: search shows its words and takes the player there.
    public enum Kind { SWITCH, RANGE, CUSTOM }

    // What the rows read and change: the receiver page's own part, or a stand-in for it.
    public interface Target {
        boolean isEditable();

        boolean isLevelling();

        void levelling(boolean on);

        boolean isLocked();

        boolean isCanLock();

        void lock(boolean on);

        String getLockHint();

        boolean isSmoothMotion();

        void smoothMotion(boolean on);

        Synced<Integer> getExcursion();

        boolean isPartyBox();

        boolean isStationPage();

        void stationPage(boolean on);

        boolean isStationMatchArtwork();

        void stationMatchArtwork(boolean on);

        boolean isTrackChangeToast();

        void trackChangeToast(boolean on);

        boolean isTrackChangeToastArtwork();

        void trackChangeToastArtwork(boolean on);

        boolean isLevelMeter();

        void levelMeter(boolean on);

        Synced<Integer> getMeterAcross();

        Synced<Integer> getMeterDown();
    }

    public record Range(int min, int max, int step, boolean centred, String unit) {}

    // liveHint, where set, is read each time in place of hintKey's words; a tight row sits under the one before it.
    // anchor is the element id search scrolls to, empty where the whole topic is the place.
    public record Entry(String id, String titleKey, String hintKey, String icon, Scope scope, String topic,
                        String group, Kind kind, BooleanSupplier on, Consumer<Boolean> set,
                        Supplier<Synced<Integer>> cell, Range range, BooleanSupplier editable, BooleanSupplier shown,
                        Supplier<String> liveHint, boolean tight, String anchor, String alsoKey) {
        Entry editableWhen(BooleanSupplier when) {
            return new Entry(id, titleKey, hintKey, icon, scope, topic, group, kind, on, set, cell, range, when, shown,
                    liveHint, tight, anchor, alsoKey);
        }

        Entry shownWhen(BooleanSupplier when) {
            return new Entry(id, titleKey, hintKey, icon, scope, topic, group, kind, on, set, cell, range, editable,
                    when, liveHint, tight, anchor, alsoKey);
        }

        Entry hintFrom(Supplier<String> hint) {
            return new Entry(id, titleKey, hintKey, icon, scope, topic, group, kind, on, set, cell, range, editable,
                    shown, hint, tight, anchor, alsoKey);
        }

        Entry withIcon(String name) {
            return new Entry(id, titleKey, hintKey, name, scope, topic, group, kind, on, set, cell, range, editable,
                    shown, liveHint, tight, anchor, alsoKey);
        }

        Entry tightened() {
            return new Entry(id, titleKey, hintKey, icon, scope, topic, group, kind, on, set, cell, range, editable,
                    shown, liveHint, true, anchor, alsoKey);
        }

        // Search words never shown: a name players know the row by that its label doesn't use.
        Entry alsoFoundBy(String key) {
            return new Entry(id, titleKey, hintKey, icon, scope, topic, group, kind, on, set, cell, range, editable,
                    shown, liveHint, tight, anchor, key);
        }
    }

    private SettingRows() {
    }

    private static Entry toggle(String id, String title, String hint, Scope scope, String topic, String group,
                                BooleanSupplier on, Consumer<Boolean> set) {
        return new Entry(id, title, hint, "", scope, topic, group, Kind.SWITCH, on, set, null, null, ALWAYS, ALWAYS,
                null, false, "", "");
    }

    private static Entry range(String id, String title, String hint, Scope scope, String topic, String group,
                               Supplier<Synced<Integer>> cell, Range range) {
        return new Entry(id, title, hint, "", scope, topic, group, Kind.RANGE, null, null, cell, range, ALWAYS,
                ALWAYS, null, false, "", "");
    }

    private static Entry custom(String id, String title, String hint, Scope scope, String topic, String anchor) {
        return new Entry(id, title, hint, "", scope, topic, "custom", Kind.CUSTOM, null, null, null, null, ALWAYS,
                ALWAYS, null, false, anchor, "");
    }

    public static List<Entry> of(Target t) {
        return List.of(
                toggle("levelling", "gui.soundstage.receiver.levelling",
                        "gui.soundstage.page.settings.levelling_hint", Scope.SHARED, RECEIVER,
                        "receiver", t::isLevelling, t::levelling).editableWhen(t::isEditable),
                toggle("lock", "gui.soundstage.receiver.lock", "", Scope.SHARED, RECEIVER, "receiver", t::isLocked,
                        t::lock).editableWhen(t::isCanLock).hintFrom(t::getLockHint).withIcon("icon:lock"),
                toggle("smooth_motion", "gui.soundstage.page.settings.smooth_motion",
                        "gui.soundstage.page.settings.smooth_motion_hint", Scope.PERSONAL, LOOK, "motion",
                        t::isSmoothMotion, t::smoothMotion),
                range("driver_movement", "gui.soundstage.page.settings.driver_movement",
                        "gui.soundstage.page.settings.driver_movement_hint", Scope.PERSONAL, LOOK, "motion",
                        t::getExcursion, new Range(25, 400, 25, false, "%")),
                toggle("station_page", "gui.soundstage.page.settings.station_page",
                        "gui.soundstage.page.settings.station_page_hint", Scope.PERSONAL, LOOK, "station",
                        t::isStationPage, t::stationPage),
                toggle("station_match", "gui.soundstage.page.settings.station_match",
                        "gui.soundstage.page.settings.station_match_hint", Scope.PERSONAL, LOOK, "station",
                        t::isStationMatchArtwork, t::stationMatchArtwork),
                toggle("track_toast", "gui.soundstage.page.settings.track_toast",
                        "gui.soundstage.page.settings.track_toast_hint", Scope.PERSONAL, NOTICES, "notice",
                        t::isTrackChangeToast, t::trackChangeToast),
                toggle("track_art", "gui.soundstage.page.settings.track_art",
                        "gui.soundstage.page.settings.track_art_hint", Scope.PERSONAL, NOTICES, "notice",
                        t::isTrackChangeToastArtwork, t::trackChangeToastArtwork),
                toggle("meter_show", "gui.soundstage.page.settings.meter_show",
                        "gui.soundstage.page.settings.meter_show_hint", Scope.PERSONAL, NOTICES, "meter",
                        t::isLevelMeter, t::levelMeter),
                range("meter_across", "gui.soundstage.page.settings.meter_across", "", Scope.PERSONAL, NOTICES,
                        "meter_offset", t::getMeterAcross, new Range(-200, 200, 2, true, ""))
                        .shownWhen(t::isLevelMeter).tightened(),
                range("meter_down", "gui.soundstage.page.settings.meter_down", "", Scope.PERSONAL, NOTICES,
                        "meter_offset", t::getMeterDown, new Range(-200, 200, 2, true, ""))
                        .shownWhen(t::isLevelMeter).tightened(),
                custom("visualizer", "gui.soundstage.display.visualizer", "gui.soundstage.page.display.visualizer_hint",
                        Scope.PERSONAL, LOOK, "setting-visualizer").shownWhen(() -> !t.isPartyBox()),
                custom("subtitles", "gui.soundstage.receiver.subtitles", "", Scope.PERSONAL, LOOK,
                        "setting-subtitles").shownWhen(() -> !t.isPartyBox()),
                custom("vote_name", "gui.soundstage.page.station_settings.name",
                        "gui.soundstage.page.settings.vote_name_hint", Scope.PERSONAL, NOTICES, "setting-vote-name"),
                custom("meter_place", "gui.soundstage.page.settings.meter_place",
                        "gui.soundstage.page.settings.meter_place_hint", Scope.PERSONAL, NOTICES,
                        "setting-meter-place").shownWhen(t::isLevelMeter),
                custom("decoders", "gui.soundstage.page.decoders.title", "", Scope.PERSONAL, DECODERS, "")
                        .shownWhen(() -> !t.isPartyBox()),
                custom("crossover", "gui.soundstage.receiver.crossover",
                        "gui.soundstage.page.speakers.crossover_hint", Scope.SHARED,
                        SPEAKERS, "").alsoFoundBy("gui.soundstage.tuning.m.crossover")
                        .shownWhen(() -> !t.isPartyBox()),
                custom("video", "gui.soundstage.receiver.video", "gui.soundstage.receiver.video_hint", Scope.SHARED,
                        DISPLAYS, "").shownWhen(() -> !t.isPartyBox()),
                custom("picture_fit", "gui.soundstage.display.picture.fit",
                        "gui.soundstage.page.displays.show_the_whole_picture", Scope.SHARED, DISPLAYS, "")
                        .shownWhen(() -> !t.isPartyBox()),
                custom("picture_fill", "gui.soundstage.display.picture.fill",
                        "gui.soundstage.page.displays.fill_the_wall_cropping_the_edges", Scope.SHARED, DISPLAYS, "")
                        .shownWhen(() -> !t.isPartyBox()));
    }
}
