package com.nachtraben.soundstage.core.video;

public record VideoAccessUnit(long pts90k, long dts90k, boolean keyframe, byte[] annexB, VideoCodec codec) {

    public VideoAccessUnit(long pts90k, long dts90k, boolean keyframe, byte[] annexB) {
        this(pts90k, dts90k, keyframe, annexB, VideoCodec.H264);
    }
}
