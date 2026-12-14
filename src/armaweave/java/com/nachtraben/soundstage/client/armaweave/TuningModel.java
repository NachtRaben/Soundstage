package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.client.armaweave.TuningCharts.Bars;
import com.nachtraben.soundstage.client.armaweave.TuningCharts.Chart;
import com.nachtraben.soundstage.client.armaweave.TuningCharts.Curves;
import com.nachtraben.soundstage.client.armaweave.TuningRows.Option;
import com.nachtraben.soundstage.client.armaweave.TuningRows.Row;
import com.nachtraben.soundstage.client.armaweave.TuningRows.Section;
import com.nachtraben.soundstage.client.audio.AudioDecoder;
import com.nachtraben.soundstage.client.audio.ClientTuning;
import com.nachtraben.soundstage.client.audio.LevelsHere;
import com.nachtraben.soundstage.core.acoustics.MeterScale;
import com.nachtraben.soundstage.core.acoustics.SetupWalk;
import com.nachtraben.soundstage.core.acoustics.SetupWalk.Series;
import com.nachtraben.soundstage.core.acoustics.SetupWalk.Walk;
import com.nachtraben.soundstage.core.acoustics.Setups;
import com.nachtraben.soundstage.core.acoustics.Setups.Setup;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.data.Presets;
import com.nachtraben.soundstage.core.acoustics.data.Tuning;
import com.nachtraben.soundstage.core.acoustics.data.TuningState;
import com.nachtraben.soundstage.core.acoustics.data.TuningState.Op;
import com.nachtraben.soundstage.core.acoustics.model.Ambient;
import com.nachtraben.soundstage.core.acoustics.model.Bands;
import com.nachtraben.soundstage.core.acoustics.model.ForcedSky;
import com.nachtraben.soundstage.network.TuningC2SPacket;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armaweave.bind.UiAction;
import lombok.Getter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

// The operators' sound model page: values edited by their shape, a graph of their effect on one setup, every setup's
// reach worked out off the page's thread, and the levels where the player stands.
public final class TuningModel {
    private static final String KEY = "gui.soundstage.tuning.";
    private static final String[] REGION = {"gui.soundstage.meter.deep", "gui.soundstage.meter.bass",
            "gui.soundstage.meter.mids", "gui.soundstage.meter.treble"};
    private static final int CURVE_STEPS = 90;
    private static final String FIRST_SETUP = "party-box";
    private static final ExecutorService WALKER =
            Executors.newSingleThreadExecutor(DaemonThreads.named("Soundstage-Tuning-Walk"));
    private static final ExecutorService CURVER =
            Executors.newSingleThreadExecutor(DaemonThreads.named("Soundstage-Tuning-Curves"));
    private static TuningModel shown;

    public record Choice(String value, String label, boolean active) {}

    public record Distance(String name, String about, String deep, String bass, String upper, String treble,
            String reach,
                           String sent, boolean reference) {}

    // A region at the player's ears: its level against its floor as shares of the meter's scale.
    public record Region(String cls, String name, String level, String steady, String floor, String margin, double fill,
                         double floorPos, double peakPos, boolean heard) {}

    // A finished job and what it was asked for, so a newer ask is not answered with an older job's numbers.
    private record Done<T>(Object key, T value) {}

    private final PageWorld game;
    private final TuningText words;
    private final TuningRows lists;
    private final Supplier<LevelsHere> levels;
    private final Presets presets = Presets.bundled();
    @Getter
    private String tab = "values";
    @Getter
    private String section = "hearing";
    @Getter
    private String find = "";
    @Getter
    private String kind = "mini";
    @Getter
    private int volume = 100;
    @Getter
    private String weather = "AUTO";
    @Getter
    private String chartSetup = FIRST_SETUP;
    @Getter
    private boolean table;
    private final StableList<Row> rows = new StableList<>();
    private final PerChange<List<Choice>> volumes = new PerChange<>(this::volumes);
    private final StableList<Section> sections = new StableList<>();
    private final StableList<Option> kinds = new StableList<>();
    private final StableList<Distance> distances = new StableList<>();
    private final StableList<Region> regions = new StableList<>();
    private final StableList<Chart> charts = new StableList<>();
    private final StableList<Bars> barLists = new StableList<>();
    private final Map<String, String[]> pending = new HashMap<>();
    private Object pendingFor;
    private Object pendingNotice = "";
    private int pendingVersion;
    private Object rowsSeen;
    private List<Row> rowsMade = List.of();
    private Object distancesSeen;
    private Object curvesSeen;
    private AtomicBoolean walking = new AtomicBoolean(true);
    private AtomicBoolean curving = new AtomicBoolean(true);
    private volatile Done<List<Walk>> walked;
    private volatile Done<List<Walk>> walkedCompare;
    private volatile Done<Curves> curved;
    private Chart chartMade;
    private Curves chartFor;
    private Bars barsMade;
    private Object barsFor;
    private boolean pasteRefused;

