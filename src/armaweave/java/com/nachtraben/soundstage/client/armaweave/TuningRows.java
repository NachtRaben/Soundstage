package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.data.Choices;
import com.nachtraben.soundstage.core.acoustics.data.TuningClass;
import com.nachtraben.soundstage.core.acoustics.data.ValueShape;
import com.nachtraben.soundstage.core.acoustics.model.KindSpec;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// The Values tab's lists: the mechanics, and one mechanic's keys as rows, each with the editor its value's shape needs.
final class TuningRows {
    static final String KIND = "kind";
    // The mechanics a tuner reaches for first come first; any other follows in the files' order.
    private static final List<String> ORDER = List.of("hearing", "world", "scale", "ground", "air", "reach", "delivery",
            "fades", "placement", "summing", "coherence", "cones", "subs", "crossover", "directional", "levels",
            "programme", "playback", "volume", "voices", "eq", "map", "top", "propagation", "bands", "pan", KIND);
    private static final String[] CAPTION = {"gui.soundstage.meter.deep", "gui.soundstage.meter.bass",
            "gui.soundstage.meter.mids", "gui.soundstage.meter.treble"};
    private static final String[] HZ = {"gui.soundstage.tuning.hz.deep", "gui.soundstage.tuning.hz.bass",
            "gui.soundstage.tuning.hz.mids", "gui.soundstage.tuning.hz.treble"};
    private static final int LIMIT = 120;

    record Option(String value, String label, boolean active) {
    }

    record Section(String value, String label, boolean active, boolean changed) {
    }

    // One of a region list's four numbers, with its region's name and centre frequency.
    record Field(int index, String caption, String hz, String value) {
    }

    // shape is choice, regions, number or text, which the page edits with a select, four numbers, one number or text.
    record Row(String key, String name, String help, String value, String unit, String jar, String kind,
            boolean changed,
               boolean fixed, String shape, List<Option> options, String optionHelp, List<Field> fields) {
        Row {
            options = List.copyOf(options);
            fields = List.copyOf(fields);
        }
    }

    private final TuningText words;

    TuningRows(TuningText words) {
        this.words = words;
    }

    // A key's mechanic: its first part, or the speakers for a kind's.
    static String sectionOf(String key) {
        if (key.startsWith("kind.")) return KIND;
        int dot = key.indexOf('.');
        return dot < 0 ? key : key.substring(0, dot);
    }

    List<Section> sections(AcousticsData jar, AcousticsData model, String current) {
        Set<String> names = new LinkedHashSet<>();
        Set<String> present = new LinkedHashSet<>();
        for (String key : jar.keys()) present.add(sectionOf(key));
        for (String id : ORDER) {
            if (present.contains(id)) names.add(id);
        }
        names.addAll(present);
        Set<String> changed = new LinkedHashSet<>();
        for (String key : model.tuning().map().keySet()) changed.add(sectionOf(key));
        List<Section> out = new ArrayList<>();
        for (String name : names) {
            out.add(new Section(name, words.mechanic(name), name.equals(current), changed.contains(name)));
        }
        return out;
    }

    List<Option> kinds(AcousticsData model, String current) {
        List<Option> out = new ArrayList<>();
        for (KindSpec k : model.kinds().all()) out.add(new Option(k.id, k.name, k.id.equals(current)));
        return out;
    }

    // The rows of a mechanic (a kind's own columns for the picked kind), or every key whose name or text has the words
    // searched for. `pending` holds a region list's numbers sent and not yet seen back, by key.
    List<Row> rows(AcousticsData jar, AcousticsData model, String section, String kind, String find,
                   Map<String, String[]> pending) {
        String needle = find.toLowerCase(Locale.ROOT);
        List<Row> out = new ArrayList<>();
        for (String key : jar.keys()) {
            if (needle.isEmpty() ? !inSection(key, section, kind) : !matches(key, needle, model)) continue;
            out.add(row(jar, model, key, !needle.isEmpty(), pending));
            if (out.size() == LIMIT) break;
        }
        return out;
    }

    private static boolean inSection(String key, String section, String kind) {
        if (!sectionOf(key).equals(section)) return false;
        return !section.equals(KIND) || TuningText.kindId(key).equals(kind);
    }

    private boolean matches(String key, String needle, AcousticsData model) {
        return key.contains(needle) || words.name(key).toLowerCase(Locale.ROOT).contains(needle)
                || words.help(key).toLowerCase(Locale.ROOT).contains(needle);
    }

    private Row row(AcousticsData jar, AcousticsData model, String key, boolean searching, Map<String,
            String[]> pending) {
        TuningClass cls = TuningClass.of(key);
        String value = model.text(key);
        String bundled = jar.text(key);
        ValueShape shape = cls == TuningClass.FIXED ? ValueShape.TEXT : ValueShape.of(key, bundled);
        String name = searching && key.startsWith("kind.") ? kindName(model,
                key) + " · " + words.name(key) : words.name(key);
        String shown = shape == ValueShape.REGIONS && pending.containsKey(key) ? String.join(";",
                pending.get(key)) : value;
        List<Option> options = shape == ValueShape.CHOICE ? options(key, value) : List.of();
        String help = words.help(key);
        String optionHelp = options.isEmpty() ? "" : words.optionHelp(key, value);
        return new Row(key, name, help, shown, jar.unit(key) == null || shape == ValueShape.CHOICE ? "" : jar.unit(key),
                shape == ValueShape.CHOICE ? words.optionLabel(key, bundled.trim().toUpperCase(Locale.ROOT)) : bundled,
                words.text("gui.soundstage.tuning.class." + cls.name().toLowerCase(Locale.ROOT)),
                !value.equals(bundled), cls == TuningClass.FIXED, shape.name().toLowerCase(Locale.ROOT), options,
                optionHelp, shape == ValueShape.REGIONS ? fields(shown) : List.of());
    }

    private List<Option> options(String key, String value) {
        List<Option> out = new ArrayList<>();
        for (String name : Choices.names(key)) out.add(new Option(name, words.optionLabel(key, name),
                name.equals(value)));
        return out;
    }

    private List<Field> fields(String value) {
        String[] parts = value.split(";", -1);
        List<Field> out = new ArrayList<>();
        for (int i = 0; i < parts.length && i < CAPTION.length; i++) {
            out.add(new Field(i, words.text(CAPTION[i]), words.text(HZ[i]), parts[i]));
        }
        return out;
    }

    private static String kindName(AcousticsData model, String key) {
        String id = TuningText.kindId(key);
        for (KindSpec k : model.kinds().all()) {
            if (k.id.equals(id)) return k.name;
        }
        return id;
    }
}
