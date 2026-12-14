package com.nachtraben.soundstage.core.acoustics.model;

// One kind of speaker in a receiver's channel: `count` identical ones in step, placed and filtered. crossHz 0 is no
// crossover; frontWeight is coverage times clearance; floorM is the acoustic centre's height over its floor.
public record Part(KindSpec kind, int count, CrossoverType cross, double crossHz, int floorLike, int walls,
                   double frontWeight, boolean portBlocked, boolean characterPeaks, double floorM) {
    public enum CrossoverType { NONE, LOW_PASS, HIGH_PASS }

    public Part {
        frontWeight = Double.isNaN(frontWeight) || frontWeight <= 0.0 ? 0.0 : Math.min(1.0, frontWeight);
    }

    // One speaker in its usual place, with no receiver crossover.
    public static Part of(KindSpec kind) {
        return new Part(kind, 1, CrossoverType.NONE, 0.0, kind.usual.floorLike, kind.usual.walls, 0.0, false, true,
                kind.centreM);
    }

    // A kind alone in its usual place: a subwoofer through its low-pass at its highest, which covers every crossover a
    // receiver can set.
    public static Part alone(KindSpec kind) {
        Part part = of(kind);
        return kind.crossoverMaxHz > 0.0 ? part.crossed(CrossoverType.LOW_PASS, kind.crossoverMaxHz) : part;
    }

    public Part times(int n) {
        return new Part(kind, n, cross, crossHz, floorLike, walls, frontWeight, portBlocked, characterPeaks, floorM);
    }

    public Part crossed(CrossoverType type, double hz) {
        return new Part(kind, count, type, hz, floorLike, walls, frontWeight, portBlocked, characterPeaks, floorM);
    }

    public Part placed(int floor, int wall) {
        return new Part(kind, count, cross, crossHz, floor, wall, frontWeight, portBlocked, characterPeaks, floorM);
    }

    public Part muffled() {
        return muffled(1.0);
    }

    public Part muffled(double weight) {
        return new Part(kind, count, cross, crossHz, floorLike, walls, weight, portBlocked, characterPeaks, floorM);
    }

    // The part where the server measured it; an unmeasured placement keeps the kind's usual place.
    public Part at(int packed, double muffleWeight) {
        if (!Placement.measured(packed)) return this;
        Part p = placed(Placement.floorLike(packed), Placement.walls(packed));
        if (Placement.portBlocked(packed)) p = p.portsBlocked();
        return muffleWeight > 0.0 ? p.muffled(muffleWeight) : p;
    }

    public Part portsBlocked() {
        return new Part(kind, count, cross, crossHz, floorLike, walls, frontWeight, true, characterPeaks, floorM);
    }

    // A subwoofer standing on others: its floor is a block further down for each of them.
    public Part stackedOn(int below) {
        return new Part(kind, count, cross, crossHz, floorLike, walls, frontWeight, portBlocked, characterPeaks,
                kind.centreM + below);
    }

    public Part withCharacterPeaks(boolean enabled) {
        return new Part(kind, count, cross, crossHz, floorLike, walls, frontWeight, portBlocked, enabled, floorM);
    }
}