    public TuningModel(PageWorld game) {
        this(game, AudioDecoder::levelsHere);
    }

    public TuningModel(PageWorld game, Supplier<LevelsHere> levels) {
        this.game = game;
        this.words = new TuningText(game);
        this.lists = new TuningRows(words);
        this.levels = levels;
    }

    // From the server's answer to `/soundstage tuning`; every other change only refreshes an open page, which polls.
    public static void changed(boolean open) {
        if (!open || shown != null) return;
        TuningModel model = new TuningModel(PageGame.GAME);
        if (ArmaWeaveScreens.show(PageGame.GAME.text(KEY + "title"), "tuning.html", model, model::closed)) {
            shown = model;
            AudioDecoder.watchLevels(true);
        }
    }

    private void closed() {
        walking.set(false);
        curving.set(false);
        AudioDecoder.watchLevels(false);
        if (shown == this) shown = null;
    }

    // Header

    public List<Choice> getPresets() {
        List<Choice> out = new ArrayList<>();
        String playing = getPlaying();
        for (Tuning t : presets.all()) out.add(new Choice(t.name(), presetLabel(t.name()), t.name().equals(playing)));
        return out;
    }

    // The preset the playing slot was set from, by id.
    public String getPlaying() {
        return ClientTuning.slot(ClientTuning.active()).name();
    }

    public String getSlotA() {
        return slotLabel(0);
    }

    public String getSlotB() {
        return slotLabel(1);
    }

    public int getActive() {
        return ClientTuning.active();
    }

    // The server's refusal of this operator's last change, or the clipboard refused before sending.
    public String getNotice() {
        return pasteRefused ? game.text(KEY + "paste_refused") : ClientTuning.notice();
    }

    public String getModel() {
        return slotLabel(ClientTuning.active()) + " · " + AcousticsData.current().hash().substring(0, 8);
    }

    public boolean isSaved() {
        return ClientTuning.saved();
    }

    public List<Choice> getSkies() {
        List<Choice> out = new ArrayList<>();
        for (ForcedSky s : ForcedSky.values()) {
            out.add(new Choice(s.name(), game.text(KEY + "sky." + s.name().toLowerCase(Locale.ROOT)),
                    s == ClientTuning.sky()));
        }
        return out;
    }

    public String getSky() {
        return ClientTuning.sky().name();
    }

    public List<Choice> getVolumes() {
        return volumes.get(null, game.language(), volume);
    }

    private List<Choice> volumes() {
        return List.of(volume(50), volume(100), volume(200));
    }

    private Choice volume(int percent) {
        return new Choice(Integer.toString(percent), game.text("gui.soundstage.page.common.percent", percent),
                volume == percent);
    }

    // Values

    public List<Section> getSections() {
        return sections.of(lists.sections(AcousticsData.defaults(), AcousticsData.current(), section));
    }

    public List<Option> getKinds() {
        return kinds.of(lists.kinds(AcousticsData.current(), kind));
    }

    public boolean isKindSection() {
        return find.isEmpty() && section.equals(TuningRows.KIND);
    }

    public String getSectionId() {
        return section;
    }

    public String getMechanic() {
        return words.mechanic(section);
    }

    public String getAbout() {
        return words.about(section);
    }

    public List<Row> getRows() {
        AcousticsData model = AcousticsData.current();
        String notice = ClientTuning.notice();
        if (!pending.isEmpty() && (pendingFor != model || !notice.equals(pendingNotice))) forgetPending();
        Object seen = List.of(model, section, kind, find, pendingVersion);
        if (!seen.equals(rowsSeen)) {
            rowsMade = rows.of(lists.rows(AcousticsData.defaults(), model, section, kind, find, pending));
            rowsSeen = seen;
        }
        return rowsMade;
    }

