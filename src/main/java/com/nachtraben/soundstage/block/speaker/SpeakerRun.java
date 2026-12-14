package com.nachtraben.soundstage.block.speaker;

import net.minecraft.core.Direction;
import org.jetbrains.annotations.Nullable;

// How a kind joins its neighbours: alone, a row along its width drawn as one piece, or a column hung below a top box.
public record SpeakerRun(Shape shape, int size) {
    public enum Shape {
        LONE,
        ROW,
        HANGING_COLUMN
    }

    public static final SpeakerRun LONE = new SpeakerRun(Shape.LONE, 1);

    public static SpeakerRun row(int size) {
        return new SpeakerRun(Shape.ROW, size);
    }

    public static SpeakerRun hangingColumn(int size) {
        return new SpeakerRun(Shape.HANGING_COLUMN, size);
    }

    public boolean hangs() {
        return shape == Shape.HANGING_COLUMN;
    }

    // A row's blocks draw as one piece, so they must also agree on the grille.
    public boolean drawsAsOne() {
        return shape == Shape.ROW;
    }

    // From a block to the next along the run: down a hang, or across a row's width when it faces a side square on.
    @Nullable
    public Direction next(int rotation) {
        return switch (shape) {
            case LONE -> null;
            case HANGING_COLUMN -> Direction.DOWN;
            case ROW -> {
                Direction facing = switch (rotation & 15) {
                    case 0 -> Direction.NORTH;
                    case 4 -> Direction.WEST;
                    case 8 -> Direction.SOUTH;
                    case 12 -> Direction.EAST;
                    default -> null;
                };
                yield facing == null ? null : facing.getClockWise();
            }
        };
    }
}
