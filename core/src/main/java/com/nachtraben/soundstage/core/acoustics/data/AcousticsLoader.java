package com.nachtraben.soundstage.core.acoustics.data;

import com.nachtraben.soundstage.core.acoustics.AirAbsorption;
import com.nachtraben.soundstage.core.acoustics.AirFilter;
import com.nachtraben.soundstage.core.acoustics.EqShape;
import com.nachtraben.soundstage.core.acoustics.VoiceRules;
import com.nachtraben.soundstage.core.acoustics.model.Bands;
import com.nachtraben.soundstage.core.acoustics.model.ConeLaw;
import com.nachtraben.soundstage.core.acoustics.model.Driver;
import com.nachtraben.soundstage.core.acoustics.model.Fades;
import com.nachtraben.soundstage.core.acoustics.model.Ground;
import com.nachtraben.soundstage.core.acoustics.model.Hearing;
import com.nachtraben.soundstage.core.acoustics.model.KindOutlets;
import com.nachtraben.soundstage.core.acoustics.model.KindSpec;
import com.nachtraben.soundstage.core.acoustics.model.PanTable;
import com.nachtraben.soundstage.core.acoustics.model.Kinds;
import com.nachtraben.soundstage.core.acoustics.model.Placement;
import com.nachtraben.soundstage.core.acoustics.model.PlacementLevels;
import com.nachtraben.soundstage.core.acoustics.model.Programme;
import com.nachtraben.soundstage.core.acoustics.model.Playback;
import com.nachtraben.soundstage.core.acoustics.model.Propagation;
import com.nachtraben.soundstage.core.acoustics.model.ReachRules;
import com.nachtraben.soundstage.core.acoustics.model.Regions;
import com.nachtraben.soundstage.core.acoustics.model.RenderingMap;
import com.nachtraben.soundstage.core.acoustics.model.SoundEngine;
import com.nachtraben.soundstage.core.acoustics.model.Volume;
import com.nachtraben.soundstage.core.acoustics.model.WorldLoss;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Reads the three files, checks every value against its range, and builds the model's objects from them.
final class AcousticsLoader {
    static final String KINDS = "kinds.tsv";
    static final String CONSTANTS = "constants.tsv";
    static final String ENGINE = "engine.tsv";
    private static final String BUNDLED = "/soundstage/acoustics/";
    static final String KIND_PREFIX = "kind.";
    // A tuning is typed by an operator: every list it can lengthen is held to what a voice can afford.
    private static final int MAX_LIST = 64;
    private static final int MAX_PEAKS = 8;

    private AcousticsLoader() {
    }

    static AcousticsData load(Path overrideDir) {
        return load(overrideDir, Tuning.NONE);
    }

    static AcousticsData load(Path overrideDir, Tuning tuning) {
        Parts p = new Parts();
        byte[] kinds = read(overrideDir, KINDS, p);
        byte[] constants = read(overrideDir, CONSTANTS, p);
        byte[] engine = read(overrideDir, ENGINE, p);
        p.hash = hash(tuning, kinds, constants, engine);
        p.tuning = tuning;
        Set<String> used = new HashSet<>();
        Tsv constantRows = Tsv.parse(CONSTANTS, constants, "key", "value", "unit");
        Tsv engineRows = Tsv.parse(ENGINE, engine, "key", "value", "unit");
        Tsv kindRows = Tsv.parse(KINDS, kinds, "id", "name", "usual", "rating_db_spl", "rating_condition",
                "half_size_m", "centre_m", "element_m", "splay_deg", "beam_deg", "rear_db", "played", "hp_hz", "hp_q",
                "peaks_hz_q_db", "lp_hz", "crossover_max_hz", "peaks_when_linked", "audience", "cones", "cone_cm2",
                "xmax_mm", "box", "loading", "frame_mm");
        tuneKeyed(constantRows, tuning, used);
        tuneKeyed(engineRows, tuning, used);
        tuneKinds(kindRows, tuning, used);
        for (String key : tuning.map().keySet()) {
            if (!used.contains(key)) throw new DataException("tuning", 0, "unknown key " + key);
        }
        texts(constantRows, CONSTANTS, p);
        texts(engineRows, ENGINE, p);
        kindTexts(kindRows, p);
        Values c = new Values(constantRows);
        constants(c, p);
        c.finish();
        Values e = new Values(engineRows);
        p.engine = engine(e, p.regions, p.makeupDb);
        e.finish();
        p.kinds = kinds(kindRows, p.regions, p.cones);
        return new AcousticsData(p);
    }

