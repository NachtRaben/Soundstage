package com.nachtraben.soundstage.core.acoustics.data;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

// The rows of a key-value file by key, each read once with its range checked; a key never read is refused.
final class Values {
    private final Tsv table;
    private final Map<String, Tsv.Row> rows = new LinkedHashMap<>();
    private final Set<String> read = new HashSet<>();

    Values(Tsv table) {
        this.table = table;
        for (Tsv.Row row : table.rows) {
            String key = row.text("key");
            if (key.isEmpty() || rows.put(key, row) != null) throw row.error("key '" + key + "' is empty or repeated");
            if (row.text("unit").isEmpty()) throw row.error(key + " has no unit");
        }
    }

    double number(String key, double min, double max) {
        return list(key, 1, min, max)[0];
    }

    // Above 0, up to max.
    double positive(String key, double max) {
        double v = number(key, 0, max);
        if (!(v > 0.0)) throw error(key, "is " + v + ", not above 0");
        return v;
    }

    // Strictly under another value already read.
    double below(String key, double min, double limit, String limitKey) {
        double v = number(key, min, limit);
        if (!(v < limit)) throw error(key, "is " + v + ", not under " + limitKey + " " + limit);
        return v;
    }

    int whole(String key, int min, int max) {
        double v = number(key, min, max);
        if (v != Math.rint(v)) throw error(key, "is " + v + ", not a whole number");
        return (int) v;
    }

    // A switch: one of the names of the enum the key's choices come from, as written in the file.
    <E extends Enum<E>> E choice(String key) {
        Class<E> type = Choices.type(key);
        Tsv.Row row = rows.get(key);
        if (row == null) throw new DataException(table.file, 0, "no row for " + key);
        read.add(key);
        String text = row.text("value");
        for (E e : type.getEnumConstants()) {
            if (e.name().equals(text)) return e;
        }
        StringBuilder names = new StringBuilder();
        for (E e : type.getEnumConstants()) names.append(names.length() == 0 ? "" : ", ").append(e.name());
        throw row.error(key + " is '" + text + "', not one of " + names);
    }

    double[] ascending(String key, int count, double min, double max) {
        double[] v = list(key, count, min, max);
        for (int i = 1; i < count; i++) {
            if (!(v[i] > v[i - 1])) throw error(key, "is not in ascending order");
        }
        return v;
    }

    // How many values a list row holds, for a list whose length is the data's own.
    int count(String key) {
        Tsv.Row row = rows.get(key);
        if (row == null) throw new DataException(table.file, 0, "no row for " + key);
        return Tsv.list(row.text("value")).length;
    }

    double[] list(String key, int count, double min, double max) {
        Tsv.Row row = rows.get(key);
        if (row == null) throw new DataException(table.file, 0, "no row for " + key);
        read.add(key);
        String[] items = Tsv.list(row.text("value"));
        if (items.length != count) throw row.error(key + " has " + items.length + " values, not " + count);
        double[] out = new double[count];
        for (int i = 0; i < count; i++) {
            double v = AcousticsLoader.parse(items[i]);
            if (!(v >= min && v <= max)) {
                throw row.error(key + " is " + items[i] + ", outside [" + min + ", " + max + "] " + row.text("unit"));
            }
            out[i] = v;
        }
        return out;
    }

    DataException error(String key, String message) {
        Tsv.Row row = rows.get(key);
        return row != null ? row.error(key + " " + message) : new DataException(table.file, 0, key + " " + message);
    }

    // Every row has been read: a misspelt key would otherwise leave the value it meant to set at its old one.
    void finish() {
        for (Map.Entry<String, Tsv.Row> e : rows.entrySet()) {
            if (!read.contains(e.getKey())) throw e.getValue().error("unknown key " + e.getKey());
        }
    }
}
