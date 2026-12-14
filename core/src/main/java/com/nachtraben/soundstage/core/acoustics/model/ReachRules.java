package com.nachtraben.soundstage.core.acoustics.model;

// Margins over hearing where a sound is clearly noticed and where its faint trace ends, and where the bend to a reach
// cap starts: each bendDbPerHalving of margin at the cap halves the start, held between the two fractions of the cap.
public record ReachRules(double noticeDb, double faintDb, double bendEarliest, double bendLatest,
                         double bendDbPerHalving) {
    public double bendStart(double limit, double marginDb) {
        double start = limit * Math.pow(2.0, -marginDb / bendDbPerHalving);
        return Math.max(bendEarliest * limit, Math.min(bendLatest * limit, start));
    }
}
