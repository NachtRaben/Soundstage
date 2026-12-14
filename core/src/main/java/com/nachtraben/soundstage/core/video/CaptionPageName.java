package com.nachtraben.soundstage.core.video;

// The name of the caption page a display draws into, made again only when its source or its size changes.
public final class CaptionPageName {
    private String name;
    private boolean sample;
    private long source;
    private int width;
    private int height;

    // A cue's page is its receiver's at the display's size; a style sample's is the display's own, whatever its size.
    public String of(boolean sample, long source, int width, int height) {
        if (sample) {
            width = 0;
            height = 0;
        }
        if (name == null || this.sample != sample || this.source != source || this.width != width
                || this.height != height) {
            this.sample = sample;
            this.source = source;
            this.width = width;
            this.height = height;
            name = sample ? "sample/" + source : source + "/" + width + "x" + height;
        }
        return name;
    }
}