    // Numbers sent and not yet seen back are shown as sent until the model changes or the server refuses.
    private void forgetPending() {
        pending.clear();
        pendingVersion++;
    }

    @UiAction
    public void tab(String name) {
        tab = name;
    }

    @UiAction
    public void section(String name) {
        section = name;
        find = "";
    }

    @UiAction
    public void find(String text) {
        find = text == null ? "" : text.strip();
    }

    @UiAction
    public void kind(String id) {
        kind = id;
    }

    @UiAction
    public void commit(String key, String value) {
        if (pending.remove(key) != null) pendingVersion++;
        send(Op.SET, key, value);
    }

    // One of a region list's four numbers; the list goes as one value, with the numbers sent a moment ago kept.
    @UiAction
    public void commitField(String key, int index, String value) {
        AcousticsData model = AcousticsData.current();
        String[] parts = pending.containsKey(key) ? pending.get(key).clone() : model.text(key).split(";", -1);
        if (index < 0 || index >= parts.length) return;
        parts[index] = value == null ? "" : value.strip();
        pending.put(key, parts);
        pendingVersion++;
        pendingFor = model;
        pendingNotice = ClientTuning.notice();
        send(Op.SET, key, String.join(";", parts));
    }

    @UiAction
    public void clear(String key) {
        if (pending.remove(key) != null) pendingVersion++;
        send(Op.CLEAR, key, "");
    }

    @UiAction
    public void preset(String id) {
        send(Op.PRESET, id, "");
    }

    @UiAction
    public void toggle() {
        send(Op.TOGGLE, "", "");
    }

    @UiAction
    public void copyToOther() {
        send(Op.COPY_TO_OTHER, "", "");
    }

    @UiAction
    public void sky(String value) {
        send(Op.FORCE, value, "");
    }

    @UiAction
    public void reset() {
        send(Op.RESET, "", "");
    }

    @UiAction
    public void resetAll() {
        send(Op.RESET_ALL, "", "");
    }

    @UiAction
    public void save() {
        send(Op.SAVE, "", "");
    }

    @UiAction
    public void revert() {
        send(Op.REVERT, "", "");
    }

    @UiAction
    public void copy() {
        game.copy(ClientTuning.slot(ClientTuning.active()).text());
    }

    // The clipboard as an operator pasted it; text past the request's limit or outside plain ASCII is refused here.
    @UiAction
    public void paste() {
        String text = game.clipboard();
        if (text == null || text.isBlank() || !ascii(text) || text.length() > TuningState.MAX_REQUEST) {
            pasteRefused = true;
            return;
        }
        pasteRefused = false;
        send(Op.PASTE, "", text);
    }

    // The chart

    public List<Choice> getChartSetups() {
        List<Choice> out = new ArrayList<>();
        out.add(setupChoice(FIRST_SETUP));
        for (Setup s : Setups.standard()) {
            if (!s.name().equals(FIRST_SETUP)) out.add(setupChoice(s.name()));
        }
        return out;
    }

    private Choice setupChoice(String id) {
        return new Choice(id, words.setup(id), id.equals(chartSetup));
    }

    @UiAction
    public void chooseSetup(String id) {
        chartSetup = id;
    }

    // The chart for the picked setup under the playing values, null until the first one is worked out.
    private Chart chart() {
        Object key = List.of(AcousticsData.current(), ClientTuning.slot(1 - ClientTuning.active()).valuesText(),
                chartSetup,
                volume, sky());
        if (!key.equals(curvesSeen)) {
            curvesSeen = key;
            startCurves(key);
        }
        Done<Curves> done = curved;
        if (done == null) return null;
        if (done.value() != chartFor) {
            chartMade = TuningCharts.chart(done.value(), words);
            chartFor = done.value();
        }
        return chartMade;
    }

    // The chart as a list of at most one, so the page reads it once for all it draws.
    public List<Chart> getChartList() {
        Chart chart = chart();
        return chart == null ? List.of() : charts.of(List.of(chart));
    }

    public boolean isChartWorking() {
        Done<Curves> done = curved;
        return done == null || !done.key().equals(curvesSeen);
    }

