package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.block.speaker.SpeakerMount;

// What a cabinet adds to the plain box, or draws in its place, and how it hangs on its mounts. Every method has the
// plain cabinet's answer, so a trim states only where it differs.
interface CabinetTrim {
    CabinetTrim PLAIN = new CabinetTrim() {};

    // The static bake: the plain casing with this trim's parts in place, unless the trim draws a body of its own.
    default void renderStatic(CabinetDesign design, SpeakerFinish finish, boolean grille, boolean hasAbove,
                              boolean showBumper, PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        CabinetBody.renderStatic(design, finish, grille, hasAbove, showBumper, poseStack, sink, light, overlay);
    }

    // Parts under the casing, emitted before it.
    default void emitBase(GeometrySink sink, int light, int overlay) {}

    // Whether the casing draws its cloth grille; a trim with a grille of its own draws it among its parts.
    default boolean casingGrille() {
        return true;
    }

    // Parts on the casing, emitted after its rear hardware.
    default void emitParts(CabinetDesign design, SpeakerFinish finish, boolean grille, boolean hasAbove,
                           boolean showBumper, GeometrySink sink, int light, int overlay) {}

    // Parts on the baffle, drawn only where the baffle shows.
    default void emitBaffleParts(CabinetDesign design, GeometrySink sink, int light, int overlay) {}

    // Whether a clear casing shows the drivers' open backs.
    default boolean showsDriverInterior() {
        return true;
    }

    // Whether the cabinet's drivers and radiators are drawn at all.
    default boolean showsMovingParts() {
        return true;
    }

    // Whether the trim has moving parts of its own, which renderMovingParts draws.
    default boolean movesOwnParts() {
        return false;
    }

    // Moving parts of the trim's own, beyond the design's drivers and side radiator, at their drawn excursion.
    default void renderMovingParts(float excursion, PoseStack poseStack, GeometrySink sink, int light, int overlay) {}

    // A cone of the trim's own: its diameter as a driver's flange, in pixels; 0 where it has none.
    default float ownConePx() {
        return 0f;
    }

    // The trim's own radiators' moving area together, in square pixels; 0 where it has none.
    default float ownRadiatorAreaPx() {
        return 0f;
    }

    // Pixels per unit of the trim's own moving part, whose drawn limit is WooferKinematics.MAX_TRAVEL units.
    default float ownUnitPx() {
        return 0f;
    }

    // Parts drawn every frame outside any bake.
    default void renderLive(boolean playing, GeometrySink sink, int overlay) {}

    // The see-through shell a glass finish shows.
    default CabinetRenderer.ClearShell clearShell(CabinetDesign design) {
        return design;
    }

    default CabinetRenderer.SideRectCutout[] sideHandles() {
        return null;
    }

    // The trim of the mirrored design.
    default CabinetTrim mirrored() {
        return this;
    }

    default int elementsPerBlock() {
        return 1;
    }

    // The extent a wall plate and a pitch pivot are placed by.
    default CabinetRenderer.Layout mountLayout(CabinetRenderer.Layout layout) {
        return layout;
    }

    // Whether the cabinet stands on a base of its own, which stays put while the cabinet tilts.
    default boolean anchoredBase() {
        return false;
    }

    // How far the cabinet is raised on a wall or ceiling mount.
    default float mountOffsetY(SpeakerMount mount, CabinetRenderer.Layout layout) {
        if (mount == SpeakerMount.WALL) {
            return 8.0f - (layout.y0() + layout.y1()) * 0.5f;
        }
        return Math.max(0f, Math.min(14.5f - layout.y1(), 15.2f - layout.y1()));
    }

    // How far the cabinet stands out from a wall.
    default float wallOffsetZ(CabinetRenderer.Layout layout) {
        if (layout.y1() - layout.y0() <= 4.5f) return 1.4f;
        return -1.2f;
    }

    default boolean hasMountBase() {
        return true;
    }

    // The fixed part of the mount, baked once per design and mount.
    default void emitMountBase(CabinetDesign design, SpeakerMount mount, PoseStack.Pose pose, VertexConsumer c,
                               int light, int overlay) {
        SpeakerMounts.emitBracket(design, mount, pose, c, light, overlay);
    }

    // Moves the pose from the mount's fixed part to the cabinet, turned and tilted about the mount's pivot.
    default void applyPivot(CabinetDesign design, SpeakerMount mount, float pitch, float yawOffset,
                            PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        SpeakerMounts.applyBracketPivot(design, mount, pitch, yawOffset, poseStack);
    }
}
