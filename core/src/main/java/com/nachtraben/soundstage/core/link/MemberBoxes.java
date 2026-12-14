package com.nachtraben.soundstage.core.link;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

// Where a receiver's members stand, as boxes of whole blocks: one around them all, or for a chain longer than a bucket,
// one per bucket they stand in, so a long chain is not judged by the empty space around it. Rebuilt only on a change.
public final class MemberBoxes {
    public static final int BUCKET_BLOCKS = 64;
    private static final int SIDES = 6;

    private int[] xs = new int[8];
    private int[] ys = new int[8];
    private int[] zs = new int[8];
    private int points;
    private int[] boxes = new int[SIDES];
    private int count;
    private final int[] whole = new int[SIDES];

    public void clear() {
        points = 0;
        count = 0;
    }

    public void add(int x, int y, int z) {
        if (points == xs.length) {
            xs = Arrays.copyOf(xs, points * 2);
            ys = Arrays.copyOf(ys, points * 2);
            zs = Arrays.copyOf(zs, points * 2);
        }
        xs[points] = x;
        ys[points] = y;
        zs[points] = z;
        points++;
    }

    public void finish() {
        count = 0;
        if (points == 0) return;
        open(whole, 0);
        for (int i = 0; i < points; i++) extend(whole, 0, xs[i], ys[i], zs[i]);
        if (whole[3] - whole[0] < BUCKET_BLOCKS && whole[4] - whole[1] < BUCKET_BLOCKS
                && whole[5] - whole[2] < BUCKET_BLOCKS) {
            System.arraycopy(whole, 0, boxes, 0, SIDES);
            count = 1;
            return;
        }
        Map<Long, Integer> buckets = new HashMap<>();
        for (int i = 0; i < points; i++) {
            long cell = cell(xs[i], ys[i], zs[i]);
            Integer at = buckets.get(cell);
            if (at == null) {
                at = count++;
                buckets.put(cell, at);
                if (boxes.length < count * SIDES) boxes = Arrays.copyOf(boxes, count * SIDES * 2);
                open(boxes, at * SIDES);
            }
            extend(boxes, at * SIDES, xs[i], ys[i], zs[i]);
        }
    }

    public int boxes() {
        return count;
    }

    // Whether a point is within radius blocks of any member's block; one distance when they all share one box.
    public boolean within(double x, double y, double z, double radius) {
        if (count == 0) return false;
        double reach = radius * radius;
        if (count > 1 && distanceSq(whole, 0, x, y, z) > reach) return false;
        for (int b = 0; b < count; b++) {
            if (distanceSq(boxes, b * SIDES, x, y, z) <= reach) return true;
        }
        return false;
    }

    // The squared distance from a point to the nearest box; infinite with no members.
    public double distanceSq(double x, double y, double z) {
        double best = Double.POSITIVE_INFINITY;
        for (int b = 0; b < count; b++) best = Math.min(best, distanceSq(boxes, b * SIDES, x, y, z));
        return best;
    }

    private static long cell(int x, int y, int z) {
        long cx = Math.floorDiv(x, BUCKET_BLOCKS) & 0x1FFFFFL;
        long cy = Math.floorDiv(y, BUCKET_BLOCKS) & 0x1FFFFFL;
        long cz = Math.floorDiv(z, BUCKET_BLOCKS) & 0x1FFFFFL;
        return cx << 42 | cy << 21 | cz;
    }

    private static void open(int[] box, int at) {
        box[at] = Integer.MAX_VALUE;
        box[at + 1] = Integer.MAX_VALUE;
        box[at + 2] = Integer.MAX_VALUE;
        box[at + 3] = Integer.MIN_VALUE;
        box[at + 4] = Integer.MIN_VALUE;
        box[at + 5] = Integer.MIN_VALUE;
    }

    private static void extend(int[] box, int at, int x, int y, int z) {
        box[at] = Math.min(box[at], x);
        box[at + 1] = Math.min(box[at + 1], y);
        box[at + 2] = Math.min(box[at + 2], z);
        box[at + 3] = Math.max(box[at + 3], x);
        box[at + 4] = Math.max(box[at + 4], y);
        box[at + 5] = Math.max(box[at + 5], z);
    }

    // A block at x fills x to x + 1.
    private static double distanceSq(int[] box, int at, double x, double y, double z) {
        double dx = gap(x, box[at], box[at + 3] + 1.0);
        double dy = gap(y, box[at + 1], box[at + 4] + 1.0);
        double dz = gap(z, box[at + 2], box[at + 5] + 1.0);
        return dx * dx + dy * dy + dz * dz;
    }

    private static double gap(double v, double min, double max) {
        return v < min ? min - v : v > max ? v - max : 0.0;
    }
}
