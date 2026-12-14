package com.nachtraben.soundstage.core.video;

public final class PictureAdmission {

    public static final long SETTLE_NANOS = PicturePressure.SETTLE_NANOS;

    public enum Kind {
        ADMITTED,
        CEILING,
        SETTLING,
        COPY_BEHIND,
        CATCHING_UP,
        BUSY,
        NO_ROOM,
        RESTING,
        // Asked of a relay that has stopped or of a track it no longer plays: not a refusal to show anyone.
        GONE
    }

    public record Answer(Kind kind, ProcessorLoad.Reading reading, int height) {
        public Answer(Kind kind, ProcessorLoad.Reading reading) {
            this(kind, reading, PicturePressure.FULL);
        }

        public boolean admitted() {
            return kind == Kind.ADMITTED;
        }
    }

    public interface Room {
        boolean copiesHeldBack();

        default boolean everyCopyHeldBack() {
            return copiesHeldBack();
        }
    }

    private final PicturePressure pressure;

    public PictureAdmission(PicturePressure pressure) {
        this.pressure = pressure;
    }

    public Answer decide(int taken, int ceiling, long nowNanos, PicturePressure.Wish wish, Room room) {
        if (ceiling > 0 && taken >= ceiling) return new Answer(Kind.CEILING, null);
        return pressure.admit(nowNanos, taken, wish, room);
    }
}
