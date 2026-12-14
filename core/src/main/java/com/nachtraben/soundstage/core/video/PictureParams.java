package com.nachtraben.soundstage.core.video;

import java.nio.ByteBuffer;

public final class PictureParams {

    public static final int PARAMS = 23;
    public static final int ORIGIN_X = 0;
    public static final int ORIGIN_Y = 1;
    public static final int LUMA_ROWS = 2;
    // A chroma row's samples: CHROMA_STEP apart a pixel (2 interleaved, 1 split), Cb at CB_OFFSET and Cr at CR_OFFSET.
    public static final int CR_OFFSET = 3;
    public static final int Y_SCALE = 4;
    public static final int Y_OFFSET = 5;
    public static final int R_CR = 6;
    public static final int G_CB = 7;
    public static final int G_CR = 8;
    public static final int B_CB = 9;
    public static final int PICTURE_WIDTH = 10;
    public static final int PICTURE_HEIGHT = 11;
    public static final int OUTPUT_WIDTH = 12;
    public static final int OUTPUT_HEIGHT = 13;
    // The shader's wide path, for samples deeper than 8 bits: the sample's bits, the transfer, the matrix as
    // ten-thousandths, the range and the brightest level the signal reaches in hundreds of a nominal white.
    public static final int SAMPLE_BITS = 14;
    public static final int TRANSFER = 15;
    public static final int KR = 16;
    public static final int KB = 17;
    public static final int FULL_RANGE = 18;
    public static final int PEAK = 19;
    public static final int CHROMA_STEP = 20;
    public static final int CB_OFFSET = 21;
    // A 16-bit sample holding its value in its top bits (P010) is shifted down this far.
    public static final int SAMPLE_SHIFT = 22;
    // ffmpeg's tone map assumes a signal reaching 1200 nits when the stream does not say.
    public static final int DEFAULT_PEAK = 1200;

    private PictureParams() {
    }

    public static void putWide(int[] values, int bitDepth, VideoStream.Transfer transfer, ColorMatrix matrix,
                               boolean fullRange) {
        values[SAMPLE_BITS] = bitDepth;
        values[TRANSFER] = transfer.ordinal();
        values[KR] = matrix.kr10000();
        values[KB] = matrix.kb10000();
        values[FULL_RANGE] = fullRange ? 1 : 0;
        values[PEAK] = DEFAULT_PEAK;
    }

    public static void put(ByteBuffer out, int[] values) {
        ByteBuffer to = out.duplicate().clear();
        for (int value : values) to.put((byte) (value >> 8)).put((byte) value).put((byte) 0).put((byte) 255);
    }

    public static void writeOutput(ByteBuffer params, int width, int height) {
        ByteBuffer to = params.duplicate().clear();
        to.position(OUTPUT_WIDTH * 4);
        to.put((byte) (width >> 8)).put((byte) width).put((byte) 0).put((byte) 255);
        to.put((byte) (height >> 8)).put((byte) height).put((byte) 0).put((byte) 255);
    }
}
