package com.nachtraben.soundstage.block.speaker;

import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

public enum SpeakerMount implements StringRepresentable {
    FLOOR,
    WALL,
    CEILING;

    public static final SpeakerMount[] FLOOR_ONLY = {FLOOR};
    public static final SpeakerMount[] WALL_AND_CEILING = {CEILING, WALL};
    public static final SpeakerMount[] FLOOR_AND_WALL = {FLOOR, WALL};
    public static final SpeakerMount[] ALL = {FLOOR, WALL, CEILING};

    public static Direction wallFacing(int rotation) {
        return switch (((rotation + 2) >> 2) & 3) {
            case 1 -> Direction.WEST;
            case 2 -> Direction.SOUTH;
            case 3 -> Direction.EAST;
            default -> Direction.NORTH;
        };
    }

    // The rotation a block turns to when it faces out of a wall.
    public static int wallRotation(Direction face) {
        return switch (face) {
            case WEST -> 4;
            case SOUTH -> 8;
            case EAST -> 12;
            default -> 0;
        };
    }

    // A block moved onto a wall snaps to the nearest of the four wall facings; the other mounts keep their turn.
    public static int rotationOnMount(SpeakerMount mount, int rotation) {
        return mount == WALL ? wallRotation(wallFacing(rotation)) : rotation;
    }

    @Override
    public @NotNull String getSerializedName() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String key() {
        return "gui.soundstage.speaker.mount." + name().toLowerCase(Locale.ROOT);
    }
}