    // Every key's value as the model reads it, tuned or bundled, with its unit and file.
    private static void texts(Tsv table, String file, Parts p) {
        for (Tsv.Row row : table.rows) p.keys.put(row.text("key"), new Key(row.text("value"), row.text("unit"), file));
    }

    private static void kindTexts(Tsv table, Parts p) {
        for (Tsv.Row row : table.rows) {
            String prefix = KIND_PREFIX + row.text("id") + ".";
            for (String column : table.columnNames()) {
                if (column.equals("id") || column.equals("name")) continue;
                p.keys.put(prefix + column, new Key(row.text(column), "", KINDS));
            }
        }
    }

    private static void tuneKeyed(Tsv table, Tuning tuning, Set<String> used) {
        if (tuning.isEmpty()) return;
        for (Tsv.Row row : table.rows) {
            String key = row.text("key");
            String value = tuning.get(key);
            if (value == null) continue;
            row.tune("value", value);
            used.add(key);
        }
    }

    // kind.<id>.<column>, every column but the id and the name.
    private static void tuneKinds(Tsv table, Tuning tuning, Set<String> used) {
        if (tuning.isEmpty()) return;
        for (Tsv.Row row : table.rows) {
            String prefix = KIND_PREFIX + row.text("id") + ".";
            for (String column : table.columnNames()) {
                if (column.equals("id") || column.equals("name")) continue;
                String value = tuning.get(prefix + column);
                if (value == null) continue;
                row.tune(column, value);
                used.add(prefix + column);
            }
        }
    }

    // What the files hold, in the order the objects need each other.
    static final class Parts {
        Kinds kinds;
        ConeLaw cones;
        Regions regions;
        Programme programme;
        Volume volume;
        Playback playback;
        Fades fades;
        AirAbsorption air;
        Propagation propagation;
        Hearing hearing;
        PlacementLevels placement;
        ReachRules reach;
        SoundEngine engine;
        EqShape eq;
        VoiceRules voices;
        double deliveryMarginBlocks;
        double fullRangeCrossoverMaxHz;
        double anchorDb;
        double truePeakDbfs;
        double subLevelDb;
        double[] makeupDb;
        double[] correlation;
        double[] filmChannelDb;
        double coherenceMaxLiftDb;
        double soundSpeed;
        double hangBlocks;
        double inStepWavelengths;
        RenderingMap map;
        String hash;
        boolean overridden;
        Tuning tuning;
        final Map<String, Key> keys = new LinkedHashMap<>();
    }

    // One tunable key's value as text, its unit and the file it belongs to.
    record Key(String text, String unit, String file) {
    }

