package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nachtraben.soundstage.block.speaker.BlockRun;
import com.nachtraben.soundstage.block.speaker.LineArrayHang;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.block.speaker.SpeakerMount;
import com.nachtraben.soundstage.core.SpeakerGeometry;
import net.minecraft.util.Mth;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;

record CabinetDesign(CabinetRenderer.Layout layout, DriverRenderer.Driver[] drivers,
                    RearHardware rear, CabinetTrim trim, boolean statusLed,
                    boolean wideBracket, CabinetRenderer.SideCutout sideRadiator,
                    CabinetRenderer.InternalBaffle[] internalBaffles,
                    DriverRenderer.Driver rearDriver, RecessedDriver throatDriver,
                    CabinetRenderer.WallCutouts wallCutouts)
        implements CabinetRenderer.ClearShell {
    // A driver inside the cabinet, its flange on the board at z, firing toward the back when facesBack.
    record RecessedDriver(DriverRenderer.Driver driver, float z, boolean facesBack) {}

    CabinetDesign(CabinetRenderer.Layout layout, DriverRenderer.Driver[] drivers, RearHardware rear, CabinetTrim trim,
                  boolean statusLed, boolean wideBracket, CabinetRenderer.SideCutout sideRadiator,
                  CabinetRenderer.InternalBaffle[] internalBaffles,
                  DriverRenderer.Driver rearDriver, RecessedDriver throatDriver) {
        this(layout, drivers, rear, trim, statusLed, wideBracket, sideRadiator, internalBaffles,
                rearDriver, throatDriver,
                new CabinetRenderer.WallCutouts(rear == null ? null : rear.ports(), sideRadiator,
                        trim.sideHandles(), rearHoleFor(rearDriver)));
    }

    CabinetDesign(CabinetRenderer.Layout layout, DriverRenderer.Driver[] drivers, RearHardware rear, CabinetTrim trim,
                  boolean statusLed, boolean wideBracket, CabinetRenderer.SideCutout sideRadiator,
                  CabinetRenderer.InternalBaffle[] internalBaffles) {
        this(layout, drivers, rear, trim, statusLed, wideBracket, sideRadiator, internalBaffles, null, null);
    }

    CabinetDesign(CabinetRenderer.Layout layout, DriverRenderer.Driver[] drivers, RearHardware rear,
                  CabinetRenderer.InternalBaffle... internalBaffles) {
        this(layout, drivers, rear, CabinetTrim.PLAIN, false, false, null, internalBaffles);
    }

    // Every design is a constant or kept per width, so identity is equality; hashing every field per lookup was slow.
    @Override
    public boolean equals(Object other) {
        return this == other;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }

    CabinetRenderer.ClearShell clearShell() {
        return trim.clearShell(this);
    }

    // Whether anything that moves shows from the front: a driver, or a part of the trim's own.
    boolean movesAtFront() {
        for (DriverRenderer.Driver d : drivers) {
            if (d.isMoving()) return true;
        }
        return trim.movesOwnParts();
    }

    private static CabinetRenderer.Hole rearHoleFor(DriverRenderer.Driver rearDriver) {
        if (rearDriver == null) return null;
        float r = WooferRenderer.openingHalfUnits(rearDriver.size());
        return CabinetRenderer.Hole.circle(rearDriver.x(), rearDriver.y(), r, r);
    }

    @Override
    public void panes(PoseStack.Pose pose, VertexConsumer c, int rgb, int alpha, int light, int overlay) {
        CabinetRenderer.clearPanes(pose, c, layout, wallCutouts, rgb, alpha, light, overlay);
    }

    CabinetRenderer.Hole[] holes() {
        return Arrays.stream(drivers).map(DriverRenderer.Driver::hole)
                .toArray(CabinetRenderer.Hole[]::new);
    }

    CabinetDesign mirrored() {
        DriverRenderer.Driver[] flipped = new DriverRenderer.Driver[drivers.length];
        for (int i = 0; i < drivers.length; i++) {
            flipped[i] = flip(drivers[i]);
        }
        CabinetRenderer.SideCutout flippedRadiator = sideRadiator == null ? null
                : new CabinetRenderer.SideCutout(!sideRadiator.rightSide(),
                sideRadiator.cy(), sideRadiator.cz(), sideRadiator.radius());
        CabinetRenderer.InternalBaffle[] flippedBaffles = null;
        if (internalBaffles != null) {
            flippedBaffles = new CabinetRenderer.InternalBaffle[internalBaffles.length];
            for (int i = 0; i < internalBaffles.length; i++) {
                flippedBaffles[i] = internalBaffles[i].mirrored();
            }
        }
        DriverRenderer.Driver flippedRear = rearDriver == null ? null : flip(rearDriver);
        RecessedDriver flippedThroat = throatDriver == null ? null
                : new RecessedDriver(flip(throatDriver.driver()), throatDriver.z(), throatDriver.facesBack());
        return new CabinetDesign(layout, flipped, rear == null ? null : rear.mirrored(),
                trim.mirrored(), statusLed, wideBracket, flippedRadiator, flippedBaffles, flippedRear, flippedThroat);
    }

    private static DriverRenderer.Driver flip(DriverRenderer.Driver d) {
        return new DriverRenderer.Driver(d.kind(), 16f - d.x(), d.y(), d.size(), d.height(), d.depth());
    }

    // How many of the kind's speakers the design draws: a bar's run is drawn whole by its first block.
    int speakersDrawn() {
        for (int i = 0; i < SOUNDBAR_SPANS.length; i++) {
            if (SOUNDBAR_SPANS[i] == this) return i + 1;
        }
        return 1;
    }

    CabinetRenderer.Layout mountLayout() {
        return trim.mountLayout(layout);
    }

    boolean hasAnchoredBase() {
        return trim.anchoredBase();
    }

    float mountOffsetY(SpeakerMount mount) {
        return mount == SpeakerMount.FLOOR ? 0f : trim.mountOffsetY(mount, layout);
    }

    float mountOffsetZ(SpeakerMount mount) {
        return mount == SpeakerMount.WALL ? trim.wallOffsetZ(layout) : 0f;
    }

    static final int MAX_SOUNDBAR_SPAN = SpeakerKind.SOUNDBAR_GROUP;
    record RearHardware(CabinetRenderer.RearPort[] ports, float cupX, float cupY,
                       CabinetRenderer.PlateKind plateKind) {
        RearHardware(CabinetRenderer.RearPort port, float cupX, float cupY, CabinetRenderer.PlateKind plateKind) {
            this(port == null ? null : new CabinetRenderer.RearPort[]{port}, cupX, cupY, plateKind);
        }

        RearHardware mirrored() {
            CabinetRenderer.RearPort[] flipped = null;
            if (ports != null) {
                flipped = new CabinetRenderer.RearPort[ports.length];
                for (int i = 0; i < ports.length; i++) {
                    CabinetRenderer.RearPort p = ports[i];
                    flipped[i] = p == null ? null
                            : new CabinetRenderer.RearPort(16f - p.x(), p.y(), p.radius(), p.tubeDepth());
                }
            }
            return new RearHardware(flipped, cupX > 0f ? 16f - cupX : 0f, cupY, plateKind);
        }
    }

    static DriverRenderer.Driver woofer(float x, float y, float width) {
        return new DriverRenderer.Driver(DriverRenderer.Kind.WOOFER, x, y, width);
    }

    static DriverRenderer.Driver midWoofer(float x, float y, float width) {
        return new DriverRenderer.Driver(DriverRenderer.Kind.MID_WOOFER, x, y, width);
    }

    static DriverRenderer.Driver phasePlugMid(float x, float y, float width) {
        return new DriverRenderer.Driver(DriverRenderer.Kind.PHASE_PLUG_MID, x, y, width);
    }

    // A midrange behind a crossover moves far less than an eye could see, so it is drawn still.
    static DriverRenderer.Driver midrange(float x, float y, float width) {
        return new DriverRenderer.Driver(DriverRenderer.Kind.MIDRANGE, x, y, width);
    }

    static DriverRenderer.Driver studioMid(float x, float y, float width) {
        return new DriverRenderer.Driver(DriverRenderer.Kind.STUDIO_MID, x, y, width);
    }

    static DriverRenderer.Driver tweeter(float x, float y, float radius) {
        return new DriverRenderer.Driver(DriverRenderer.Kind.TWEETER, x, y, radius);
    }

    static DriverRenderer.Driver hornTweeter(float x, float y, float width, float height) {
        return new DriverRenderer.Driver(DriverRenderer.Kind.HORN_TWEETER, x, y, width, height);
    }

    static DriverRenderer.Driver shelfPort(float x, float y, float width, float height, float depth) {
        return new DriverRenderer.Driver(DriverRenderer.Kind.SHELF_PORT, x, y, width, height, depth);
    }

    static DriverRenderer.Driver portSlot(float x, float y, float width, float height, float depth) {
        return new DriverRenderer.Driver(DriverRenderer.Kind.PORT_SLOT, x, y, width, height, depth);
    }

    static DriverRenderer.Driver mouth(float x, float y, float width, float height) {
        return new DriverRenderer.Driver(DriverRenderer.Kind.MOUTH, x, y, width, height);
    }

    static DriverRenderer.Driver coaxial(float x, float y, float width) {
        return new DriverRenderer.Driver(DriverRenderer.Kind.COAXIAL, x, y, width);
    }

    static DriverRenderer.Driver verticalWaveguide(float x, float y, float width, float height) {
        return new DriverRenderer.Driver(DriverRenderer.Kind.VERTICAL_WAVEGUIDE, x, y, width, height);
    }

    static DriverRenderer.Driver paperWoofer(float x, float y, float width) {
        return new DriverRenderer.Driver(DriverRenderer.Kind.PAPER_WOOFER, x, y, width);
    }

    static CabinetRenderer.RearPort rearPort(float x, float y, float radius, float depth) {
        return new CabinetRenderer.RearPort(x, y, radius, depth);
    }

    static CabinetRenderer.InternalBaffle baffle(float x0, float y0, float z0, float x1, float y1, float z1) {
        return new CabinetRenderer.InternalBaffle(x0, y0, z0, x1, y1, z1, false);
    }

    static CabinetRenderer.InternalBaffle shelf(float x0, float y0, float z0, float x1, float y1, float z1) {
        return new CabinetRenderer.InternalBaffle(x0, y0, z0, x1, y1, z1, true);
    }

    static final CabinetDesign SPEAKER_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(2.25f, 0.0f, 4.2f, 13.75f, 14.5f, 13.8f, 0.9f, 0.80f, 0.55f),
            new DriverRenderer.Driver[]{
                    tweeter(8.0f, 11.6f, 1.55f),
                    midWoofer(8.0f, 5.4f, SpeakerGeometry.MAIN_WOOFER_WIDTH_PX)},
            new RearHardware(rearPort(8.0f, 10.6f, 1.40f, 4.2f), 8.0f, 3.6f,
                    CabinetRenderer.PlateKind.PASSIVE_BINDING_POSTS),
            baffle(2.85f, 8.85f, 5.05f, 3.60f, 9.15f, 13.15f),
            baffle(12.40f, 8.85f, 5.05f, 13.15f, 9.15f, 13.15f));

    static final CabinetDesign SATELLITE_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(4.25f, 0.0f, 6.0f, 11.75f, 11.0f, 13.5f, 0.75f, 0.50f, 0.50f),
            new DriverRenderer.Driver[]{
                    tweeter(8.0f, 8.3f, 1.15f),
                    midWoofer(8.0f, 3.8f, SpeakerGeometry.SATELLITE_WOOFER_WIDTH_PX)},
            new RearHardware(rearPort(8.0f, 8.0f, 0.95f, 3.2f), 8.0f, 3.2f,
                    CabinetRenderer.PlateKind.PASSIVE_MINI_POSTS));

    static final CabinetDesign CENTER_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(0.5f, 0.0f, 5.0f, 15.5f, 7.2f, 13.6f, 0.85f, 0.50f, 0.55f),
            new DriverRenderer.Driver[]{
                    phasePlugMid(4.3f, 3.6f, SpeakerGeometry.CENTER_WOOFER_WIDTH_PX),
                    tweeter(8.0f, 3.6f, 1.10f),
                    phasePlugMid(11.7f, 3.6f, SpeakerGeometry.CENTER_WOOFER_WIDTH_PX)},
            new RearHardware(rearPort(4.6f, 3.6f, 1.15f, 3.8f), 11.0f, 3.6f,
                    CabinetRenderer.PlateKind.PASSIVE_BINDING_POSTS),
            CabinetTrim.PLAIN, false, true, null,
            new CabinetRenderer.InternalBaffle[]{
                    baffle(6.50f, 0.6f, 5.55f, 6.80f, 6.6f, 12.2f),
                    baffle(9.20f, 0.6f, 5.55f, 9.50f, 6.6f, 12.2f)});

    static final CabinetDesign SUBWOOFER_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(0.0f, 0.0f, 1.2f, 16.0f, 16.0f, 15.50f, 1.0f, 1.15f, 1.2f),
            new DriverRenderer.Driver[]{woofer(8.0f, 8.0f, SpeakerGeometry.SUBWOOFER_WOOFER_WIDTH_PX)},
            new RearHardware(new CabinetRenderer.RearPort[]{
                    rearPort(3.05f, 13.05f, 1.28f, 6.2f),
                    rearPort(12.95f, 13.05f, 1.28f, 6.2f)},
                    8.0f, 5.4f, CabinetRenderer.PlateKind.ACTIVE_SUB_PLATE_AMP),
            baffle(0.6f, 0.6f, 11.20f, 1.55f, 15.4f, 11.65f),
            baffle(14.45f, 0.6f, 11.20f, 15.4f, 15.4f, 11.65f),
            baffle(1.55f, 14.45f, 11.20f, 14.45f, 15.4f, 11.65f),
            baffle(1.55f, 0.6f, 11.20f, 14.45f, 1.65f, 11.65f),
            baffle(1.55f, 10.85f, 11.20f, 14.45f, 11.35f, 11.65f));

    static final CabinetDesign COMPACT_SUBWOOFER_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(2.4f, 0.4f, 2.4f, 13.6f, 11.6f, 13.6f, 0.80f, 0.80f, 0.50f),
            new DriverRenderer.Driver[]{midWoofer(8.0f, 6.0f, SpeakerGeometry.COMPACT_SUBWOOFER_WOOFER_WIDTH_PX)},
            new RearHardware((CabinetRenderer.RearPort) null, 8.0f, 5.6f, CabinetRenderer.PlateKind.PASSIVE_MINI_POSTS),
            FootTrims.COMPACT_SUB, false, false,
            new CabinetRenderer.SideCutout(false, 6.0f, 8.3f, 3.35f),
            new CabinetRenderer.InternalBaffle[]{
                    baffle(12.40f, 1.0f, 7.80f, 13.00f, 11.0f, 8.30f)});

    static final CabinetDesign COMPACT_SUBWOOFER_MIRRORED_DESIGN = COMPACT_SUBWOOFER_DESIGN.mirrored();

    static final CabinetDesign SLIM_SUBWOOFER_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(0.75f, 0.4f, 10.45f, 15.25f, 12.9f, 15.45f, 0.80f, 0.70f, 0.45f),
            new DriverRenderer.Driver[]{
                    midWoofer(4.5f, 6.65f, SpeakerGeometry.SLIM_SUBWOOFER_WOOFER_WIDTH_PX),
                    midWoofer(11.5f, 6.65f, SpeakerGeometry.SLIM_SUBWOOFER_WOOFER_WIDTH_PX)},
            new RearHardware((CabinetRenderer.RearPort) null, 8.0f, 6.65f,
                    CabinetRenderer.PlateKind.PASSIVE_MINI_POSTS),
            FootTrims.SLIM_SUB, false, true, null,
            new CabinetRenderer.InternalBaffle[]{
                    baffle(7.80f, 1.0f, 11.20f, 8.20f, 12.3f, 14.40f)});

    static final CabinetDesign STAGE_SUBWOOFER_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(0.0f, 0.0f, 1.2f, 16.0f, 16.0f, 15.50f, 0.95f, 1.10f, 0.70f),
            new DriverRenderer.Driver[]{
                    midWoofer(8.0f, 9.6f, SpeakerGeometry.STAGE_SUBWOOFER_WOOFER_WIDTH_PX),
                    shelfPort(8.0f, 2.05f, 13.6f, 1.85f, 8.8f)},
            new RearHardware((CabinetRenderer.RearPort) null, 8.0f, 6.4f,
                    CabinetRenderer.PlateKind.PASSIVE_CONNECTOR_DISH),
            StageSubTrim.INSTANCE, false, false, null,
            new CabinetRenderer.InternalBaffle[]{
                    shelf(0.6f, 3.15f, 2.35f, 15.4f, 3.60f, 11.20f),
                    shelf(5.40f, 1.15f, 2.75f, 5.75f, 3.15f, 10.80f),
                    shelf(10.25f, 1.15f, 2.75f, 10.60f, 3.15f, 10.80f),
                    baffle(1.80f, 3.60f, 7.80f, 2.25f, 15.40f, 9.60f),
                    baffle(13.75f, 3.60f, 7.80f, 14.20f, 15.40f, 9.60f)});

    static final CabinetDesign TOWER_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(2.25f, 0.8f, 3.2f, 13.75f, 30.0f, 14.2f, 0.95f, 0.85f, 0.6f),
            new DriverRenderer.Driver[]{
                    tweeter(8.0f, 26.8f, 1.45f),
                    midrange(8.0f, 21.0f, 5.6f),
                    midWoofer(8.0f, 13.8f, SpeakerGeometry.TOWER_WOOFER_WIDTH_PX),
                    midWoofer(8.0f, 6.0f, SpeakerGeometry.TOWER_WOOFER_WIDTH_PX)},
            new RearHardware(rearPort(8.0f, 22.8f, 1.65f, 5.0f), 8.0f, 4.6f,
                    CabinetRenderer.PlateKind.PASSIVE_TERMINAL_POSTS),
            FootTrims.TOWER_PLINTH, false, false, null,
            new CabinetRenderer.InternalBaffle[]{
                    baffle(2.85f, 17.65f, 4.10f, 13.15f, 18.05f, 13.60f),
                    baffle(2.85f, 9.65f, 4.10f, 4.10f, 10.05f, 13.60f),
                    baffle(11.90f, 9.65f, 4.10f, 13.15f, 10.05f, 13.60f),
                    baffle(4.10f, 9.65f, 4.10f, 11.90f, 10.05f, 5.20f),
                    baffle(4.10f, 9.65f, 12.20f, 11.90f, 10.05f, 13.60f)});

    static final CabinetDesign STUDIO_MONITOR_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(2.75f, 0.0f, 4.2f, 13.25f, 13.5f, 13.7f, 0.85f, 0.75f, 0.50f),
            new DriverRenderer.Driver[]{
                    tweeter(8.0f, 10.9f, 1.40f),
                    studioMid(8.0f, 6.0f, SpeakerGeometry.STUDIO_MONITOR_WOOFER_WIDTH_PX),
                    shelfPort(8.0f, 1.65f, 8.4f, 1.05f, 5.2f)},
            new RearHardware((CabinetRenderer.RearPort) null, 8.0f, 6.2f,
                    CabinetRenderer.PlateKind.ACTIVE_STUDIO_AMP),
            shelf(3.35f, 2.35f, 5.00f, 12.65f, 2.72f, 10.10f),
            baffle(3.35f, 9.15f, 5.00f, 12.65f, 9.45f, 11.50f));

    static final CabinetDesign STAGE_MONITOR_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(1.0f, 2.5f, 4.2f, 15.0f, 11.5f, 12.2f, 0.85f, 0.75f, 0.55f),
            new DriverRenderer.Driver[]{
                    midWoofer(5.2f, 7.0f, SpeakerGeometry.STAGE_MONITOR_WOOFER_WIDTH_PX),
                    hornTweeter(11.3f, 7.0f, 4.1f, 2.75f)},
            new RearHardware(rearPort(4.6f, 7.4f, 1.20f, 3.0f), 10.6f, 7.0f,
                    CabinetRenderer.PlateKind.PASSIVE_CONNECTOR_DISH),
            StageYokeTrim.INSTANCE, false, true, null,
            new CabinetRenderer.InternalBaffle[]{
                    baffle(8.45f, 3.1f, 5.00f, 8.75f, 10.9f, 11.0f)});

    static final CabinetDesign STAGE_MONITOR_MIRRORED_DESIGN = STAGE_MONITOR_DESIGN.mirrored();

    static final CabinetDesign IN_CEILING_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(0.8f, 0.8f, 0.2f, 15.2f, 15.2f, 2.0f, 0.65f, 0.45f, 0.30f),
            new DriverRenderer.Driver[]{
                    coaxial(8.0f, 8.0f, SpeakerGeometry.IN_CEILING_WOOFER_WIDTH_PX)},
            new RearHardware((CabinetRenderer.RearPort) null, 8.0f, 8.0f,
                    CabinetRenderer.PlateKind.PASSIVE_MINI_POSTS),
            InCeilingTrim.INSTANCE, false, false, null, null);

    static final CabinetDesign PA_HORN_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(2.2f, 2.4f, 1.5f, 13.8f, 14.0f, 14.8f, 0.0f, 0.0f, 0.0f),
            new DriverRenderer.Driver[0],
            null,
            PaHornTrim.INSTANCE, false, false, null, null);

    private static final float LINE_ARRAY_MID_Y = (LineArrayHang.ELEMENT_BOTTOM_PX + LineArrayHang.ELEMENT_TOP_PX) / 2f;

    // One element of a block's two: a woofer at each end as tall as the baffle, the waveguide between them.
    static final CabinetDesign LINE_ARRAY_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(0.0f, LineArrayHang.ELEMENT_BOTTOM_PX, LineArrayHang.BOX_FRONT_PX, 16.0f,
                    LineArrayHang.ELEMENT_TOP_PX, LineArrayHang.BOX_BACK_PX, 0.5f, 0.85f, 0.55f),
            new DriverRenderer.Driver[]{
                    midWoofer(3.6f, LINE_ARRAY_MID_Y, SpeakerGeometry.LINE_ARRAY_WOOFER_WIDTH_PX),
                    verticalWaveguide(8.0f, LINE_ARRAY_MID_Y, 2.4f, 6.0f),
                    midWoofer(12.4f, LINE_ARRAY_MID_Y, SpeakerGeometry.LINE_ARRAY_WOOFER_WIDTH_PX)},
            new RearHardware((CabinetRenderer.RearPort) null, 8.0f, LINE_ARRAY_MID_Y,
                    CabinetRenderer.PlateKind.PASSIVE_CONNECTOR_DISH),
            LineArrayTrim.INSTANCE, false, true, null,
            new CabinetRenderer.InternalBaffle[]{
                    baffle(6.55f, LineArrayHang.ELEMENT_BOTTOM_PX + 0.65f, 3.45f,
                            6.80f, LineArrayHang.ELEMENT_TOP_PX - 0.65f, 12.60f),
                    baffle(9.20f, LineArrayHang.ELEMENT_BOTTOM_PX + 0.65f, 3.45f,
                            9.45f, LineArrayHang.ELEMENT_TOP_PX - 0.65f, 12.60f)});

    static final CabinetDesign HERITAGE_MONITOR_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(0.5f, 1.5f, 3.0f, 15.5f, 15.8f, 13.5f, 0.90f, 0.80f, 0.55f),
            new DriverRenderer.Driver[]{
                    paperWoofer(5.75f, 6.75f, SpeakerGeometry.HERITAGE_MONITOR_WOOFER_WIDTH_PX),
                    midrange(12.25f, 9.65f, 3.8f),
                    tweeter(12.25f, 13.15f, 1.25f),
                    portSlot(3.8f, 13.05f, 2.0f, 1.15f, 4.2f),
                    portSlot(7.6f, 13.05f, 2.0f, 1.15f, 4.2f)},
            new RearHardware((CabinetRenderer.RearPort) null, 8.0f, 5.2f,
                    CabinetRenderer.PlateKind.PASSIVE_TERMINAL_POSTS),
            HeritageTrim.INSTANCE, false, false, null,
            new CabinetRenderer.InternalBaffle[]{
                    baffle(9.95f, 7.45f, 3.85f, 10.20f, 14.95f, 12.60f),
                    baffle(10.20f, 7.45f, 3.85f, 14.70f, 7.70f, 12.60f)});

    static final CabinetDesign HERITAGE_MONITOR_MIRRORED_DESIGN = HERITAGE_MONITOR_DESIGN.mirrored();

    static final CabinetDesign GARDEN_BOLLARD_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(4.8f, 1.6f, 4.8f, 11.2f, 9.4f, 11.2f, 0.65f, 0.40f, 0.0f),
            new DriverRenderer.Driver[0],
            null,
            BollardTrim.INSTANCE, false, false, null, null);

    static final CabinetDesign PORTABLE_MINI_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(4.0f, 0.0f, 6.0f, 12.0f, 4.0f, 10.0f, 0.45f, 0.35f, 0.25f),
            new DriverRenderer.Driver[]{
                    midWoofer(6.0f, 2.0f, SpeakerGeometry.PORTABLE_MINI_WOOFER_WIDTH_PX),
                    midWoofer(10.0f, 2.0f, SpeakerGeometry.PORTABLE_MINI_WOOFER_WIDTH_PX)},
            new RearHardware((CabinetRenderer.RearPort) null, 8.0f, 2.0f,
                    CabinetRenderer.PlateKind.ACTIVE_PORTABLE_PORTS),
            PortableMiniTrim.INSTANCE, false, false, null, null);

    // Baffle spacing keeps the circular woofer opening and twin lower corner ports disjoint.
    static final CabinetDesign PA_TOP_15_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(1.7f, 0.8f, 2.6f, 14.3f, 16.0f, 13.6f, 0.80f, 1.05f, 0.65f),
            new DriverRenderer.Driver[]{
                    hornTweeter(8.0f, 13.35f, 9.6f, 3.4f),
                    midWoofer(8.0f, 7.20f, SpeakerGeometry.PA_TOP_15_WOOFER_WIDTH_PX),
                    portSlot(3.55f, 2.20f, 1.65f, 1.10f, 4.8f),
                    portSlot(12.45f, 2.20f, 1.65f, 1.10f, 4.8f)},
            new RearHardware((CabinetRenderer.RearPort) null, 8.0f, 7.6f,
                    CabinetRenderer.PlateKind.ACTIVE_STUDIO_AMP),
            VenueCabinetTrim.PA_TOP, false, false, null,
            new CabinetRenderer.InternalBaffle[]{
                    baffle(2.5f, 11.35f, 3.7f, 13.5f, 11.60f, 10.6f)});

    static final CabinetDesign CARDIOID_SUBWOOFER_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(0.0f, 0.0f, 1.2f, 16.0f, 16.0f, 14.8f, 0.90f, 1.10f, 0.70f),
            new DriverRenderer.Driver[]{
                    midWoofer(8.0f, 8.0f, SpeakerGeometry.CARDIOID_SUBWOOFER_WOOFER_WIDTH_PX),
                    portSlot(1.85f, 8.0f, 1.25f, 12.2f, 6.2f),
                    portSlot(14.15f, 8.0f, 1.25f, 12.2f, 6.2f)},
            new RearHardware(new CabinetRenderer.RearPort[]{
                    rearPort(3.0f, 2.8f, 0.90f, 3.6f),
                    rearPort(13.0f, 2.8f, 0.90f, 3.6f)},
                    8.0f, 2.8f, CabinetRenderer.PlateKind.PASSIVE_CONNECTOR_DISH),
            VenueCabinetTrim.CARDIOID_SUB, false, false, null,
            new CabinetRenderer.InternalBaffle[]{
                    baffle(0.6f, 0.65f, 9.6f, 15.4f, 15.35f, 10.1f)},
            midWoofer(8.0f, 9.8f, 7.6f), null);

    // The horn's mouth spans the front above this height; the driver sits low inside, behind the panel below it.
    static final float HORN_MOUTH_BOTTOM_PX = 17.0f;
    // The driver's board leaves this gap above the floor, where the path leaves the driver's chamber.
    static final float HORN_PARTITION_BOTTOM_PX = 2.6f;

    private static final CabinetRenderer.Layout HORN_LAYOUT =
            new CabinetRenderer.Layout(0.0f, 0.0f, 0.8f, 16.0f, 31.0f, 15.6f, 0.95f, 1.00f, 0.70f);
    private static final DriverRenderer.Driver HORN_MOUTH =
            mouth(8.0f, (HORN_MOUTH_BOTTOM_PX + 30.05f) / 2f, 14.1f, 30.05f - HORN_MOUTH_BOTTOM_PX);
    private static final RecessedDriver HORN_DRIVER =
            new RecessedDriver(midWoofer(8.0f, 7.5f, SpeakerGeometry.HORN_SUBWOOFER_WOOFER_WIDTH_PX), 8.0f, false);

    static final CabinetDesign HORN_SUBWOOFER_DESIGN = hornSubwoofer(new DriverRenderer.Driver[]{HORN_MOUTH});

    // Glass-cased, the panel under the mouth is a window too, so the driver's chamber shows from the front.
    static final CabinetDesign HORN_SUBWOOFER_GLASS_DESIGN = hornSubwoofer(new DriverRenderer.Driver[]{HORN_MOUTH,
            mouth(8.0f, HORN_MOUTH_BOTTOM_PX / 2f, 16.0f, HORN_MOUTH_BOTTOM_PX)});

    private static CabinetDesign hornSubwoofer(DriverRenderer.Driver[] openings) {
        return new CabinetDesign(HORN_LAYOUT, openings,
                new RearHardware((CabinetRenderer.RearPort) null, 8.0f, 6.4f,
                        CabinetRenderer.PlateKind.PASSIVE_CONNECTOR_DISH),
                VenueCabinetTrim.HORN_SUB, false, false, null, null, null, HORN_DRIVER);
    }

    static final CabinetDesign SEALED_BOOKSHELF_DESIGN = new CabinetDesign(
            new CabinetRenderer.Layout(3.2f, 0.0f, 5.0f, 12.8f, 13.0f, 13.8f, 0.95f, 0.90f, 0.55f),
            new DriverRenderer.Driver[]{
                    tweeter(8.0f, 10.2f, 1.35f),
                    phasePlugMid(8.0f, 4.8f, SpeakerGeometry.SEALED_BOOKSHELF_WOOFER_WIDTH_PX)},
            new RearHardware((CabinetRenderer.RearPort) null, 8.0f, 4.0f,
                    CabinetRenderer.PlateKind.PASSIVE_TERMINAL_POSTS),
            baffle(4.0f, 8.1f, 5.9f, 4.7f, 8.4f, 13.1f),
            baffle(11.3f, 8.1f, 5.9f, 12.0f, 8.4f, 13.1f));

    static final CabinetDesign[] SOUNDBAR_SPANS = buildSoundbarSpans();

    static CabinetDesign[] buildSoundbarSpans() {
        CabinetDesign[] spans = new CabinetDesign[MAX_SOUNDBAR_SPAN];
        for (int n = 1; n <= MAX_SOUNDBAR_SPAN; n++) {
            spans[n - 1] = soundbarDesignForWidth(n * 16.0f, 10.2f, 14.6f, true);
        }
        return spans;
    }

    static CabinetDesign soundbarDesignForWidth(float widthPx, float z0, float z1, boolean withRear) {
        float h = 3.4f;
        float cy = h * 0.5f;
        float cx = widthPx * 0.5f;
        DriverRenderer.Driver[] drivers;
        float divX;
        if (widthPx <= 18.0f) {
            drivers = new DriverRenderer.Driver[]{
                    midWoofer(2.4f, cy, 2.5f),
                    midWoofer(5.5f, cy, 2.1f),
                    tweeter(cx, cy, 0.70f),
                    midWoofer(widthPx - 5.5f, cy, 2.1f),
                    midWoofer(widthPx - 2.4f, cy, 2.5f)};
            divX = 4.12f;
        } else if (widthPx <= 38.0f) {
            float outer = Math.min(4.2f, widthPx * 0.12f);
            float mid = widthPx * 0.28f;
            float inner = 3.2f;
            drivers = new DriverRenderer.Driver[]{
                    midWoofer(outer, cy, 2.65f),
                    midWoofer(mid, cy, 2.45f),
                    phasePlugMid(cx - inner, cy, 2.25f),
                    tweeter(cx, cy, 0.78f),
                    phasePlugMid(cx + inner, cy, 2.25f),
                    midWoofer(widthPx - mid, cy, 2.45f),
                    midWoofer(widthPx - outer, cy, 2.65f)};
            divX = (mid + (cx - inner)) * 0.5f;
        } else {
            float outer = Math.min(5.0f, widthPx * 0.09f);
            float midOuter = widthPx * 0.23f;
            float midInner = widthPx * 0.36f;
            float centerFlank = 3.6f;
            drivers = new DriverRenderer.Driver[]{
                    midWoofer(outer, cy, 2.75f),
                    midWoofer(midOuter, cy, 2.60f),
                    midWoofer(midInner, cy, 2.45f),
                    phasePlugMid(cx - centerFlank, cy, 2.30f),
                    tweeter(cx, cy, 0.80f),
                    phasePlugMid(cx + centerFlank, cy, 2.30f),
                    midWoofer(widthPx - midInner, cy, 2.45f),
                    midWoofer(widthPx - midOuter, cy, 2.60f),
                    midWoofer(widthPx - outer, cy, 2.75f)};
            divX = (midInner + (cx - centerFlank)) * 0.5f;
        }
        CabinetRenderer.InternalBaffle[] chambers = {
                baffle(divX - 0.12f, 0.45f, z0 + 0.48f, divX + 0.12f, h - 0.45f, z1 - 0.50f),
                baffle(widthPx - divX - 0.12f, 0.45f, z0 + 0.48f, widthPx - divX + 0.12f, h - 0.45f, z1 - 0.50f)
        };
        RearHardware rear = withRear
                ? new RearHardware((CabinetRenderer.RearPort) null, cx, cy, CabinetRenderer.PlateKind.SOUNDBAR_INPUT)
                : null;
        return new CabinetDesign(
                new CabinetRenderer.Layout(0.0f, 0.0f, z0, widthPx, h, z1, 0.42f, 0.42f, 0.34f),
                drivers, rear, CabinetTrim.PLAIN, true, true, null, chambers);
    }

    static CabinetDesign designFor(SpeakerKind kind, boolean mirrored, BlockRun.Place place, boolean seeThrough) {
        Look look = LOOKS.get(kind);
        return look == null ? null : look.design(mirrored, place, seeThrough);
    }

    // A kind's design, by mirror, by its place in a run and by whether its casing is see-through; null where the
    // block draws no cabinet of its own.
    @FunctionalInterface
    interface Look {
        CabinetDesign design(boolean mirrored, BlockRun.Place place, boolean seeThrough);
    }

    // One look per kind: a kind with one draws as its cabinet, a kind without (the party box) by its own renderer.
    private static final Map<SpeakerKind, Look> LOOKS = new EnumMap<>(SpeakerKind.class);

    static {
        look(SpeakerKind.SUBWOOFER, SUBWOOFER_DESIGN);
        look(SpeakerKind.COMPACT_SUBWOOFER, COMPACT_SUBWOOFER_DESIGN, COMPACT_SUBWOOFER_MIRRORED_DESIGN);
        look(SpeakerKind.SLIM_SUBWOOFER, SLIM_SUBWOOFER_DESIGN);
        look(SpeakerKind.STAGE_SUBWOOFER, STAGE_SUBWOOFER_DESIGN);
        look(SpeakerKind.SATELLITE, SATELLITE_DESIGN);
        look(SpeakerKind.CENTER, CENTER_DESIGN);
        look(SpeakerKind.MAIN, SPEAKER_DESIGN);
        look(SpeakerKind.TOWER, TOWER_DESIGN);
        // A bar's leader draws the whole run as one cabinet.
        LOOKS.put(SpeakerKind.SOUNDBAR, (mirrored, place, seeThrough) -> place.isLeader()
                ? SOUNDBAR_SPANS[Mth.clamp(place.length(), 1, MAX_SOUNDBAR_SPAN) - 1] : null);
        look(SpeakerKind.STUDIO_MONITOR, STUDIO_MONITOR_DESIGN);
        look(SpeakerKind.STAGE_MONITOR, STAGE_MONITOR_DESIGN, STAGE_MONITOR_MIRRORED_DESIGN);
        look(SpeakerKind.IN_CEILING, IN_CEILING_DESIGN);
        look(SpeakerKind.PA_HORN, PA_HORN_DESIGN);
        look(SpeakerKind.LINE_ARRAY, LINE_ARRAY_DESIGN);
        look(SpeakerKind.HERITAGE_MONITOR, HERITAGE_MONITOR_DESIGN, HERITAGE_MONITOR_MIRRORED_DESIGN);
        look(SpeakerKind.GARDEN_BOLLARD, GARDEN_BOLLARD_DESIGN);
        look(SpeakerKind.PORTABLE_MINI, PORTABLE_MINI_DESIGN);
        look(SpeakerKind.PA_TOP_15, PA_TOP_15_DESIGN);
        look(SpeakerKind.CARDIOID_SUBWOOFER, CARDIOID_SUBWOOFER_DESIGN);
        LOOKS.put(SpeakerKind.HORN_SUBWOOFER, (mirrored, place, seeThrough) ->
                seeThrough ? HORN_SUBWOOFER_GLASS_DESIGN : HORN_SUBWOOFER_DESIGN);
        look(SpeakerKind.SEALED_BOOKSHELF, SEALED_BOOKSHELF_DESIGN);
    }

    private static void look(SpeakerKind kind, CabinetDesign design) {
        LOOKS.put(kind, (mirrored, place, seeThrough) -> design);
    }

    private static void look(SpeakerKind kind, CabinetDesign design, CabinetDesign mirroredDesign) {
        LOOKS.put(kind, (mirrored, place, seeThrough) -> mirrored ? mirroredDesign : design);
    }

    private static float[] dockedWidths = new float[0];
    private static CabinetDesign[] docked = new CabinetDesign[0];

    static CabinetDesign dockedSoundbar(float widthPx) {
        for (int i = 0; i < docked.length; i++) {
            if (dockedWidths[i] == widthPx) return docked[i];
        }
        CabinetDesign design = soundbarDesignForWidth(widthPx, 12.2f, 15.8f, false);
        dockedWidths = Arrays.copyOf(dockedWidths, docked.length + 1);
        docked = Arrays.copyOf(docked, docked.length + 1);
        dockedWidths[docked.length - 1] = widthPx;
        docked[docked.length - 1] = design;
        return design;
    }
}
