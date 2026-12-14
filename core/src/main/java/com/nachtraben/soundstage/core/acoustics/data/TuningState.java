package com.nachtraben.soundstage.core.acoustics.data;

import com.nachtraben.soundstage.core.acoustics.model.ForcedSky;

import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

// The server's two tuning slots, A and B, each a named set of values with its model built, which one plays, the forced
// sky and the set the server saved. One thread owns it; each change returns a snapshot to publish, or a refusal.
public final class TuningState {
    public enum Op { SET, CLEAR, PRESET, PASTE, RESET, RESET_ALL, TOGGLE, COPY_TO_OTHER, FORCE, SAVE, REVERT }

    // Changes the active slot's set as a typed C2S request carries it: at most this many characters of text.
    public static final int MAX_REQUEST = 30000;

    public record Snapshot(int serial, Tuning[] slots, AcousticsData[] models, int active, ForcedSky force,
            Tuning saved) {
        public Tuning playing() {
            return slots[active];
        }

        public boolean playingSaved() {
            return slots[active].text().equals(saved.text());
        }

        public AcousticsData model() {
            return models[active];
        }
    }

    // A refusal's words for the operator, or null when the change was made.
    public record Result(Snapshot snapshot, String refusal) {
    }

    private final Presets presets;
    private final Tuning[] slots = new Tuning[2];
    private final AcousticsData[] models = new AcousticsData[2];
    private int active;
    private ForcedSky force = ForcedSky.AUTO;
    private Tuning saved;
    private int serial;

    public TuningState(Presets presets) {
        this(presets, presets.builtIn(), AcousticsData.defaults());
    }

    // Starts both slots on the set the server saved, whose model the caller has built.
    public TuningState(Presets presets, Tuning saved, AcousticsData model) {
        this.presets = presets;
        this.saved = saved;
        slots[0] = saved;
        slots[1] = saved;
        models[0] = model;
        models[1] = model;
    }

    public Snapshot snapshot() {
        return new Snapshot(serial, slots.clone(), models.clone(), active, force, saved);
    }

    public Result refused(String why) {
        return new Result(snapshot(), why);
    }

    public Result apply(Op op, String key, String value) {
        try {
            switch (op) {
                case SET -> replace(active, set(slots[active], key, value));
                case CLEAR -> replace(active, slots[active].without(key));
                case PRESET -> replace(active, preset(key));
                case PASTE -> replace(active, pasted(value));
                case RESET -> replace(active, presets.builtIn());
                case RESET_ALL -> {
                    replace(0, presets.builtIn());
                    replace(1, presets.builtIn());
                    active = 0;
                    force = ForcedSky.AUTO;
                }
                case TOGGLE -> active = 1 - active;
                case COPY_TO_OTHER -> {
                    slots[1 - active] = slots[active];
                    models[1 - active] = models[active];
                }
                case FORCE -> force = ForcedSky.valueOf(key);
                case SAVE -> saved = slots[active];
                case REVERT -> replace(active, saved);
            }
        } catch (DataException e) {
            return new Result(snapshot(), e.getMessage());
        } catch (IllegalArgumentException e) {
            return new Result(snapshot(), "not a choice: " + key);
        }
        serial++;
        return new Result(snapshot(), null);
    }

    private void replace(int slot, Tuning tuning) {
        refuseCrossing(tuning);
        AcousticsData model = AcousticsData.build(tuning);
        slots[slot] = tuning;
        models[slot] = model;
    }

    // A value equal to the bundled one is no override at all.
    private static Tuning set(Tuning from, String key, String value) {
        refuseFixed(key);
        Tuning next = from.with(key, value);
        String bundled = AcousticsData.defaults().text(key);
        if (bundled == null) throw new DataException("tuning", 0, "unknown key " + key);
        return bundled.equals(next.get(key)) ? next.without(key) : next;
    }

    private Tuning preset(String name) {
        Tuning t = presets.named(name);
        if (t == null) throw new DataException("tuning", 0, "no preset " + name);
        return t;
    }

    private static Tuning pasted(String text) {
        if (text.length() > MAX_REQUEST) throw new DataException("tuning", 0, "longer than " + MAX_REQUEST);
        Tuning t = Tuning.parse(text);
        for (String key : t.map().keySet()) refuseFixed(key);
        return t.name().isEmpty() ? t.named("Pasted") : t;
    }

    // A saved set as a server reads it at start: keys this version doesn't know or can't change while running are
    // dropped and named, and values equal to the jar's go; a value the model refuses throws.
    public static Tuning fromSaved(String text, Consumer<String> dropped) {
        Tuning t = Tuning.parse(text);
        Tuning kept = t.name().isEmpty() ? Tuning.NONE.named("Saved") : Tuning.NONE.named(t.name());
        for (Map.Entry<String, String> e : t.map().entrySet()) {
            String bundled = AcousticsData.defaults().text(e.getKey());
            if (bundled == null || TuningClass.of(e.getKey()) == TuningClass.FIXED) {
                dropped.accept(e.getKey());
            } else if (!bundled.equals(e.getValue())) {
                kept = kept.with(e.getKey(), e.getValue());
            }
        }
        refuseCrossing(kept);
        AcousticsData.build(kept);
        return kept;
    }

    private static void refuseFixed(String key) {
        if (TuningClass.of(key) == TuningClass.FIXED) {
            throw new DataException("tuning", 0, key + " can't change in a running game");
        }
    }

    // A kind is a subwoofer or not by what the game built it as; its crossover ceiling can't move it across.
    private static void refuseCrossing(Tuning t) {
        for (Map.Entry<String, String> e : t.map().entrySet()) {
            if (!e.getKey().endsWith(".crossover_max_hz")) continue;
            String bundled = AcousticsData.defaults().text(e.getKey());
            if (bundled != null && (number(bundled) == 0.0) != (number(e.getValue()) == 0.0)) {
                throw new DataException("tuning", 0,
                        e.getKey() + " can't make a kind a subwoofer or stop it being one");
            }
        }
    }

    private static double number(String text) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    // The model a log line names, for testers' reports: the set's name, its values, its hash and a forced sky.
    public static String describe(Tuning t, AcousticsData model, ForcedSky sky) {
        String name = t.name().isEmpty() ? Presets.BUILT_IN : t.name();
        StringBuilder out = new StringBuilder(name);
        out.append(" (model ").append(model.hash(), 0, 8).append(')');
        if (t.isEmpty()) out.append(", the built-in values");
        else out.append(", ").append(t.size()).append(" changed: ").append(changes(t, 12));
        if (sky != ForcedSky.AUTO) out.append("; sky held at ").append(sky.name().toLowerCase(Locale.ROOT));
        return out.toString();
    }

    // Values the set changes from the bundled ones, for the log.
    public static String changes(Tuning t, int most) {
        StringBuilder out = new StringBuilder();
        int n = 0;
        for (Map.Entry<String, String> e : t.map().entrySet()) {
            if (n == most) {
                out.append(", and ").append(t.size() - most).append(" more");
                break;
            }
            out.append(n == 0 ? "" : ", ").append(e.getKey()).append(' ').append(e.getValue());
            n++;
        }
        return out.toString();
    }
}
