package com.nachtraben.soundstage.core.video;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

// Why one track's samples were dropped, counted by reason; the first of each reason is reported, the rest only counted.
public final class DecodeProblems {

    private final Map<String, Integer> counts = new LinkedHashMap<>();
    private final Consumer<String> report;

    public DecodeProblems(Consumer<String> report) {
        this.report = report;
    }

    public void count(String reason) {
        if (counts.merge(reason, 1, Integer::sum) == 1 && report != null) report.accept(reason);
    }

    public int countOf(String reason) {
        return counts.getOrDefault(reason, 0);
    }

    public int total() {
        int total = 0;
        for (int n : counts.values()) total += n;
        return total;
    }

    public Map<String, Integer> counts() {
        return Map.copyOf(counts);
    }
}
