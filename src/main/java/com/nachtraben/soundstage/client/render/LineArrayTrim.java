package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nachtraben.soundstage.block.speaker.LineArrayHang;
import org.joml.Vector3f;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.block.speaker.SpeakerMount;

final class LineArrayTrim implements CabinetTrim {
    private static final int STEEL_RGB = 0x24282E;
    private static final int PIN_RGB = 0x8A939E;
    private static final int BUMPER_RGB = 0x1E2228;
    private static final int SOCKET_RGB = 0x14161A;
    private static final float[] RAIL_Z = {3.45f, 11.45f};
    private static final float RAIL_DEPTH = 1.1f;

    private static final float GRILLE_INSET = 0.55f;
    private static final float GRILLE_RIM = 0.2f;
    private static final float GRILLE_TILE_PX = 4.0f;

    static final LineArrayTrim INSTANCE = new LineArrayTrim();

    private LineArrayTrim() {}

    // A perforated steel sheet over the whole face, tinted by the finish's grille block; one tile of holes per 4 px.
    static void renderGrilleFace(CabinetRenderer.Layout l, int tint, PoseStack.Pose pose, VertexConsumer c,
                                 int light, int overlay) {
        float x0 = l.x0() + GRILLE_INSET + GRILLE_RIM, x1 = l.x1() - GRILLE_INSET - GRILLE_RIM;
        float y0 = l.y0() + GRILLE_INSET + GRILLE_RIM, y1 = l.y1() - GRILLE_INSET - GRILLE_RIM;
        float z = CabinetRenderer.at(l.grilleFrontZ());
        Vector3f n = pose.transformNormal(0f, 0f, -1f, new Vector3f());
        for (float tx = x0; tx < x1 - 1e-3f; tx += GRILLE_TILE_PX) {
            float tx1 = Math.min(x1, tx + GRILLE_TILE_PX);
            float u1 = (tx1 - tx) / GRILLE_TILE_PX;
            for (float ty = y0; ty < y1 - 1e-3f; ty += GRILLE_TILE_PX) {
                float ty1 = Math.min(y1, ty + GRILLE_TILE_PX);
                float v1 = (ty1 - ty) / GRILLE_TILE_PX;
                float ax = CabinetRenderer.at(tx), bx = CabinetRenderer.at(tx1);
                float ay = CabinetRenderer.at(ty), by = CabinetRenderer.at(ty1);
                Mesh.addTintedVertex(c, pose, ax, ay, z, 0f, 0f, tint, 255, n.x(), n.y(), n.z(), light, overlay);
                Mesh.addTintedVertex(c, pose, ax, by, z, 0f, v1, tint, 255, n.x(), n.y(), n.z(), light, overlay);
                Mesh.addTintedVertex(c, pose, bx, by, z, u1, v1, tint, 255, n.x(), n.y(), n.z(), light, overlay);
                Mesh.addTintedVertex(c, pose, bx, ay, z, u1, 0f, tint, 255, n.x(), n.y(), n.z(), light, overlay);
            }
        }
    }

    // The sheet's folded edge, from its face back to the cabinet's front.
    static void renderGrilleRim(CabinetRenderer.Layout l, int tint, PoseStack.Pose pose, VertexConsumer c,
                                int light, int overlay) {
        float x0 = l.x0() + GRILLE_INSET, x1 = l.x1() - GRILLE_INSET;
        float y0 = l.y0() + GRILLE_INSET, y1 = l.y1() - GRILLE_INSET;
        float z0 = l.grilleFrontZ(), z1 = l.z0();
        int rgb = ((tint >> 1) & 0x7F7F7F) + 0x0A0A0A;
        Mesh.emitBoxUnits(pose, c, x0, y0, z0, x1, y0 + GRILLE_RIM, z1, rgb, light, overlay);
        Mesh.emitBoxUnits(pose, c, x0, y1 - GRILLE_RIM, z0, x1, y1, z1, rgb, light, overlay);
        Mesh.emitBoxUnits(pose, c, x0, y0 + GRILLE_RIM, z0, x0 + GRILLE_RIM, y1 - GRILLE_RIM, z1, rgb, light, overlay);
        Mesh.emitBoxUnits(pose, c, x1 - GRILLE_RIM, y0 + GRILLE_RIM, z0, x1, y1 - GRILLE_RIM, z1, rgb, light, overlay);
    }

