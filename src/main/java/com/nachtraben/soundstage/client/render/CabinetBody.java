package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.client.audio.ClientSpeaker;
import com.nachtraben.soundstage.client.render.CabinetDesign.RearHardware;

// The plain cabinet's two bakes: its casing and hardware at rest, with the trim's parts in place, and its drivers.
final class CabinetBody {
    private CabinetBody() {}

    static void renderStatic(CabinetDesign design, SpeakerFinish finish, boolean grille, boolean hasAbove,
                             boolean showBumper, PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        CabinetRenderer.Layout l = design.layout();
        CabinetTrim trim = design.trim();
        boolean clear = finish.isTransparent();

        trim.emitBase(sink, light, overlay);

        CabinetRenderer.render(l, finish, grille && trim.casingGrille(), design.holes(), design.wallCutouts(),
                poseStack, sink, light, overlay);

        if ((design.internalBaffles() != null && design.internalBaffles().length > 0) || design.rear() != null) {
            RearHardware rear = design.rear();
            CabinetRenderer.InternalBaffle[] baffles = design.internalBaffles();
            sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) -> {
                if (baffles != null && baffles.length > 0) {
                    CabinetRenderer.renderInternalBaffles(baffles, l, clear, pose, c, light, overlay);
                }
                if (rear != null) {
                    CabinetRenderer.renderRearHardware(l.z1(), rear.ports(), rear.cupX(), rear.cupY(),
                            rear.plateKind(), clear, pose, c, light, overlay);
                }
            }));
        }

        if (design.statusLed()) {
            float ledZ = (grille ? l.grilleFrontZ() : l.z0()) - 0.04f;
            float cx = (l.x0() + l.x1()) * 0.5f;
            sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) ->
                    Mesh.emitBoxUnits(pose, c, cx - 0.9f, 0.12f, ledZ, cx + 0.9f, 0.30f, ledZ + 0.06f,
                            0x6CE8FF, RenderLight.FULL_BRIGHT, overlay)));
        }

        trim.emitParts(design, finish, grille, hasAbove, showBumper, sink, light, overlay);

        CabinetRenderer.SideCutout pr = design.sideRadiator();
        if (pr != null) {
            float wallX = pr.rightSide() ? l.x1() : l.x0();
            CabinetRenderer.renderFlushPassiveRadiatorStatic(wallX, pr.rightSide(), pr.cy(), pr.cz(),
                    pr.radius(), clear, poseStack, sink, light, overlay);
        }

        boolean driverInterior = clear && trim.showsDriverInterior();
        VenueCabinetTrim.renderRearDriverStatic(design, driverInterior, poseStack, sink, light, overlay);

        if (!clear && grille) {
            return;
        }
        float baffleZ = l.baffleZ();
        trim.emitBaffleParts(design, sink, light, overlay);
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) -> {
            for (DriverRenderer.Driver driver : design.drivers()) {
                if (driver.isStaticFace()) {
                    DriverRenderer.tweeter(driver, baffleZ, clear, pose, c, light, overlay);
                }
            }
        }));
        for (DriverRenderer.Driver driver : design.drivers()) {
            if (driver.isMoving() || driver.isStillCone()) {
                WooferRenderer.renderFrontStatic(driver.wooferStyle(), driver.size(), driver.x(), driver.y(),
                        baffleZ, driverInterior, poseStack, sink, light, overlay);
            }
            if (driver.isStillCone()) {
                WooferRenderer.renderFrontDynamic(driver.wooferStyle(), 0f, driver.size(), driver.x(), driver.y(),
                        baffleZ, driverInterior, poseStack, sink, light, overlay);
            }
        }
        VenueCabinetTrim.renderThroatDriverStatic(design, driverInterior, poseStack, sink, light, overlay);
    }

    // Each moving part at its own drawn excursion: travel holds the speaker's travels (ClientSpeaker's MOTION_
    // order), or is null for every part at rest.
    static void renderDrivers(CabinetDesign design, CabinetMotion motion, float[] travel, boolean interior,
                              boolean showFrontDrivers, PoseStack poseStack, GeometrySink sink, int light,
                              int overlay) {
        float front = travel == null ? 0f : travel[ClientSpeaker.MOTION_FRONT];
        float rear = travel == null ? 0f : travel[ClientSpeaker.MOTION_REAR];
        float radiator = travel == null ? 0f : travel[ClientSpeaker.MOTION_RADIATOR];
        if (showFrontDrivers) {
            float baffleZ = design.layout().baffleZ();
            DriverRenderer.Driver[] drivers = design.drivers();
            for (int i = 0; i < drivers.length; i++) {
                DriverRenderer.Driver driver = drivers[i];
                if (driver.isMoving()) {
                    float excursion = travel == null ? 0f : CabinetMotion.drawn(front, motion.front[i]);
                    WooferRenderer.renderFrontDynamic(driver.wooferStyle(), excursion, driver.size(), driver.x(),
                            driver.y(), baffleZ, interior, poseStack, sink, light, overlay);
                }
            }
            float throat = travel == null ? 0f : CabinetMotion.drawn(front, motion.throat);
            VenueCabinetTrim.renderThroatDriverDynamic(design, throat, interior, poseStack, sink, light, overlay);
        }
        float back = travel == null ? 0f : CabinetMotion.drawn(rear, motion.rear);
        VenueCabinetTrim.renderRearDriverDynamic(design, back, interior, poseStack, sink, light, overlay);
        CabinetRenderer.SideCutout pr = design.sideRadiator();
        if (pr != null) {
            float wallX = pr.rightSide() ? design.layout().x1() : design.layout().x0();
            float side = travel == null ? 0f : CabinetMotion.drawn(radiator, motion.sideRadiator);
            CabinetRenderer.renderFlushPassiveRadiatorDynamic(wallX, pr.rightSide(), pr.cy(), pr.cz(),
                    pr.radius(), side, interior, poseStack, sink, light, overlay);
        }
        float own = 0f;
        if (travel != null) own = CabinetMotion.drawn(motion.trimRadiates ? radiator : front, motion.trim);
        design.trim().renderMovingParts(own, poseStack, sink, light, overlay);
    }
}
