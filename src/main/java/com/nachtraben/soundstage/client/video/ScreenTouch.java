package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.block.ScreenBlock;
import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.core.video.DisplayLayout;
import com.nachtraben.soundstage.hive365.client.StationScreenPage;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

// Aim on a station page shows hover, right-click presses a button, and a held right-click drags a list like a finger.
// A punch, or a right-click on nothing the page answers, acts as before. Nothing is sent.
public final class ScreenTouch {
    // Far enough to reach a wall-sized display from across a room, beyond the reach for breaking blocks.
    public static final double RANGE = 24;
    // The picture lies on the screen block's back plane, a sixteenth of a block in from its rear face.
    private static final double PLANE = 1 / 16.0 - 0.5;
    // A page shown this recently still takes the aim: its card is not drawn on every frame the display is in view.
    private static final long SHOWN_NANOS = 500_000_000L;
    // A press whose aim moves less than this, in page px, stays a press; further, it drags the list under it.
    private static final float DRAG_START = 10;

    private static final class Shown {
        StationScreenPage page;
        long seen;
    }

    private static final Map<BlockPos, Shown> SHOWN = new HashMap<>();
    private static StationScreenPage hovered;
    private static float hoverX, hoverY;
    private static BlockPos hoveredAnchor;
    private static double aimX, aimY, aimZ;
    private static StationScreenPage pressed;
    private static String pressedButton;
    private static float downX, downY, dragY;
    private static boolean dragging;

    private ScreenTouch() {
    }

    public static void shown(BlockPos anchor, StationScreenPage page) {
        Shown s = SHOWN.get(anchor);
        if (s == null) {
            s = new Shown();
            SHOWN.put(anchor.immutable(), s);
        }
        s.page = page;
        s.seen = System.nanoTime();
    }

    public static void forget(StationScreenPage page) {
        SHOWN.values().removeIf(s -> s.page == page);
        if (hovered == page) hovered = null;
        if (pressed == page) {
            pressed = null;
            pressedButton = null;
            dragging = false;
        }
    }

    // A right-click: true when it landed on a page's button or on a list that scrolls, and is used up there. The aim
    // counts only where nothing, block or entity, is nearer than the screen's face, as the game itself would see it.
    public static boolean press() {
        if (pressed != null) return true;
        track();
        if (hovered == null) return false;
        String button = hovered.button(hoverX, hoverY);
        if ((button == null && !hovered.scrollable(hoverX, hoverY)) || !clearView()) return false;
        pressed = hovered;
        pressedButton = button;
        downX = hoverX;
        downY = hoverY;
        dragY = hoverY;
        dragging = false;
        if (button != null) pressed.page().press(hoverX, hoverY);
        return true;
    }

    private static boolean clearView() {
        Minecraft mc = Minecraft.getInstance();
        Entity camera = mc.getCameraEntity();
        HitResult crosshair = mc.hitResult;
        if (camera == null || crosshair == null) return false;
        if (crosshair.getType() == HitResult.Type.ENTITY) return false;
        if (crosshair instanceof BlockHitResult block && crosshair.getType() == HitResult.Type.BLOCK) {
            if (!(mc.level.getBlockEntity(block.getBlockPos()) instanceof ScreenBlockEntity screen)) return false;
            DisplayLayout layout = screen.getDisplayLayout();
            Direction facing = screen.getBlockState().getValue(ScreenBlock.FACING);
            return layout != null && ScreenBlockEntity.anchorPosition(block.getBlockPos(), facing, layout)
                    .equals(hoveredAnchor);
        }
        Vec3 eye = camera.getEyePosition(1f);
        Vec3 at = new Vec3(aimX, aimY, aimZ);
        AABB swept = camera.getBoundingBox().expandTowards(at.subtract(eye)).inflate(1);
        EntityHitResult between = ProjectileUtil.getEntityHitResult(camera, eye, at, swept,
                e -> !e.isSpectator() && e.isPickable(), eye.distanceToSqr(at));
        return between == null;
    }

