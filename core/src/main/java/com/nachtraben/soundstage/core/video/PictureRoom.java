package com.nachtraben.soundstage.core.video;

import java.util.EnumSet;
import java.util.Set;

// The codecs every watcher counted can show and the server can send as they are, what each viewer may be sent in
// bits a second (0 for no limit), and what every watcher plays smoothly.
public record PictureRoom(Set<VideoCodec> passable, long maxBitsPerSecond, Smooth smooth) {
    public static final PictureRoom H264_ONLY = new PictureRoom(Set.of(VideoCodec.H264), 0);

    public PictureRoom {
        passable = passable.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(passable));
        smooth = smooth == null ? Smooth.ANY : smooth;
    }

    public PictureRoom(Set<VideoCodec> passable, long maxBitsPerSecond) {
        this(passable, maxBitsPerSecond, Smooth.ANY);
    }

    public PictureRoom narrowedTo(Set<VideoCodec> codecs) {
        EnumSet<VideoCodec> both = passable.isEmpty() ? EnumSet.noneOf(VideoCodec.class) : EnumSet.copyOf(passable);
        both.retainAll(codecs);
        return new PictureRoom(both, maxBitsPerSecond, smooth);
    }

    public PictureRoom withMaxBits(long bits) {
        return new PictureRoom(passable, bits, smooth);
    }

    // Whether every watcher counted decodes a picture of this codec, size and rate in time.
    @FunctionalInterface
    public interface Smooth {
        Smooth ANY = (codec, width, height, fps) -> true;

        boolean plays(VideoCodec codec, int width, int height, double fps);
    }
}
