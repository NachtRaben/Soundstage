package com.nachtraben.soundstage.client.render;

import com.nachtraben.soundstage.block.ScreenBlock;
import com.nachtraben.soundstage.client.audio.ClientAudioReceiver;
import com.nachtraben.soundstage.core.video.DisplayLayout;
import com.nachtraben.soundstage.core.video.DisplaySight;
import com.nachtraben.soundstage.core.video.VoxelRay;
import dev.armadeus.armalib.render.Cameras;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

// Whether the camera watches each display the game draws, kept by the display's anchor block. The render thread,
// which is the client's main thread, alone.
public final class ScreenSights {

    // A display not drawn for this long is judged afresh, its rays sent at once, when it is drawn again.
    private static final long FRESH_NANOS = 1_000_000_000L;
    private static final long FORGET_NANOS = 10_000_000_000L;
    private static final long PRUNE_NANOS = 1_000_000_000L;
    // Ray targets sit just in front of the picture, inside the display's own block, which the walk never asks.
    private static final double TARGET_NUDGE = 0.01;
    // Cells the rays may visit in one frame; a check that needs more goes on in the next frame.
    static final int CELLS_PER_FRAME = 4096;

    private static final Map<BlockPos, Sight> SIGHTS = new HashMap<>();
    private static long prunedNanos;
    private static long budgetFrame = Long.MIN_VALUE;
    private static int cellsLeft;
    private static final double[] POINTS = new double[2 * DisplaySight.MOST_RAYS];
    private static final double[] AREA = new double[4];
    private static final double[] PLANE = new double[3];
    private static final BlockPos.MutableBlockPos CELL = new BlockPos.MutableBlockPos();
    private static final VoxelRay.Cells OCCLUDERS = (x, y, z) -> {
        cellsLeft--;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return false;
        CELL.set(x, y, z);
        return hides(level.getBlockState(CELL), level, CELL);
    };

    private static final class Sight {
        final DisplaySight sight = new DisplaySight();
        long drawnNanos;
        int pictureWidth = 16;
        int pictureHeight = 9;
        // A check under way across frames: the next ray to send.
        int nextRay;
    }

    private ScreenSights() {
    }

    // The picture plane's corner at the display's bottom-left, written as x, y and z into `out`.
    static void plane(BlockPos pos, Direction facing, DisplayLayout layout, double[] out) {
        Direction right = facing.getCounterClockWise();
        double face = ScreenBlockEntityRenderer.PICTURE_FACE;
        out[0] = pos.getX() + 0.5 + facing.getStepX() * face - right.getStepX() * (layout.startCol() + 0.5);
        out[1] = pos.getY() - layout.startRow();
        out[2] = pos.getZ() + 0.5 + facing.getStepZ() * face - right.getStepZ() * (layout.startCol() + 0.5);
    }

    // The size of the picture this display last showed, so the rays aim at the picture as it is drawn.
    static void picture(BlockPos anchor, int width, int height) {
        Sight sight = SIGHTS.get(anchor);
        if (sight == null || width <= 0 || height <= 0) return;
        sight.pictureWidth = width;
        sight.pictureHeight = height;
    }

    // Whether this display is being watched: in view, seen from the front and not hidden behind blocks. `inView` is
    // the frustum test already made for it this frame.
    static boolean viewed(BlockPos anchor, BlockPos pos, Direction facing, DisplayLayout layout, boolean inView,
                          boolean fill, double bandCells) {
        long now = System.nanoTime();
        prune(now);
        Sight sight = SIGHTS.get(anchor);
        if (sight == null || now - sight.drawnNanos > FRESH_NANOS) {
            Sight fresh = new Sight();
            if (sight != null) {
                fresh.pictureWidth = sight.pictureWidth;
                fresh.pictureHeight = sight.pictureHeight;
            }
            sight = fresh;
            SIGHTS.put(anchor, sight);
        }
        sight.drawnNanos = now;
        Camera camera = Cameras.main();
        if (camera == null) return inView;
        Vec3 eye = Cameras.position(camera);
        plane(pos, facing, layout, PLANE);
        boolean front = (eye.x - PLANE[0]) * facing.getStepX() + (eye.z - PLANE[2]) * facing.getStepZ() > 0;
        if (!inView || !front) {
            sight.sight.checkDue(false, now);
            sight.nextRay = 0;
            return false;
        }
        DisplayLayout.pictureArea(sight.pictureWidth, sight.pictureHeight, layout.widthCells(), layout.heightCells(),
                fill, bandCells, AREA);
        clipToDisplay(layout, bandCells);
        Direction right = facing.getCounterClockWise();
        if (sight.sight.checkDue(true, now)) sendRays(sight, eye, right, facing, now);
        else sight.nextRay = 0;
        return sight.sight.viewed();
    }

    // Only a full opaque cube hides what is behind it: a ray over a slab, a stair or a daylight sensor in its cell may
    // pass it, so a partial block never counts. A display's own panels are a sixteenth deep and end every ray.
    static boolean hides(BlockState state, BlockGetter level, BlockPos pos) {
        if (state.getBlock() instanceof ScreenBlock) return false;
        //? if >=1.21.11 {
        /*return state.isSolidRender();
        *///?} else {
        return state.isSolidRender(level, pos);
        //?}
    }

    public static void clear() {
        SIGHTS.clear();
    }

    // Fill crops the picture at the display's edges; only the part drawn is aimed at.
    private static void clipToDisplay(DisplayLayout layout, double bandCells) {
        double left = Math.max(0, AREA[0]);
        double bottom = Math.max(bandCells, AREA[1]);
        AREA[2] = Math.min(layout.widthCells(), AREA[0] + AREA[2]) - left;
        AREA[3] = Math.min(layout.heightCells(), AREA[1] + AREA[3]) - bottom;
        AREA[0] = left;
        AREA[1] = bottom;
    }

    // Sends this check's rays within the frame's budget; one clear point ends it visible, all blocked ends it hidden,
    // and a check the budget cuts short goes on from its next ray in the next frame.
    private static void sendRays(Sight sight, Vec3 eye, Direction right, Direction facing, long now) {
        long frame = ClientAudioReceiver.renderFrame();
        if (frame != budgetFrame) {
            budgetFrame = frame;
            cellsLeft = CELLS_PER_FRAME;
        }
        int count = DisplaySight.rayPoints(AREA[2], AREA[3], POINTS);
        while (sight.nextRay < count) {
            if (cellsLeft <= 0) return;
            int i = sight.nextRay;
            double across = AREA[0] + POINTS[2 * i];
            double x = PLANE[0] + right.getStepX() * across + facing.getStepX() * TARGET_NUDGE;
            double y = PLANE[1] + AREA[1] + POINTS[2 * i + 1];
            double z = PLANE[2] + right.getStepZ() * across + facing.getStepZ() * TARGET_NUDGE;
            if (!VoxelRay.blocked(eye.x, eye.y, eye.z, x, y, z, OCCLUDERS)) {
                sight.nextRay = 0;
                sight.sight.checked(false, now);
                return;
            }
            sight.nextRay++;
        }
        sight.nextRay = 0;
        sight.sight.checked(true, now);
    }

    private static void prune(long now) {
        if (now - prunedNanos < PRUNE_NANOS) return;
        prunedNanos = now;
        SIGHTS.values().removeIf(sight -> now - sight.drawnNanos > FORGET_NANOS);
    }
}
