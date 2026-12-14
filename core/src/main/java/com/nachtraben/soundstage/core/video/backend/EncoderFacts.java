package com.nachtraben.soundstage.core.video.backend;

import com.nachtraben.soundstage.core.video.PictureCopy;
import com.nachtraben.soundstage.core.video.VideoStream;

// What the server's media module claims it can do for a copy, opening nothing: which streams its graphics card and
// its processor's encoders make, and which sources the card decodes.
public interface EncoderFacts {

    EncoderFacts NONE = new EncoderFacts() {
        @Override
        public boolean cardEncodes(VideoStream stream, int width, int height) {
            return false;
        }

        @Override
        public boolean cardDecodes(VideoStream stream, int width, int height) {
            return false;
        }
    };

    boolean cardEncodes(VideoStream stream, int width, int height);

    boolean cardDecodes(VideoStream stream, int width, int height);

    // The processor's encoders under the server's switches; the codec pack's only once an operator agreed to it.
    default boolean softwareEncodes(VideoStream stream, int width, int height) {
        return false;
    }

    // False until the providers have been asked; a copy waits for that rather than being refused.
    default boolean settled() {
        return true;
    }

    // Whether the card that decodes this stream also scales it to a copy's size; on the processor a 2160-line picture
    // costs about 30 ms, so a copy made only to be smaller is made only where this holds.
    default boolean cardScales(VideoStream stream, int width, int height) {
        return false;
    }

    // Whether the card that decodes this stream also makes it 8-bit SDR for an encoder (depth and HDR tone map); an HDR
    // film is copied only where this holds.
    default boolean cardConverts(VideoStream stream, int width, int height) {
        return false;
    }

    // Whether the server's switches leave on the encoder of this id, as the decoder process names it.
    default boolean switchedOn(String encoder) {
        return true;
    }

    // Where a copy's decoder and encoder are opened, or null where no copy can be made.
    default PictureCopy.Opener opener() {
        return null;
    }
}
