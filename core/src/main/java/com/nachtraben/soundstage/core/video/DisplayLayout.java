package com.nachtraben.soundstage.core.video;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

public final class DisplayLayout {

    public static final int MAX_SPAN = 16;

    private final int minCol;
    private final int minRow;
    private final int widthCells;
    private final int heightCells;
    private final int startCol;
    private final int startRow;
    private final Set<Long> localCells;
    private final int anchorCol;
    private final int anchorRow;

    private DisplayLayout(int minCol, int minRow, int widthCells, int heightCells,
                          int startCol, int startRow, Set<Long> localCells) {
        this.minCol = minCol;
        this.minRow = minRow;
        this.widthCells = widthCells;
        this.heightCells = heightCells;
        this.startCol = startCol;
        this.startRow = startRow;
        this.localCells = localCells;
        int col = widthCells, row = heightCells;
        for (long cell : localCells) {
            int c = unpackCol(cell), r = unpackRow(cell);
            if (r < row || (r == row && c < col)) {
                row = r;
                col = c;
            }
        }
        this.anchorCol = col;
        this.anchorRow = row;
    }

    public static long pack(int col, int row) {
        return ((long) col << 32) | (row & 0xFFFFFFFFL);
    }

    public static int unpackCol(long cell) {
        return (int) (cell >> 32);
    }

    public static int unpackRow(long cell) {
        return (int) cell;
    }

    public static DisplayLayout of(Set<Long> cells, long start, int cap) {
        return of(cells, start, cap, false);
    }

    // `cut` says the caller left out screens beyond its search. A wall wider or taller than `cap` is split on a grid of
    // `cap` fixed in the world, so every block of a part finds the same part whichever block it starts from.
    public static DisplayLayout of(Set<Long> cells, long start, int cap, boolean cut) {
        if (!cells.contains(start)) {
            throw new IllegalArgumentException("start must be one of cells");
        }
        Set<Long> members = flood(cells, start, cap, false);
        if (cut || span(members, true) > cap || span(members, false) > cap) members = flood(cells, start, cap, true);
        int minCol = Integer.MAX_VALUE, maxCol = Integer.MIN_VALUE;
        int minRow = Integer.MAX_VALUE, maxRow = Integer.MIN_VALUE;
        for (long cell : members) {
            minCol = Math.min(minCol, unpackCol(cell));
            maxCol = Math.max(maxCol, unpackCol(cell));
            minRow = Math.min(minRow, unpackRow(cell));
            maxRow = Math.max(maxRow, unpackRow(cell));
        }
        Set<Long> localCells = new HashSet<>(members.size());
        for (long cell : members) {
            localCells.add(pack(unpackCol(cell) - minCol, unpackRow(cell) - minRow));
        }
        return new DisplayLayout(minCol, minRow, maxCol - minCol + 1, maxRow - minRow + 1,
                unpackCol(start) - minCol, unpackRow(start) - minRow, localCells);
    }

    private static Set<Long> flood(Set<Long> cells, long start, int cap, boolean tiled) {
        int tileCol = Math.floorDiv(unpackCol(start), cap);
        int tileRow = Math.floorDiv(unpackRow(start), cap);
        Set<Long> visited = new HashSet<>();
        visited.add(start);
        Deque<Long> frontier = new ArrayDeque<>();
        frontier.add(start);
        while (!frontier.isEmpty()) {
            long current = frontier.poll();
            int col = unpackCol(current);
            int row = unpackRow(current);
            long[] neighbours = {
                    pack(col + 1, row), pack(col - 1, row),
                    pack(col, row + 1), pack(col, row - 1),
            };
            for (long neighbour : neighbours) {
                if (visited.contains(neighbour) || !cells.contains(neighbour)) continue;
                if (tiled && (Math.floorDiv(unpackCol(neighbour), cap) != tileCol
                        || Math.floorDiv(unpackRow(neighbour), cap) != tileRow)) {
                    continue;
                }
                visited.add(neighbour);
                frontier.add(neighbour);
            }
        }
        return visited;
    }

    private static int span(Set<Long> members, boolean columns) {
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (long cell : members) {
            int at = columns ? unpackCol(cell) : unpackRow(cell);
            min = Math.min(min, at);
            max = Math.max(max, at);
        }
        return max - min + 1;
    }

    public int minCol() { return minCol; }
    public int minRow() { return minRow; }
    public int widthCells() { return widthCells; }
    public int heightCells() { return heightCells; }

    public int startCol() { return startCol; }

    public int startRow() { return startRow; }

    public boolean contains(int localCol, int localRow) {
        return localCells.contains(pack(localCol, localRow));
    }

    // The lowest row's leftmost screen, not local (0, 0), which may be broken out of the display.
    public int anchorCol() { return anchorCol; }

    public int anchorRow() { return anchorRow; }

