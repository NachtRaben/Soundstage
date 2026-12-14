package com.nachtraben.soundstage.core.acoustics.data;

import java.util.Collections;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

// Values that replace the bundled files' own, one `key value` per line: the constants' and engine's keys, and
// kind.<id>.<column> for one cell of a kind. The first comment line names the set. The loader checks every value.
public final class Tuning {
    public static final Tuning NONE = new Tuning("", new TreeMap<>());
    public static final int MAX_CHARS = 65536;
    public static final int MAX_NAME = 64;
    private static final String SOURCE = "tuning";

    private final String name;
    private final SortedMap<String, String> values;

    private Tuning(String name, SortedMap<String, String> values) {
        this.name = name;
        this.values = Collections.unmodifiableSortedMap(values);
    }

    // Lines of `key value`, `key<TAB>value` or `key = value`; `#` starts a comment; blank lines are skipped.
    public static Tuning parse(String text) {
        if (text.length() > MAX_CHARS) throw new DataException(SOURCE, 0, "longer than " + MAX_CHARS + " characters");
        String name = null;
        SortedMap<String, String> values = new TreeMap<>();
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            if (line.isEmpty()) continue;
            if (line.charAt(0) == '#') {
                if (name == null && values.isEmpty()) name = line.substring(1).strip();
                continue;
            }
            int split = 0;
            while (split < line.length() && !Character.isWhitespace(line.charAt(split)) && line.charAt(split) != '=') {
                split++;
            }
            String key = line.substring(0, split);
            String rest = line.substring(split).strip();
            if (rest.startsWith("=")) rest = rest.substring(1);
            String value = compact(rest);
            if (!validKey(key)) throw new DataException(SOURCE, i + 1, "'" + key + "' is not a key");
            if (value.isEmpty()) throw new DataException(SOURCE, i + 1, key + " has no value");
            if (values.put(key, value) != null) throw new DataException(SOURCE, i + 1, key + " is given twice");
        }
        return new Tuning(name(name), values);
    }

    // The set as text: its name, then its values in key order, one tab between key and value.
    public String text() {
        StringBuilder out = new StringBuilder();
        if (!name.isEmpty()) out.append("# ").append(name).append('\n');
        out.append(valuesText());
        return out.toString();
    }

    // The values alone in key order: two sets with equal values are one model whatever their names.
    public String valuesText() {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> e : values.entrySet()) {
            out.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        }
        return out.toString();
    }

    public String name() {
        return name;
    }

    public Tuning named(String newName) {
        return new Tuning(name(newName), new TreeMap<>(values));
    }

    public Map<String, String> map() {
        return values;
    }

    public String get(String key) {
        return values.get(key);
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    public int size() {
        return values.size();
    }

    public Tuning with(String key, String value) {
        String v = compact(value);
        if (!validKey(key)) throw new DataException(SOURCE, 0, "'" + key + "' is not a key");
        if (v.isEmpty()) throw new DataException(SOURCE, 0, key + " has no value");
        SortedMap<String, String> out = new TreeMap<>(values);
        out.put(key, v);
        return new Tuning(name, out);
    }

    public Tuning without(String key) {
        if (!values.containsKey(key)) return this;
        SortedMap<String, String> out = new TreeMap<>(values);
        out.remove(key);
        return new Tuning(name, out);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Tuning t && t.name.equals(name) && t.values.equals(values);
    }

    @Override
    public int hashCode() {
        return name.hashCode() * 31 + values.hashCode();
    }

    private static String name(String raw) {
        if (raw == null) return "";
        String n = raw.strip();
        return n.length() > MAX_NAME ? n.substring(0, MAX_NAME) : n;
    }

    // Values never hold spaces (lists are `;`), so a pasted `4; 5.5` and `4;5.5` are the same set.
    private static String compact(String raw) {
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (!Character.isWhitespace(c)) out.append(c);
        }
        return out.toString();
    }

    private static boolean validKey(String key) {
        if (key.isEmpty() || key.length() > 96) return false;
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '.' || c == '_' || c == '-')) return false;
        }
        return true;
    }
}
