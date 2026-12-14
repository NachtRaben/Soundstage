package com.nachtraben.soundstage.core.acoustics.data;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// The bundled presets, each a tuning text named by its file
// (presets.txt lists them in order); the built-in values first.
public final class Presets {
    public static final String BUILT_IN = "built-in";
    private static final String DIR = "/soundstage/acoustics/presets/";

    private final List<Tuning> all;

    private Presets(List<Tuning> all) {
        this.all = Collections.unmodifiableList(all);
    }

    public static Presets bundled() {
        List<Tuning> out = new ArrayList<>();
        out.add(Tuning.NONE.named(BUILT_IN));
        for (String line : read("presets.txt").split("\n")) {
            String id = line.strip();
            if (id.isEmpty() || id.startsWith("#")) continue;
            out.add(Tuning.parse(read(id + ".tsv")).named(id));
        }
        return new Presets(out);
    }

    public Tuning builtIn() {
        return all.get(0);
    }

    public List<Tuning> all() {
        return all;
    }

    public Tuning named(String id) {
        for (Tuning t : all) {
            if (t.name().equals(id)) return t;
        }
        return null;
    }

    private static String read(String file) {
        try (InputStream in = Presets.class.getResourceAsStream(DIR + file)) {
            if (in == null) throw new IllegalStateException(DIR + file + " is not bundled");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