    public Rect captionArea(Rect visible) {
        final double edge = 1e-9;
        double x0 = visible.x(), x1 = visible.x() + visible.width();
        double y1 = visible.y() + visible.height();
        int firstCol = (int) Math.floor(x0 + edge), lastCol = (int) Math.ceil(x1 - edge) - 1;
        for (int row = 0; row < y1 - edge; row++) {
            double bestLeft = 0, bestRight = 0;
            int runStart = Integer.MIN_VALUE;
            for (int col = firstCol; col <= lastCol + 1; col++) {
                boolean present = col <= lastCol && contains(col, row);
                if (present && runStart == Integer.MIN_VALUE) runStart = col;
                if (!present && runStart != Integer.MIN_VALUE) {
                    double left = Math.max(x0, runStart), right = Math.min(x1, col);
                    if (right - left > bestRight - bestLeft) {
                        bestLeft = left;
                        bestRight = right;
                    }
                    runStart = Integer.MIN_VALUE;
                }
            }
            if (bestRight > bestLeft) {
                return new Rect(bestLeft, row, bestRight - bestLeft, y1 - row);
            }
        }
        return null;
    }

    public record Rect(double x, double y, double width, double height) {}

    public record Slice(double cellX, double cellY, double cellWidth, double cellHeight,
                        double u0, double v0, double u1, double v1) {

        // Reaching up to margin further on each side, within its cell, with its texture coordinates carried on.
        public Slice widened(double margin) {
            double left = Math.max(0.0, cellX - margin);
            double right = Math.min(1.0, cellX + cellWidth + margin);
            double bottom = Math.max(0.0, cellY - margin);
            double top = Math.min(1.0, cellY + cellHeight + margin);
            double uPer = (u1 - u0) / cellWidth;
            double vPer = (v1 - v0) / cellHeight;
            return new Slice(left, bottom, right - left, top - bottom,
                    u0 + (left - cellX) * uPer, v1 - (top - cellY) * vPer,
                    u0 + (right - cellX) * uPer, v1 - (bottom - cellY) * vPer);
        }
    }

    // Where a picture is drawn on a display, in cells from its bottom-left, written as x, y, width and height: Fit
    // inside the space above a docked soundbar's band, Fill covering that space and cropped by it.
    public static void pictureArea(int videoW, int videoH, int displayW, int displayH, boolean fill, double band,
                                   double[] out) {
        double usable = Math.max(0.25, displayH - band);
        double scale = fill ? Math.max(displayW / (double) videoW, usable / videoH)
                : Math.min(displayW / (double) videoW, usable / videoH);
        out[2] = videoW * scale;
        out[3] = videoH * scale;
        out[0] = (displayW - out[2]) / 2.0;
        out[1] = (usable - out[3]) / 2.0 + band;
    }

    public static Rect pictureArea(int videoW, int videoH, int displayW, int displayH, boolean fill, double band) {
        double[] area = new double[4];
        pictureArea(videoW, videoH, displayW, displayH, fill, band, area);
        return new Rect(area[0], area[1], area[2], area[3]);
    }

    public static Rect fit(int videoW, int videoH, double displayW, double displayH) {
        double scale = Math.min(displayW / videoW, displayH / videoH);
        double width = videoW * scale;
        double height = videoH * scale;
        return new Rect((displayW - width) / 2.0, (displayH - height) / 2.0, width, height);
    }

    // The part of a picture a viewer sees: inside the display, less an inset such as the bezel along its outer edges.
    public static Rect visible(Rect picture, double displayW, double displayH, double inset) {
        return visible(picture, displayW, displayH, inset, inset);
    }

    public static Rect visible(Rect picture, double displayW, double displayH, double inset, double bottomInset) {
        double left = Math.max(picture.x(), inset);
        double bottom = Math.max(picture.y(), bottomInset);
        double right = Math.min(picture.x() + picture.width(), displayW - inset);
        double top = Math.min(picture.y() + picture.height(), displayH - inset);
        return new Rect(left, bottom, right - left, top - bottom);
    }

    public static Rect fill(int videoW, int videoH, double displayW, double displayH) {
        double scale = Math.max(displayW / videoW, displayH / videoH);
        double width = videoW * scale;
        double height = videoH * scale;
        return new Rect((displayW - width) / 2.0, (displayH - height) / 2.0, width, height);
    }

    public static Slice slice(Rect picture, int col, int row) {
        double cellLeft = col;
        double cellRight = col + 1.0;
        double cellBottom = row;
        double cellTop = row + 1.0;

        double overlapLeft = Math.max(cellLeft, picture.x());
        double overlapRight = Math.min(cellRight, picture.x() + picture.width());
        double overlapBottom = Math.max(cellBottom, picture.y());
        double overlapTop = Math.min(cellTop, picture.y() + picture.height());

        if (overlapLeft >= overlapRight || overlapBottom >= overlapTop) {
            return null;
        }

        double u0 = (overlapLeft - picture.x()) / picture.width();
        double u1 = (overlapRight - picture.x()) / picture.width();
        double v0 = (picture.y() + picture.height() - overlapTop) / picture.height();
        double v1 = (picture.y() + picture.height() - overlapBottom) / picture.height();

        return new Slice(overlapLeft - cellLeft, overlapBottom - cellBottom,
                overlapRight - overlapLeft, overlapTop - overlapBottom,
                u0, v0, u1, v1);
    }
}