    private static void constants(Values c, Parts p) {
        double[] centres = c.ascending("bands.centre_hz", Bands.COUNT, 10.0, 24000.0);
        double[] edges = c.ascending("bands.edge_hz", Bands.COUNT + 1, 10.0, 24000.0);
        for (int b = 0; b < Bands.COUNT; b++) {
            if (!(edges[b] < centres[b] && centres[b] < edges[b + 1])) {
                throw c.error("bands.edge_hz", "region " + b + "'s edges do not surround its centre " + centres[b]);
            }
        }
        p.regions = new Regions(centres, edges);
        int weights = c.count("programme.weighting_hz");
        if (weights > MAX_LIST) throw c.error("programme.weighting_hz", "has more than " + MAX_LIST + " points");
        double[] weightHz = c.ascending("programme.weighting_hz", weights, 1, 48000);
        p.programme = new Programme(p.regions, weightHz,
                c.list("programme.weighting_db", weightHz.length, -60, 60));
        p.anchorDb = c.number("levels.anchor_db_spl", 60, 140);
        p.correlation = c.list("programme.correlation", Bands.COUNT, 0, 1);
        p.filmChannelDb = c.list("programme.film_channel_db", 5, -60, 0);
        p.truePeakDbfs = c.number("programme.true_peak_dbfs", -60, 0);
        p.volume = new Volume(c.number("volume.curve", 1e-6, Math.PI / 200.0),
                c.number("volume.max_percent", 100, 1000),
                c.number("volume.limiter_ceiling", 0.5, 1.0));
        p.playback = new Playback(c.number("playback.lfe_routing_db", 0, 20),
                c.positive("playback.effects_share_seconds", 120), c.number("playback.effects_band_hz", 20, 500),
                c.number("playback.max_excess_gain", 1, 1000));
        p.fades = new Fades(c.positive("fades.full_at_db", 60), c.number("fades.voice_hold_db", 0, 24));
        double airMax = c.number("propagation.air_max_metres", 0, AirFilter.fittedMetres());
        p.air = new AirAbsorption(c.number("air.temperature_k", 223.15, 333.15), c.number("air.humidity_pct", 0, 100),
                c.positive("air.step_metres", 100), c.number("air.hold_steps", 0, 100));
        Ground ground = new Ground(c.number("ground.factor", 0, 1), c.number("ground.ear_height_m", 0, 4),
                c.number("ground.reach_source_height_m", 0, 100), p.programme,
                c.number("scale.metres_per_block", 0.25, 8), c.choice("ground.reach_height"));
        WorldLoss world = new WorldLoss(c.list("world.foliage_db_per_m", Bands.COUNT, 0, 1),
                c.number("world.foliage_share", 0, 1), c.positive("world.foliage_max_m", 10000),
                c.list("world.hill_db", Bands.COUNT, 0, 40), c.positive("world.hill_spacing_m", 100000),
                c.number("world.hill_max_db", 0, 60), c.list("world.housing_db_per_m", Bands.COUNT, 0, 1),
                c.number("world.built_share", 0, 1), c.number("world.housing_max_db", 0, 60),
                c.list("world.shadow_day_db", Bands.COUNT, 0, 40), c.positive("world.shadow_spread_m", 100000),
                c.choice("world.model"), c.list("world.law_db_per_doubling", Bands.COUNT, 0, 30),
                c.list("world.law_knee_m", Bands.COUNT, 1, 1000));
        p.propagation = new Propagation(airMax, p.programme, p.air, ground, world,
                c.choice("scale.spreading"));
        double[] worldDay = c.list("hearing.world_day_db_spl", Bands.COUNT, -20, 140);
        double[] worldNight = c.list("hearing.world_night_db_spl", Bands.COUNT, -20, 140);
        for (int b = 0; b < Bands.COUNT; b++) {
            // The server sends by the quietest case, which is the night only while night is never the louder.
            if (worldNight[b] > worldDay[b]) {
                throw c.error("hearing.world_night_db_spl", "is louder than the day in region " + b);
            }
        }
        p.hearing = new Hearing(c.choice("hearing.floor"),
                c.list("hearing.threshold_db_spl", Bands.COUNT, -20, 100),
                c.list("hearing.room_db_spl", Bands.COUNT, 0, 140),
                worldDay, worldNight,
                c.list("hearing.rain_dbfs", Bands.COUNT, -200, 0), c.list("hearing.storm_dbfs", Bands.COUNT, -200, 0),
                p.anchorDb, c.number("hearing.playback_db_spl", 60, 140),
                c.list("programme.level_db", Bands.COUNT, -40, 20),
                c.number("programme.measured_raise_db", 0, 20));
        p.soundSpeed = c.number("air.sound_speed_m_s", 300, 400);
        p.coherenceMaxLiftDb = c.number("coherence.max_lift_db", 0, 20);
        p.hangBlocks = c.number("summing.hang_blocks", 1, 16);
        p.placement = new PlacementLevels(p.programme, p.soundSpeed, c.number("placement.hard_ground_db", 0, 12),
                c.positive("placement.wall_m", 4), c.list("placement.in_front_db", Bands.COUNT, -60, 0),
                c.list("placement.port_blocked_db", Bands.COUNT, -24, 0), c.positive("placement.gap_half_blocks", 16));
        p.reach = new ReachRules(c.number("reach.notice_db", -20, 40), c.number("reach.faint_db", -20, 40),
                c.positive("reach.bend_start_min_fraction", 0.99), c.positive("reach.bend_start_max_fraction", 0.99),
                c.positive("reach.bend_db_per_halving", 60));
        p.deliveryMarginBlocks = c.number("delivery.margin_blocks", 0, 256);
        p.voices = new VoiceRules(c.whole("voices.streaming_pool", 1, 256), c.whole("voices.reserved_for_game", 0, 64),
                c.whole("voices.steal_ticks", 1, 200),
                (float) c.number("voices.steal_margin_db", 0, 40), c.whole("voices.fade_ticks", 1, 100),
                (float) c.number("voices.guarantee_db", -20, 40));
        double eqFloor = c.number("eq.floor_db", -120, 0);
        p.eq = new EqShape(c.positive("eq.step_db", 12), eqFloor, c.number("eq.ceiling_db", 0, 60),
                c.number("eq.low_shelf_min_db", -60, 0), c.number("eq.low_shelf_max_db", 0, 36),
                c.number("eq.high_shelf_min_db", -60, 0), c.number("eq.high_shelf_max_db", 0, 36), p.regions);
        p.fullRangeCrossoverMaxHz = c.number("crossover.full_range_max_hz", 20, 500);
        p.subLevelDb = c.number("subs.level_db", -24, 24);
        p.cones = new ConeLaw(c.number("cones.air_density", 0.5, 2.0), c.positive("cones.box_loss_q", 100),
                c.positive("cones.protection_ratio", 1.0));
        p.inStepWavelengths = c.positive("summing.in_step_wavelengths", 4);
        p.makeupDb = c.list("directional.makeup_db", Bands.COUNT, 0, 10);
        double[] knees = {c.number("map.deep_knee_db", -60, 20), c.number("map.bass_knee_db", -60, 20),
                c.number("map.upper_knee_db", -60, 20), c.number("map.treble_knee_db", -60, 20)};
        double[] ratios = {c.number("map.deep_ratio", 1, 20), c.number("map.bass_ratio", 1, 20),
                c.number("map.upper_ratio", 1, 20), c.number("map.treble_ratio", 1, 20)};
        p.map = new RenderingMap(knees, ratios,
                c.positive("map.knee_width_db", 24), c.positive("map.attack_seconds", 10),
                c.positive("map.release_seconds", 10), c.positive("map.tick_seconds", 1),
                c.number("top.ceiling_dbtp", -20, 0), p.truePeakDbfs, c.number("top.filter_crest_db", 0, 20));
    }