    private void startCurves(Object key) {
        curving.set(false);
        AtomicBoolean run = new AtomicBoolean(true);
        curving = run;
        AcousticsData model = AcousticsData.current();
        Tuning other = ClientTuning.slot(1 - ClientTuning.active());
        String name = comparisonName(other);
        Setup setup = Setups.named(chartSetup);
        int percent = volume;
        Ambient ambient = sky().apply(Ambient.CLEAR_DAY);
        CURVER.execute(() -> {
            Walk walk = SetupWalk.walk(model, setup, percent, ambient, () -> !run.get());
            if (walk == null) return;
            double extent = SetupWalk.extent(walk.silentAt());
            Series main = SetupWalk.of(model, setup, percent, ambient).series(extent, CURVE_STEPS);
            AcousticsData compared = comparison(model, other);
            Series faint = compared == null ? null
                    : SetupWalk.of(compared, setup, percent, ambient).series(extent, CURVE_STEPS);
            Walk compareWalk = compared == null ? null : SetupWalk.walk(compared, setup, percent, ambient,
                    () -> !run.get());
            if (run.get()) curved = new Done<>(key, new Curves(setup.name(), main, faint, walk, compareWalk, name));
        });
    }

    // The other slot's model, else the built-in one; null when it would be the playing one again.
    static AcousticsData comparison(AcousticsData playing, Tuning other) {
        AcousticsData data;
        try {
            data = AcousticsData.build(other);
        } catch (RuntimeException e) {
            return null;
        }
        if (data.hash().equals(playing.hash())) data = AcousticsData.defaults();
        return data.hash().equals(playing.hash()) ? null : data;
    }

    private String comparisonName(Tuning other) {
        boolean same = other.valuesText().equals(ClientTuning.slot(ClientTuning.active()).valuesText());
        return other.isEmpty() || same ? game.text(KEY + "preset.built_in") : slotLabel(1 - ClientTuning.active());
    }

    // Distances

    public boolean isWorking() {
        Done<List<Walk>> done = walked;
        return done == null || !done.key().equals(walkKey());
    }

    @UiAction
    public void volume(String percent) {
        volume = Integer.parseInt(percent);
    }

    @UiAction
    public void weather(String sky) {
        weather = sky;
    }

    @UiAction
    public void table(boolean on) {
        table = on;
    }

    private Bars bars() {
        Object key = startWalks();
        Done<List<Walk>> done = walked;
        if (done == null || !done.key().equals(key)) return barsMade;
        Done<List<Walk>> other = walkedCompare;
        List<Walk> compare = other != null && other.key().equals(key) ? other.value() : null;
        Object made = List.of(done, compare == null ? "" : compare);
        if (!made.equals(barsFor)) {
            barsMade = TuningCharts.bars(done.value(), compare, words);
            barsFor = made;
        }
        return barsMade;
    }

    public List<Bars> getBarList() {
        Bars bars = bars();
        return bars == null ? List.of() : barLists.of(List.of(bars));
    }

    public List<Distance> getDistances() {
        Object key = startWalks();
        Done<List<Walk>> done = walked;
        List<Distance> out = new ArrayList<>();
        out.add(reference("jukebox", 64));
        out.add(reference("note_block", 48));
        out.add(reference("ordinary", 16));
        if (done != null) {
            for (Walk w : done.value()) {
                double[] s = w.silentAt();
                out.add(new Distance(words.setup(w.setup()), Setups.named(w.setup()).about(), blocks(s[0]),
                        blocks(s[1]),
                        blocks(s[2]), blocks(s[3]), blocks(w.reach()), blocks(w.sent()), false));
            }
        }
        return distances.of(out);
    }

    private Object startWalks() {
        Object key = walkKey();
        if (!key.equals(distancesSeen)) {
            distancesSeen = key;
            startWalk(key);
        }
        return key;
    }

    private Object walkKey() {
        return List.of(AcousticsData.current(), ClientTuning.slot(1 - ClientTuning.active()).valuesText(), volume,
                sky());
    }

    private ForcedSky sky() {
        ForcedSky chosen = ForcedSky.valueOf(weather);
        return chosen == ForcedSky.AUTO ? ClientTuning.sky() : chosen;
    }

