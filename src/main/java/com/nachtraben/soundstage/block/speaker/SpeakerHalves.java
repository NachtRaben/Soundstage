package com.nachtraben.soundstage.block.speaker;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

// The rule for a speaker two blocks tall, as for a door: the lower half is the speaker, the upper one claims its space.
public final class SpeakerHalves {
    private SpeakerHalves() {}

    // LONE is a speaker saved before it was two blocks tall, which loads without the property and takes the default.
    public enum Half implements StringRepresentable {
        LOWER,
        UPPER,
        LONE;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum Change { KEEP, TAKE_PARTNER, GONE }

    // Only the half that stands on the floor holds the block entity, links, takes settings and drops the item.
    public static boolean holdsSpeaker(Half half) {
        return half != Half.UPPER;
    }

    // Either half acts as the speaker, as either half of a door is the door; an upper half without the speaker below
    // acts on itself. below is the half of the block below, or null for any other block.
    public static BlockPos speakerPos(Half half, @Nullable Half below, BlockPos pos) {
        return holdsSpeaker(half) || below == null || !holdsSpeaker(below) ? pos : pos.below();
    }

    // A change toward the partner keeps a half only while its other half is there (neighbour: that half, or null),
    // and the half then takes its turn and grille. A lone half has no partner to lose, so nothing breaks it.
    public static Change onNeighbour(Half half, Direction changed, @Nullable Half neighbour) {
        if (half == Half.LONE) return Change.KEEP;
        if (changed != (half == Half.LOWER ? Direction.UP : Direction.DOWN)) return Change.KEEP;
        boolean partner = half == Half.LOWER ? neighbour == Half.UPPER : neighbour != null && holdsSpeaker(neighbour);
        return partner ? Change.TAKE_PARTNER : Change.GONE;
    }

    // A lone half becomes a whole speaker once the block above it is free to take its upper half.
    public static boolean heals(Half half, boolean aboveFree) {
        return half == Half.LONE && aboveFree;
    }

    // In creative, breaking the upper half takes the speaker below without the drop it would leave as it goes.
    public static boolean takesLowerWithoutDrop(boolean creative, Half broken, @Nullable Half below) {
        return creative && !holdsSpeaker(broken) && below != null && holdsSpeaker(below);
    }
}
