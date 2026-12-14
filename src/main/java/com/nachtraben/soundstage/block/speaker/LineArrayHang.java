package com.nachtraben.soundstage.block.speaker;

public final class LineArrayHang {
    public static final int MAX_HANG = 4;
    // Each block holds this many elements, stacked and hinged to each other like the blocks themselves.
    public static final int ELEMENTS = 2;
    public static final float SLOT_PX = 16.0f / ELEMENTS;
    private static final float[] STEP_DEGREES = {5.0f, 6.0f, 7.0f};

    // A seam at each joint leaves room for the rear link to close: depth x sin(step) for the largest element step.
    public static final float SEAM_PX = 1.6f / ELEMENTS;
    // One element in its own frame: the top slot of a block, with half a seam above and below it.
    public static final float ELEMENT_BOTTOM_PX = 16.0f - SLOT_PX + SEAM_PX / 2.0f;
    public static final float ELEMENT_TOP_PX = 16.0f - SEAM_PX / 2.0f;
    public static final float BOX_FRONT_PX = 2.6f;
    public static final float BOX_BACK_PX = 13.6f;
    // The whole block at zero splay, all its elements together.
    public static final float BOX_BOTTOM_PX = SEAM_PX / 2.0f;
    public static final float BOX_TOP_PX = ELEMENT_TOP_PX;
    // Each element hangs from the one above on a hinge at their front faces, at the bottom of the upper one's slot.
    public static final float HINGE_Y_PX = 16.0f - SLOT_PX;
    public static final float HINGE_Z_PX = BOX_FRONT_PX;
    // The bumper on the top element stands this far above it.
    public static final float BUMPER_RISE_PX = 1.78f;

    private LineArrayHang() {}

    public static float stepDegrees(int index) {
        if (index <= 0) return 0.0f;
        return -STEP_DEGREES[Math.min(index, STEP_DEGREES.length) - 1];
    }

    // The mean lean of box `index`'s elements: the direction the whole face sends its sound.
    public static float sectionAimDegrees(int index) {
        int first = Math.max(0, Math.min(MAX_HANG - 1, index)) * ELEMENTS;
        float sum = 0.0f;
        for (int e = first; e < first + ELEMENTS; e++) sum += elementSplayDegrees(e);
        return sum / ELEMENTS;
    }

    // A box's step is shared by the joints of its elements: the one above it and those inside it.
    public static float elementStepDegrees(int element) {
        if (element <= 0) return 0.0f;
        return stepDegrees(element / ELEMENTS) / ELEMENTS;
    }

    public static float elementSplayDegrees(int element) {
        float splay = 0.0f;
        for (int e = 1; e <= element; e++) splay += elementStepDegrees(e);
        return splay;
    }

    // Where box `index` sits in the top box's frame, as (y, z) in blocks; `splayScale` 0 is a straight hang.
    public static double[] offset(int index, float splayScale) {
        return toTop(index, 0.0, 0.0, splayScale);
    }

    // A point (y, z) of box `index`'s top element, in blocks from its block's corner, seen in the top box's frame.
    public static double[] toTop(int index, double y, double z, float splayScale) {
        return elementToTop(Math.max(0, index) * ELEMENTS, y, z, splayScale);
    }

    // A point (y, z) of element `element` in its own frame, seen in the top box's frame.
    public static double[] elementToTop(int element, double y, double z, float splayScale) {
        double[] at = {y, z};
        for (int e = Math.max(0, element); e >= 1; e--) at = joint(e, at[0], at[1], splayScale);
        return at;
    }

    // An element's place in the top box's frame, in the block-centre frame the renderer draws in: a move, then a turn.
    public record Pose(float dy, float dz, float degrees) {}

    private static final Pose[] POSES = buildPoses();

    private static Pose[] buildPoses() {
        Pose[] poses = new Pose[MAX_HANG * ELEMENTS];
        for (int e = 0; e < poses.length; e++) {
            double[] origin = elementToTop(e, 0.0, 0.0, 1.0f);
            double angle = Math.toRadians(elementSplayDegrees(e));
            double cos = Math.cos(angle), sin = Math.sin(angle);
            double dy = origin[0] + 0.5 * cos - 0.5 * sin - 0.5;
            double dz = origin[1] + 0.5 * sin + 0.5 * cos - 0.5;
            poses[e] = new Pose((float) dy, (float) dz, elementSplayDegrees(e));
        }
        return poses;
    }

    public static Pose pose(int element) {
        return POSES[Math.max(0, Math.min(POSES.length - 1, element))];
    }

    // How far any part of box `index` (its bumper too, when it is the top) can be from the top box's centre.
    public static double reachBlocks(int index) {
        double reach = 0.0;
        int first = Math.max(0, Math.min(MAX_HANG - 1, index)) * ELEMENTS;
        for (int e = first; e < first + ELEMENTS; e++) {
            double top = ELEMENT_TOP_PX / 16.0 + (e == 0 ? BUMPER_RISE_PX / 16.0 : 0.0);
            for (double y : new double[]{ELEMENT_BOTTOM_PX / 16.0, top}) {
                for (double z : new double[]{0.0, 1.0}) {
                    for (double x : new double[]{-0.5, 0.5}) {
                        double[] at = elementToTop(e, y, z, 1.0f);
                        reach = Math.max(reach, Math.sqrt(x * x + (at[0] - 0.5) * (at[0] - 0.5)
                                + (at[1] - 0.5) * (at[1] - 0.5)));
                    }
                }
            }
        }
        return reach;
    }

    // One joint: a point (y, z) of an element, seen from the element above, turned about their shared hinge.
    static double[] joint(int element, double y, double z, float splayScale) {
        double hy = HINGE_Y_PX / 16.0;
        double hz = HINGE_Z_PX / 16.0;
        double vy = y - SLOT_PX / 16.0 - hy;
        double vz = z - hz;
        double angle = Math.toRadians(elementStepDegrees(element) * splayScale);
        return new double[]{hy + vy * Math.cos(angle) - vz * Math.sin(angle),
                hz + vy * Math.sin(angle) + vz * Math.cos(angle)};
    }
}
