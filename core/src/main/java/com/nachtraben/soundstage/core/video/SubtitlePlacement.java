package com.nachtraben.soundstage.core.video;

// Where a picture subtitle lands: its canvas laid over the video's picture as the film was framed, and each part cut
// to one screen block's face inside its bezels, so nothing shows where a block is missing.
public final class SubtitlePlacement {
    private SubtitlePlacement() {}

    // A DVD subtitle is drawn on the stored frame, whose pixels are not square, so it stretches to the picture. Any
    // other canvas covers the picture: a film cut to its picture keeps its subtitles in the display's bars.
    public static DisplayLayout.Rect canvas(DisplayLayout.Rect picture, int canvasWidth, int canvasHeight) {
        double scale = scale(picture, canvasWidth, canvasHeight);
        if (scale == 0) return picture;
        double width = canvasWidth * scale, height = canvasHeight * scale;
        return new DisplayLayout.Rect(picture.x() + (picture.width() - width) / 2,
                picture.y() + (picture.height() - height) / 2, width, height);
    }

    // Display cells per canvas pixel when the canvas covers the picture; 0 when it stretches to it.
    private static double scale(DisplayLayout.Rect picture, int canvasWidth, int canvasHeight) {
        if (storedFrame(canvasWidth, canvasHeight)) return 0;
        return Math.max(picture.width() / canvasWidth, picture.height() / canvasHeight);
    }

    static boolean storedFrame(int width, int height) {
        return (width == 720 || width == 704 || width == 352) && (height == 480 || height == 576 || height == 240
                || height == 288);
    }

    // Fills out with the part's left, bottom, right and top edges on the block's face (0 to 1, upward), then its
    // atlas left, top, right and bottom; false when the part misses the block's face.
    public static boolean onBlock(DisplayLayout.Rect picture, PictureWire wire, int part, int atlasRow, int col,
                                  int row, double insetLeft, double insetRight, double insetBottom, double insetTop,
                                  float[] out) {
        double scale = scale(picture, wire.canvasWidth(), wire.canvasHeight());
        double perX = scale == 0 ? picture.width() / wire.canvasWidth() : scale;
        double perY = scale == 0 ? picture.height() / wire.canvasHeight() : scale;
        double canvasLeft = picture.x() + (picture.width() - wire.canvasWidth() * perX) / 2;
        double canvasTop = picture.y() + (picture.height() + wire.canvasHeight() * perY) / 2;
        double left = canvasLeft + wire.x(part) * perX;
        double right = left + wire.width(part) * perX;
        double top = canvasTop - wire.y(part) * perY;
        double bottom = top - wire.height(part) * perY;
        double cutLeft = Math.max(left, col + insetLeft), cutRight = Math.min(right, col + 1 - insetRight);
        double cutBottom = Math.max(bottom, row + insetBottom), cutTop = Math.min(top, row + 1 - insetTop);
        if (cutLeft >= cutRight || cutBottom >= cutTop) return false;
        double atlasWidth = wire.atlasWidth(), atlasHeight = wire.atlasHeight();
        double partWidth = wire.width(part), partHeight = wire.height(part);
        out[0] = (float) (cutLeft - col);
        out[1] = (float) (cutBottom - row);
        out[2] = (float) (cutRight - col);
        out[3] = (float) (cutTop - row);
        out[4] = (float) ((cutLeft - left) / (right - left) * partWidth / atlasWidth);
        out[5] = (float) ((atlasRow + (top - cutTop) / (top - bottom) * partHeight) / atlasHeight);
        out[6] = (float) ((cutRight - left) / (right - left) * partWidth / atlasWidth);
        out[7] = (float) ((atlasRow + (top - cutBottom) / (top - bottom) * partHeight) / atlasHeight);
        return true;
    }
}
