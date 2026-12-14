package com.nachtraben.soundstage.client.render;

import com.nachtraben.soundstage.block.speaker.SpeakerFinish;

// The stage subwoofer's corner guards on its front and the handles recessed in its sides.
final class StageSubTrim implements CabinetTrim {
    static final StageSubTrim INSTANCE = new StageSubTrim();
    static final CabinetRenderer.SideRectCutout HANDLES =
            new CabinetRenderer.SideRectCutout(8.2f, 8.6f, 1.75f, 2.15f);

    private StageSubTrim() {}

    private static final CabinetRenderer.SideRectCutout[] SIDE_HANDLES = {HANDLES};

    @Override
    public CabinetRenderer.SideRectCutout[] sideHandles() {
        return SIDE_HANDLES;
    }

    @Override
    public void emitParts(CabinetDesign design, SpeakerFinish finish, boolean grille, boolean hasAbove,
                          boolean showBumper, GeometrySink sink, int light, int overlay) {
        CabinetRenderer.Layout l = design.layout();
        boolean clear = finish.isTransparent();
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) -> {
            for (float cx : new float[]{0.0f, 14.8f}) {
                for (float cy : new float[]{0.0f, 14.8f}) {
                    Mesh.emitBoxUnits(pose, c, cx - 0.04f, cy - 0.04f, 1.16f,
                            cx + 1.24f, cy + 1.24f, 2.35f, FootTrims.CORNER_GUARD_RGB, light, overlay);
                }
            }
            CabinetRenderer.renderRecessedHandle(l.x0(), false, HANDLES.cy(), HANDLES.cz(),
                    HANDLES.halfH(), HANDLES.halfZ(), clear, pose, c, light, overlay);
            CabinetRenderer.renderRecessedHandle(l.x1(), true, HANDLES.cy(), HANDLES.cz(),
                    HANDLES.halfH(), HANDLES.halfZ(), clear, pose, c, light, overlay);
        }));
    }
}