    private void startWalk(Object key) {
        walking.set(false);
        AtomicBoolean run = new AtomicBoolean(true);
        walking = run;
        AcousticsData model = AcousticsData.current();
        Tuning other = ClientTuning.slot(1 - ClientTuning.active());
        int percent = volume;
        Ambient ambient = sky().apply(Ambient.CLEAR_DAY);
        WALKER.execute(() -> {
            List<Walk> out = walkAll(model, percent, ambient, run);
            if (out == null) return;
            walked = new Done<>(key, out);
            AcousticsData compared = comparison(model, other);
            List<Walk> faint = compared == null ? null : walkAll(compared, percent, ambient, run);
            if (run.get() && faint != null) walkedCompare = new Done<>(key, faint);
        });
    }

    private static List<Walk> walkAll(AcousticsData model, int percent, Ambient ambient, AtomicBoolean run) {
        List<Walk> out = new ArrayList<>();
        for (Setup setup : Setups.standard()) {
            Walk w = SetupWalk.walk(model, setup, percent, ambient, () -> !run.get());
            if (w == null) return null;
            out.add(w);
        }
        return out;
    }

    private Distance reference(String what, int range) {
        String dash = "–";
        return new Distance(game.text(KEY + "vanilla." + what), "", dash, dash, dash, dash, String.valueOf(range), dash,
                true);
    }

    private String blocks(double v) {
        return TuningCharts.blocks(words, v);
    }

    // Here

    public boolean isKnown() {
        return levels.get() != null;
    }

    public boolean isHeard() {
        LevelsHere here = levels.get();
        return here != null && here.heard();
    }

    public List<Region> getRegions() {
        LevelsHere here = levels.get();
        List<Region> out = new ArrayList<>();
        if (here == null) return out;
        for (int b = 0; b < Bands.COUNT; b++) {
            double live = here.liveDb()[b];
            double margin = live - here.floorDb()[b];
            out.add(new Region("r" + b, game.text(REGION[b]), db(live), db(here.levelDb()[b]), db(here.floorDb()[b]),
                    Double.isFinite(margin) ? String.format(Locale.ROOT, "%+.1f dB", margin) : "–",
                    MeterScale.percent(live),
                    MeterScale.percent(here.floorDb()[b]), MeterScale.percent(here.peakDb()[b]),
                    live > here.floorDb()[b]));
        }
        return regions.of(out);
    }

    public String getTotal() {
        LevelsHere here = levels.get();
        return here == null ? "–" : db(here.liveTotalDb());
    }

    // The loudest receiver and how many are added together, or that none is heard.
    public String getHereNote() {
        LevelsHere here = levels.get();
        if (here == null) return "";
        if (!here.heard()) return game.text(KEY + "here.none");
        String loudest = game.text(KEY + "here.loudest", String.format(Locale.ROOT, "%.0f", here.distance()));
        return here.receivers() == 1 ? loudest : loudest + " · " + game.text(KEY + "here.count", here.receivers());
    }

    public String getHereSky() {
        LevelsHere here = levels.get();
        if (here == null) return "";
        Ambient a = here.ambient();
        return String.format(Locale.ROOT, "%s %.0f%% · %s %.0f%% · %s %.0f%%", game.text(KEY + "night"),
                100 * a.night(), game.text(KEY + "rain"), 100 * a.rain(), game.text(KEY + "open_sky"),
                100 * a.exposure());
    }

    @UiAction
    public void close() {
        game.closeScreen();
    }

    private void send(Op op, String key, String value) {
        pasteRefused = false;
        game.send(new TuningC2SPacket(op, key, value));
    }

    private String slotLabel(int slot) {
        Tuning t = ClientTuning.slot(slot);
        String name = presets.named(t.name()) != null ? presetLabel(t.name()) : t.name();
        return t.isEmpty() || presets.named(t.name()) != null ? name : name + " (" + t.size() + ")";
    }

    private String presetLabel(String id) {
        String key = KEY + "preset." + id.replace('-', '_');
        return game.hasText(key) ? game.text(key) : id;
    }

    private static String db(double v) {
        return Double.isFinite(v) ? String.format(Locale.ROOT, "%.1f dB", v) : "–";
    }

    private static boolean ascii(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c > 126 || c < 32 && c != '\n' && c != '\r' && c != '\t') return false;
        }
        return true;
    }
}