    // The pan tables, one row per elevation, channel and region over the azimuths.
    private static SoundEngine engine(Values e, Regions regions, double[] makeupDb) {
        double[] azimuths = e.ascending("pan.azimuth_deg", e.count("pan.azimuth_deg"), 0, 180);
        if (azimuths.length < 2 || azimuths[0] != 0.0 || azimuths[azimuths.length - 1] != 180.0) {
            throw e.error("pan.azimuth_deg", "does not run from 0 to 180");
        }
        double[] elevations = e.ascending("pan.elevation_deg", e.count("pan.elevation_deg"), -90, 90);
        int tones = e.count("pan.hrtf.ahead_hz");
        if (tones < 2) throw e.error("pan.hrtf.ahead_hz", "needs at least two tones");
        SoundEngine engine = new SoundEngine(pan(e, "off", azimuths, elevations, regions),
                pan(e, "hrtf", azimuths, elevations, regions), makeupDb,
                e.ascending("pan.hrtf.ahead_hz", tones, 10, 24000), e.list("pan.hrtf.ahead_db", tones, -60, 30),
                regions);
        if (!(engine.centrePan() >= 1e-3)) throw e.error("pan.off", "puts no sound on either channel straight ahead");
        return engine;
    }

    private static PanTable pan(Values e, String mode, double[] azimuths, double[] elevations, Regions regions) {
        double[][][] near = new double[elevations.length][Bands.COUNT][];
        double[][][] far = new double[elevations.length][Bands.COUNT][];
        for (int el = 0; el < elevations.length; el++) {
            for (int b = 0; b < Bands.COUNT; b++) {
                String row = "pan." + mode + ".el" + Math.round(elevations[el]) + ".";
                String hz = "." + Math.round(regions.centreHz(b));
                near[el][b] = e.list(row + "near" + hz, azimuths.length, 0, 4);
                far[el][b] = e.list(row + "far" + hz, azimuths.length, 0, 4);
            }
        }
        return new PanTable(azimuths, elevations, near, far);
    }

