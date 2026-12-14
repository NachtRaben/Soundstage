package com.nachtraben.soundstage.core.acoustics.data;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// A plain tab-separated table: a header row naming the columns, then one row per line; blank lines are skipped.
final class Tsv {
    final String file;
    private final Map<String, Integer> columns = new HashMap<>();
    final List<Row> rows = new ArrayList<>();

    private Tsv(String file) {
        this.file = file;
    }

    static Tsv parse(String file, byte[] bytes, String... required) {
        Tsv table = new Tsv(file);
        String[] lines = new String(bytes, StandardCharsets.UTF_8).split("\n", -1);
        int header = -1;
        for (int i = 0; i < lines.length; i++) {
            String line = stripCr(lines[i]);
            if (line.isBlank()) continue;
            String[] cells = cells(line);
            if (header < 0) {
                header = i;
                for (int c = 0; c < cells.length; c++) table.columns.put(cells[c].trim(), c);
                for (String name : required) {
                    if (!table.columns.containsKey(name)) throw new DataException(file, i + 1, "no column " + name);
                }
                continue;
            }
            if (cells.length != table.columns.size()) {
                throw new DataException(file, i + 1, cells.length + " cells, the header has " + table.columns.size());
            }
            table.rows.add(table.new Row(i + 1, cells));
        }
        if (header < 0) throw new DataException(file, 0, "empty");
        return table;
    }

    private static String stripCr(String line) {
        return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
    }

    private static String[] cells(String line) {
        List<String> out = new ArrayList<>();
        int from = 0;
        for (int tab = line.indexOf('\t'); tab >= 0; tab = line.indexOf('\t', from)) {
            out.add(line.substring(from, tab));
            from = tab + 1;
        }
        out.add(line.substring(from));
        return out.toArray(new String[0]);
    }

    Iterable<String> columnNames() {
        return columns.keySet();
    }

    final class Row {
        final int line;
        private final String[] cells;
        private boolean tuned;

        private Row(int line, String[] cells) {
            this.line = line;
            this.cells = cells;
        }

        String text(String column) {
            return cells[columns.get(column)].trim();
        }

        // A tuning's value in place of the file's; errors then name the tuning, not the file's line.
        void tune(String column, String text) {
            cells[columns.get(column)] = text;
            tuned = true;
        }

        DataException error(String message) {
            return tuned ? new DataException("tuning", 0, message) : new DataException(file, line, message);
        }
    }

    // Splits a `;` list; "-" is the empty list.
    static String[] list(String cell) {
        if (cell.equals("-") || cell.isEmpty()) return new String[0];
        List<String> out = new ArrayList<>();
        int from = 0;
        for (int at = cell.indexOf(';'); at >= 0; at = cell.indexOf(';', from)) {
            out.add(cell.substring(from, at).trim());
            from = at + 1;
        }
        out.add(cell.substring(from).trim());
        return out.toArray(new String[0]);
    }
}
