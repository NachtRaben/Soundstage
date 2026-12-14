package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.core.acoustics.model.Ambient;
import net.minecraft.core.BlockPos;

// What is heard here, summed over every receiver in earshot, per region in dB SPL: the model's steady level, the live
// level (slow and fast) and its held peak, and the floor. The loudest receiver's position is null when none is heard.
public record LevelsHere(BlockPos receiver, double distance, int receivers, double[] levelDb, double[] liveDb,
                         double[] fastDb, double[] peakDb, double totalDb, double liveTotalDb, double[] floorDb,
                         double[] fade,
                         Ambient ambient) {
    // False when no receiver is in earshot: the levels are then silent and only the floors are known.
    public boolean heard() {
        return receivers > 0;
    }
}
