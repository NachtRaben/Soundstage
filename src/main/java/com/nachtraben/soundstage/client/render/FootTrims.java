package com.nachtraben.soundstage.client.render;

// Feet and plinths a floor cabinet stands on, drawn under its casing.
final class FootTrims {
    private FootTrims() {}

    static final int CORNER_GUARD_RGB = 0x16181B;

    static final CabinetTrim TOWER_PLINTH = new CabinetTrim() {
        @Override
        public void emitBase(GeometrySink sink, int light, int overlay) {
            sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) -> {
                Mesh.emitBoxUnits(pose, c, 1.6f, 0.3f, 2.6f, 14.4f, 0.85f, 14.6f, 0x1A1C1F, light, overlay);
                for (float fx : new float[]{2.1f, 13.2f}) {
                    for (float fz : new float[]{3.1f, 13.4f}) {
                        Mesh.emitBoxUnits(pose, c, fx, 0.0f, fz, fx + 0.7f, 0.3f, fz + 0.7f,
                                0x3A3F47, light, overlay);
                    }
                }
            }));
        }
    };

    static final CabinetTrim COMPACT_SUB = new CabinetTrim() {
        @Override
        public void emitBase(GeometrySink sink, int light, int overlay) {
            sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) -> {
                for (float fx : new float[]{2.9f, 12.2f}) {
                    for (float fz : new float[]{2.9f, 12.2f}) {
                        Mesh.emitBoxUnits(pose, c, fx, 0.0f, fz, fx + 0.9f, 0.4f, fz + 0.9f,
                                CORNER_GUARD_RGB, light, overlay);
                    }
                }
            }));
        }
    };

    // The slim sub's foot runs along its back, which sits flat against a wall.
    static final CabinetTrim SLIM_SUB = new CabinetTrim() {
        @Override
        public void emitBase(GeometrySink sink, int light, int overlay) {
            sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) -> {
                Mesh.emitBoxUnits(pose, c, 1.3f, 0.0f, 10.9f, 14.7f, 0.4f, 15.5f,
                        CORNER_GUARD_RGB, light, overlay);
            }));
        }

        @Override
        public float wallOffsetZ(CabinetRenderer.Layout layout) {
            return 0.0f;
        }
    };
}