    private static Kinds kinds(Tsv table, Regions regions, ConeLaw cones) {
        List<KindSpec> out = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Tsv.Row row : table.rows) {
            String id = row.text("id");
            if (id.isEmpty() || !ids.add(id)) throw row.error("kind id '" + id + "' is empty or repeated");
            out.add(kind(row, id, regions, cones));
        }
        for (String id : KindOutlets.ids()) {
            if (!ids.contains(id)) throw new DataException(table.file, 0,
                    "no row for kind " + id + ", which has outlets");
        }
        try {
            return new Kinds(out);
        } catch (IllegalArgumentException missing) {
            throw new DataException(table.file, 0, missing.getMessage());
        }
    }

    private static KindSpec kind(Tsv.Row row, String id, Regions regions, ConeLaw cones) {
        Placement.Usual usual = pick(row, id, "usual");
        double rating = cell(row, id, "rating_db_spl", row.text("rating_db_spl"), 60, 160);
        Choices.Rating condition = pick(row, id, "rating_condition");
        double halfSize = cell(row, id, "half_size_m", row.text("half_size_m"), 0, 5);
        double centre = cell(row, id, "centre_m", row.text("centre_m"), 0, 5);
        double element = cell(row, id, "element_m", row.text("element_m"), 0, 5);
        double[] splay = element > 0.0 ? cells(row, id, "splay_deg", 2, 0, 30) : new double[0];
        if (splay.length == 2 && splay[0] > splay[1]) throw row.error(id + ": splay_deg minimum above maximum");
        double[] beam = cells(row, id, "beam_deg", 4, 1, 360);
        if (beam[0] > beam[1] || beam[2] > beam[3]) throw row.error(id + ": beam_deg inner angle above outer");
        double[] rear = cells(row, id, "rear_db", Bands.COUNT, -60, 0);
        double[] playedFlags = cells(row, id, "played", Bands.COUNT, 0, 1);
        boolean[] played = new boolean[Bands.COUNT];
        boolean any = false;
        for (int b = 0; b < Bands.COUNT; b++) {
            if (playedFlags[b] != 0.0 && playedFlags[b] != 1.0) throw row.error(id + ": played takes 0 or 1");
            played[b] = playedFlags[b] == 1.0;
            any |= played[b];
        }
        if (!any) throw row.error(id + " plays no band");
        double hp = cell(row, id, "hp_hz", row.text("hp_hz"), 5, 2000);
        double hpQ = cell(row, id, "hp_q", row.text("hp_q"), 0, 10);
        double lp = cell(row, id, "lp_hz", row.text("lp_hz"), 0, 24000);
        if (lp > 0.0 && lp < 500.0) throw row.error(id + ": lp_hz is 0 for none or at least 500");
        double crossoverMax = cell(row, id, "crossover_max_hz", row.text("crossover_max_hz"), 0, 500);
        if (!played[KindSpec.refBand(crossoverMax)]) {
            throw row.error(id + " does not play its reference band: band 0 for a subwoofer, else band 2");
        }
        double linkedPeaks = cell(row, id, "peaks_when_linked", row.text("peaks_when_linked"), 0, 1);
        if (linkedPeaks != 0.0 && linkedPeaks != 1.0) throw row.error(id + ": peaks_when_linked takes 0 or 1");
        double audience = cell(row, id, "audience", row.text("audience"), 0, 1);
        if (audience != 0.0 && audience != 1.0) throw row.error(id + ": audience takes 0 or 1");
        return new KindSpec(id, row.text("name"), usual, rating, condition == Choices.Rating.HALF, halfSize, centre,
                element,
                splay, beam, rear, played,
                hp, hpQ, peaks(row, id), lp, crossoverMax, linkedPeaks == 1.0, audience == 1.0, driver(row, id),
                cones, KindOutlets.of(id), regions);
    }

    // A kind's choice column, read through the one map of choices.
    private static <E extends Enum<E>> E pick(Tsv.Row row, String id, String column) {
        Class<E> type = Choices.type(KIND_PREFIX + id + "." + column);
        for (E e : type.getEnumConstants()) {
            if (e.name().equals(row.text(column))) return e;
        }
        throw row.error(id + ": " + column + " '" + row.text(column) + "' is not one of "
                + String.join(", ", Choices.names(KIND_PREFIX + id + "." + column)));
    }

    private static Driver driver(Tsv.Row row, String id) {
        double cones = cell(row, id, "cones", row.text("cones"), 1, 64);
        if (cones != Math.rint(cones)) throw row.error(id + ": cones takes a whole number");
        Driver.Box box = pick(row, id, "box");
        return new Driver((int) cones, cell(row, id, "cone_cm2", row.text("cone_cm2"), 1, 5000),
                cell(row, id, "xmax_mm", row.text("xmax_mm"), 0.1, 50), box,
                cell(row, id, "loading", row.text("loading"), 1, 100),
                cell(row, id, "frame_mm", row.text("frame_mm"), 5, 1000));
    }

    // Peaks are `Hz/Q/dB` separated by `;`.
    private static double[][] peaks(Tsv.Row row, String id) {
        String[] items = Tsv.list(row.text("peaks_hz_q_db"));
        if (items.length > MAX_PEAKS) throw row.error(id + ": more than " + MAX_PEAKS + " peaks");
        double[][] out = new double[items.length][];
        for (int i = 0; i < items.length; i++) {
            String[] parts = items[i].split("/", -1);
            if (parts.length != 3) throw row.error(id + ": peak '" + items[i] + "' is not Hz/Q/dB");
            out[i] = new double[] {cell(row, id, "peak Hz", parts[0], 10, 24000),
                    cell(row, id, "peak Q", parts[1], 0.1, 20), cell(row, id, "peak dB", parts[2], -24, 24)};
        }
        return out;
    }

    private static double[] cells(Tsv.Row row, String id, String column, int count, double min, double max) {
        String[] items = Tsv.list(row.text(column));
        if (items.length != count) throw row.error(id + ": " + column + " has " + items.length + " values, not "
                + count);
        double[] out = new double[count];
        for (int i = 0; i < count; i++) out[i] = cell(row, id, column, items[i], min, max);
        return out;
    }

    private static double cell(Tsv.Row row, String id, String what, String text, double min, double max) {
        double v = parse(text);
        if (!(v >= min && v <= max)) {
            throw row.error(id + ": " + what + " is " + text + ", outside [" + min + ", " + max + "]");
        }
        return v;
    }

    static double parse(String text) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static byte[] read(Path overrideDir, String name, Parts p) {
        try {
            if (overrideDir != null) {
                Path file = overrideDir.resolve(name);
                if (Files.isRegularFile(file)) {
                    p.overridden = true;
                    return Files.readAllBytes(file);
                }
            }
            try (InputStream in = AcousticsLoader.class.getResourceAsStream(BUNDLED + name)) {
                if (in == null) throw new DataException(name, 0, "not bundled");
                return in.readAllBytes();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(name, e);
        }
    }

    // An empty tuning hashes as the files alone, so the bundled model keeps its hash.
    static String hash(Tuning tuning, byte[]... files) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String[] names = {KINDS, CONSTANTS, ENGINE};
            for (int i = 0; i < files.length; i++) {
                digest.update(names[i].getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                digest.update(files[i]);
                digest.update((byte) 0);
            }
            if (!tuning.isEmpty()) digest.update(tuning.valuesText().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
