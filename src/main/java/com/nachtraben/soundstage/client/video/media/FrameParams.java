package com.nachtraben.soundstage.client.video.media;

import com.nachtraben.soundstage.core.video.ColorMatrix;
import com.nachtraben.soundstage.core.video.PictureParams;
import com.nachtraben.soundstage.core.video.VideoStream;
import dev.armadeus.armaweave.host.VideoFrame;

import java.nio.ByteBuffer;
import java.util.Arrays;

// The picture pass's parameters for one decoded picture: where its planes lie and how its colours convert.
public final class FrameParams {
    private final int[] values = new int[PictureParams.PARAMS];

    public static boolean deep(VideoFrame frame) {
        return frame.format() == VideoFrame.Format.I010 || frame.format() == VideoFrame.Format.P010;
    }

    public static int bytesPerSample(VideoFrame frame) {
        return deep(frame) ? 2 : 1;
    }

    private static boolean semiPlanar(VideoFrame frame) {
        return frame.format() == VideoFrame.Format.NV12 || frame.format() == VideoFrame.Format.P010;
    }

    static ColorMatrix matrix(VideoFrame frame, VideoStream stream) {
        if (stream.hdr()) return ColorMatrix.BT2020;
        return switch (frame.colorSpace()) {
            case BT2020 -> ColorMatrix.BT2020;
            case BT601 -> ColorMatrix.BT601;
            default -> ColorMatrix.BT709;
        };
    }

    // The decoder's word on PQ or HLG stands; with none, the server's description of the stream does.
    static VideoStream.Transfer transfer(VideoFrame frame, VideoStream stream) {
        return switch (frame.transfer()) {
            case PQ -> VideoStream.Transfer.PQ;
            case HLG -> VideoStream.Transfer.HLG;
            default -> stream.transfer();
        };
    }

    public void write(VideoFrame frame, VideoStream stream, ByteBuffer out) {
        ColorMatrix matrix = matrix(frame, stream);
        boolean fullRange = frame.range() == VideoFrame.Range.FULL;
        ColorMatrix.Coefficients c = matrix.coefficients(fullRange);
        boolean semi = semiPlanar(frame);
        Arrays.fill(values, 0);
        values[PictureParams.LUMA_ROWS] = frame.height();
        values[PictureParams.CR_OFFSET] = semi ? 1 : (frame.width() + 1) / 2;
        values[PictureParams.CHROMA_STEP] = semi ? 2 : 1;
        values[PictureParams.SAMPLE_SHIFT] = frame.format() == VideoFrame.Format.P010 ? 16 - frame.bitDepth() : 0;
        values[PictureParams.Y_SCALE] = c.yScale256();
        values[PictureParams.Y_OFFSET] = c.yOffset();
        values[PictureParams.R_CR] = c.rCr256();
        values[PictureParams.G_CB] = c.gCb256();
        values[PictureParams.G_CR] = c.gCr256();
        values[PictureParams.B_CB] = c.bCb256();
        values[PictureParams.PICTURE_WIDTH] = frame.width();
        values[PictureParams.PICTURE_HEIGHT] = frame.height();
        values[PictureParams.OUTPUT_WIDTH] = frame.width();
        values[PictureParams.OUTPUT_HEIGHT] = frame.height();
        if (deep(frame)) PictureParams.putWide(values, frame.bitDepth(), transfer(frame, stream), matrix, fullRange);
        PictureParams.put(out, values);
    }
}