    static void renderLineArrayRigging(boolean hasAbove, boolean showBumper, PoseStack.Pose pose,
                                       VertexConsumer c, int light, int overlay) {
        float y0 = LineArrayHang.ELEMENT_BOTTOM_PX;
        float y1 = LineArrayHang.ELEMENT_TOP_PX;
        // The element above's bottom edge in this element's frame, before the joint turns it.
        float above = LineArrayHang.SLOT_PX + y0;

        for (boolean left : new boolean[]{true, false}) {
            float railX0 = left ? -0.04f : 15.32f;
            float railX1 = left ? 0.68f : 16.04f;
            float pinX0 = left ? -0.12f : 15.96f;
            float pinX1 = left ? 0.04f : 16.12f;
            float plateX0 = left ? -0.42f : 16.08f;
            float plateX1 = left ? -0.08f : 16.42f;
            float boltX0 = left ? -0.58f : 16.38f;
            float boltX1 = left ? -0.38f : 16.58f;
            for (float rz : RAIL_Z) {
                // Rails stay inside the box's height, so neighbours' rails never share a face as the rear closes.
                Mesh.emitBoxUnits(pose, c, railX0, y0 + 0.15f, rz, railX1, y1 - 0.15f, rz + RAIL_DEPTH,
                        STEEL_RGB, light, overlay);
                for (float py : new float[]{y0 + 0.55f, y1 - 0.55f}) {
                    Mesh.emitBoxUnits(pose, c, pinX0, py - 0.22f, rz + 0.35f, pinX1, py + 0.22f, rz + 0.75f,
                            PIN_RGB, light, overlay);
                }
                if (hasAbove) {
                    // The link to the element above, drawn by the lower element alone and pinned into both.
                    Mesh.emitBoxUnits(pose, c, plateX0, y1 - 1.1f, rz - 0.15f, plateX1, above + 1.1f,
                            rz + RAIL_DEPTH + 0.15f, STEEL_RGB, light, overlay);
                    for (float py : new float[]{y1 - 0.55f, above + 0.55f}) {
                        Mesh.emitBoxUnits(pose, c, boltX0, py - 0.25f, rz + 0.3f, boltX1, py + 0.25f, rz + 0.8f,
                                PIN_RGB, light, overlay);
                    }
                }
            }
        }

        if (showBumper) {
            Mesh.emitBoxUnits(pose, c, 6.85f, y1 + 0.04f, 2.90f, 9.15f, y1 + 1.15f, 13.30f, BUMPER_RGB, light, overlay);
            for (float rz : RAIL_Z) {
                Mesh.emitBoxUnits(pose, c, 0.0f, y1 + 0.10f, rz, 16.0f, y1 + 0.85f, rz + RAIL_DEPTH,
                        STEEL_RGB, light, overlay);
            }
            for (float sz : new float[]{4.15f, 11.85f}) {
                Mesh.emitBoxUnits(pose, c, 7.35f, y1 + 1.15f, sz - 0.55f, 8.65f, y1 + 1.78f, sz + 0.55f,
                        PIN_RGB, light, overlay);
                Mesh.emitBoxUnits(pose, c, 7.65f, y1 + 1.32f, sz - 0.24f, 8.35f, y1 + 1.66f, sz + 0.24f,
                        SOCKET_RGB, light, overlay);
            }
        }
    }

    // A wall plate and pitch pivot are placed by the whole block, not its one element.
    private static final CabinetRenderer.Layout MOUNT_LAYOUT = new CabinetRenderer.Layout(0.0f,
            LineArrayHang.BOX_BOTTOM_PX, LineArrayHang.BOX_FRONT_PX, 16.0f, LineArrayHang.BOX_TOP_PX,
            LineArrayHang.BOX_BACK_PX, 0.5f, 0.85f, 0.55f);

    @Override
    public boolean casingGrille() {
        return false;
    }

    @Override
    public void emitParts(CabinetDesign design, SpeakerFinish finish, boolean grille, boolean hasAbove,
                          boolean showBumper, GeometrySink sink, int light, int overlay) {
        CabinetRenderer.Layout l = design.layout();
        int rawTint = finish.grilleBlock().defaultMapColor().col;
        int tint = rawTint == 0 ? 0x4C4C4C : rawTint;
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) -> {
            LineArrayTrim.renderLineArrayRigging(hasAbove, showBumper, pose, c, light, overlay);
            if (grille) LineArrayTrim.renderGrilleRim(l, tint, pose, c, light, overlay);
        }));
        if (grille) {
            sink.emit(AtlasSprites.CUTOUT, AtlasSprites.perforated((pose, c) ->
                    LineArrayTrim.renderGrilleFace(l, tint, pose, c, light, overlay)));
        }
    }

    @Override
    public int elementsPerBlock() {
        return LineArrayHang.ELEMENTS;
    }

    @Override
    public CabinetRenderer.Layout mountLayout(CabinetRenderer.Layout layout) {
        return MOUNT_LAYOUT;
    }

    @Override
    public float mountOffsetY(SpeakerMount mount, CabinetRenderer.Layout layout) {
        return 0.0f;
    }

    @Override
    public float wallOffsetZ(CabinetRenderer.Layout layout) {
        return 0.4f;
    }

    @Override
    public void emitMountBase(CabinetDesign design, SpeakerMount mount, PoseStack.Pose pose, VertexConsumer c,
                              int light, int overlay) {
        if (mount != SpeakerMount.CEILING) {
            SpeakerMounts.emitBracket(design, mount, pose, c, light, overlay);
            return;
        }
        for (float bx : new float[]{4.0f, 12.0f}) {
            Mesh.emitBoxUnits(pose, c, bx - 1.4f, 15.62f, 3.4f, bx + 1.4f, 16.0f, 12.6f,
                    SpeakerMounts.BRACKET_BASE_RGB, light, overlay);
        }
    }
}
