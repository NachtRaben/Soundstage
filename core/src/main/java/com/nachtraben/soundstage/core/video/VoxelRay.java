package com.nachtraben.soundstage.core.video;

// Walks the block cells a straight line crosses, in order, the way light would.
public final class VoxelRay {

    @FunctionalInterface
    public interface Cells {
        boolean blocks(int x, int y, int z);
    }

    private VoxelRay() {
    }

    // Whether a cell between the two points blocks the line; the cells holding either end are not asked, since the
    // eye may sit in one and the target is the other.
    public static boolean blocked(double x0, double y0, double z0, double x1, double y1, double z1, Cells cells) {
        int x = floor(x0), y = floor(y0), z = floor(z0);
        int endX = floor(x1), endY = floor(y1), endZ = floor(z1);
        double dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        int stepX = Double.compare(dx, 0), stepY = Double.compare(dy, 0), stepZ = Double.compare(dz, 0);
        double deltaX = stepX == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dx);
        double deltaY = stepY == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dy);
        double deltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dz);
        double maxX = stepX == 0 ? Double.POSITIVE_INFINITY : (stepX > 0 ? x + 1 - x0 : x0 - x) * deltaX;
        double maxY = stepY == 0 ? Double.POSITIVE_INFINITY : (stepY > 0 ? y + 1 - y0 : y0 - y) * deltaY;
        double maxZ = stepZ == 0 ? Double.POSITIVE_INFINITY : (stepZ > 0 ? z + 1 - z0 : z0 - z) * deltaZ;
        int left = Math.abs(endX - x) + Math.abs(endY - y) + Math.abs(endZ - z);
        for (int step = 0; step < left; step++) {
            if (maxX <= maxY && maxX <= maxZ) {
                x += stepX;
                maxX += deltaX;
            } else if (maxY <= maxZ) {
                y += stepY;
                maxY += deltaY;
            } else {
                z += stepZ;
                maxZ += deltaZ;
            }
            if (x == endX && y == endY && z == endZ) return false;
            if (cells.blocks(x, y, z)) return true;
        }
        return false;
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }
}