    // Once a frame, after the level is drawn: follows the aim, scrolls a dragged list, and lets go of a press when the
    // use key is up.
    public static void frame() {
        track();
        Minecraft mc = Minecraft.getInstance();
        if (pressed == null) return;
        StationScreenPage was = pressed;
        boolean on = hovered == was;
        if (on && !dragging && Math.abs(hoverY - downY) + Math.abs(hoverX - downX) > DRAG_START
                && was.scrollable(downX, downY)) {
            dragging = true;
            if (pressedButton != null) was.page().leave();
        }
        if (on && dragging && hoverY != dragY) {
            was.page().scrollBy(downX, downY, 0, dragY - hoverY);
            dragY = hoverY;
        }
        if (mc.options.keyUse.isDown()) return;
        String button = pressedButton;
        boolean dragged = dragging;
        pressed = null;
        pressedButton = null;
        dragging = false;
        // Up where it went down: a page that saw the pointer move while held would select the text between.
        if (button != null) was.page().release(downX, downY);
        if (on) was.page().move(hoverX, hoverY);
        // A drag comes to rest on a whole row by itself: the lists snap in the page's styles.
        if (!dragged && button != null) was.pressed(button);
    }

    // Where the camera points on a shown page, as the page's hover.
    private static void track() {
        Minecraft mc = Minecraft.getInstance();
        StationScreenPage at = null;
        float x = 0, y = 0;
        if (!SHOWN.isEmpty() && mc.level != null && mc.player != null && Minecraft.getInstance().screen == null
                && !mc.player.isShiftKeyDown() && mc.getCameraEntity() != null) {
            Entity camera = mc.getCameraEntity();
            HitResult hit = camera.pick(RANGE, 1f, false);
            if (hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK
                    && mc.level.getBlockEntity(block.getBlockPos()) instanceof ScreenBlockEntity screen
                    && screen.getBlockState().getBlock() instanceof ScreenBlock) {
                BlockPos pos = block.getBlockPos();
                Direction facing = screen.getBlockState().getValue(ScreenBlock.FACING);
                DisplayLayout layout = screen.getDisplayLayout();
                Shown s = layout == null ? null
                        : SHOWN.get(ScreenBlockEntity.anchorPosition(pos, facing, layout));
                if (s != null && System.nanoTime() - s.seen < SHOWN_NANOS && s.page.width() > 0) {
                    Vec3 eye = camera.getEyePosition(1f);
                    Vec3 look = camera.getViewVector(1f);
                    int fx = facing.getStepX(), fz = facing.getStepZ();
                    double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5;
                    double along = look.x * fx + look.z * fz;
                    double t = along < -1e-6 ? ((cx + fx * PLANE - eye.x) * fx + (cz + fz * PLANE - eye.z) * fz) / along
                            : -1;
                    if (t > 0) {
                        Direction right = facing.getCounterClockWise();
                        double u = (eye.x + look.x * t - cx) * right.getStepX()
                                + (eye.z + look.z * t - cz) * right.getStepZ()
                                + 0.5;
                        double v = eye.y + look.y * t - cy + 0.5;
                        StationScreenPage page = s.page;
                        DisplayLayout.Rect picture = DisplayLayout.fit(page.width(), page.height(), layout.widthCells(),
                                layout.heightCells());
                        double px = (layout.startCol() + u - picture.x()) / picture.width();
                        double py = 1 - (layout.startRow() + v - picture.y()) / picture.height();
                        if (px >= 0 && px <= 1 && py >= 0 && py <= 1) {
                            at = page;
                            hoveredAnchor = ScreenBlockEntity.anchorPosition(pos, facing, layout);
                            aimX = eye.x + look.x * t;
                            aimY = eye.y + look.y * t;
                            aimZ = eye.z + look.z * t;
                            x = (float) (px * page.width() / page.scale());
                            y = (float) (py * page.height() / page.scale());
                        }
                    }
                }
            }
        }
        if (at != hovered) {
            if (hovered != null && hovered != pressed) hovered.page().leave();
            hovered = at;
            hoverX = Float.NaN;
        }
        if (at != null && (x != hoverX || y != hoverY)) {
            hoverX = x;
            hoverY = y;
            if (at != pressed) at.page().move(x, y);
        }
    }
}
