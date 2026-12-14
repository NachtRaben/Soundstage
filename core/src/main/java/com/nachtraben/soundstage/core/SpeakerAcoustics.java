package com.nachtraben.soundstage.core;

import java.util.HashMap;
import java.util.Map;

public enum SpeakerAcoustics {

    SUBWOOFER("home12", Dispersion.OMNIDIRECTIONAL, 1.0f, 45.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.SUBWOOFER_WOOFER_WIDTH_PX,
                    SpeakerGeometry.SUBWOOFER_WOOFER_COUNT), true, false, true),

    COMPACT_SUBWOOFER("compact", Dispersion.OMNIDIRECTIONAL, 1.0f, 45.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.COMPACT_SUBWOOFER_WOOFER_WIDTH_PX,
                    SpeakerGeometry.COMPACT_SUBWOOFER_WOOFER_COUNT), true, false, true),

    SLIM_SUBWOOFER("slim", Dispersion.OMNIDIRECTIONAL, 1.0f, 45.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.SLIM_SUBWOOFER_WOOFER_WIDTH_PX,
                    SpeakerGeometry.SLIM_SUBWOOFER_WOOFER_COUNT), true, false, true),

    STAGE_SUBWOOFER("stagesub", Dispersion.OMNIDIRECTIONAL, 1.0f, 45.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.STAGE_SUBWOOFER_WOOFER_WIDTH_PX,
                    SpeakerGeometry.STAGE_SUBWOOFER_WOOFER_COUNT), true, false, true),

    SATELLITE("sat", Dispersion.CARDIOID, 0.80f, 60.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.SATELLITE_WOOFER_WIDTH_PX,
                    SpeakerGeometry.SATELLITE_WOOFER_COUNT), false, false, true),

    CENTER("centre", Dispersion.CARDIOID, 1.0f, 50.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.CENTER_WOOFER_WIDTH_PX,
                    SpeakerGeometry.CENTER_WOOFER_COUNT), false, false, true),

    PARTY_BOX("party", Dispersion.OMNIDIRECTIONAL, 1.0f, 45.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.PARTY_BOX_WOOFER_WIDTH_PX,
                    SpeakerGeometry.PARTY_BOX_WOOFER_COUNT), false, false, false),

    MAIN("main", Dispersion.CARDIOID, 1.0f, 45.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.MAIN_WOOFER_WIDTH_PX,
                    SpeakerGeometry.MAIN_WOOFER_COUNT), false, false, true),

    TOWER("tower", Dispersion.CARDIOID, 0.90f, 55.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.TOWER_WOOFER_WIDTH_PX,
                    SpeakerGeometry.TOWER_WOOFER_COUNT), false, true, true),

    SOUNDBAR("bar", Dispersion.CARDIOID, 0.85f, 65.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.SOUNDBAR_WOOFER_WIDTH_PX,
                    SpeakerGeometry.SOUNDBAR_WOOFER_COUNT), false, false, true),

    STUDIO_MONITOR("studio", Dispersion.CARDIOID, 0.85f, 60.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.STUDIO_MONITOR_WOOFER_WIDTH_PX,
                    SpeakerGeometry.STUDIO_MONITOR_WOOFER_COUNT), false, false, true),

    STAGE_MONITOR("wedge", Dispersion.CARDIOID, 1.0f, 40.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.STAGE_MONITOR_WOOFER_WIDTH_PX,
                    SpeakerGeometry.STAGE_MONITOR_WOOFER_COUNT), false, false, true),

    IN_CEILING("ceil", Dispersion.CARDIOID, 0.70f, 55.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.IN_CEILING_WOOFER_WIDTH_PX,
                    SpeakerGeometry.IN_CEILING_WOOFER_COUNT), false, false, true),

    PA_HORN("paging", Dispersion.CONE, 1.0f, 25.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.PA_HORN_MOUTH_WIDTH_PX,
                    SpeakerGeometry.PA_HORN_MOUTH_COUNT), false, false, false),

    LINE_ARRAY("line", Dispersion.CONE, 0.95f, 35.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.LINE_ARRAY_WOOFER_WIDTH_PX,
                    SpeakerGeometry.LINE_ARRAY_WOOFER_COUNT), false, false, true),

    HERITAGE_MONITOR("heritage", Dispersion.CARDIOID, 0.85f, 55.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.HERITAGE_MONITOR_WOOFER_WIDTH_PX,
                    SpeakerGeometry.HERITAGE_MONITOR_WOOFER_COUNT), false, true, true),

    GARDEN_BOLLARD("bollard", Dispersion.OMNIDIRECTIONAL, 1.0f, 45.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.GARDEN_BOLLARD_WOOFER_WIDTH_PX,
                    SpeakerGeometry.GARDEN_BOLLARD_WOOFER_COUNT), false, false, true),

    PORTABLE_MINI("mini", Dispersion.CARDIOID, 0.75f, 60.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.PORTABLE_MINI_WOOFER_WIDTH_PX,
                    SpeakerGeometry.PORTABLE_MINI_WOOFER_COUNT), false, false, true),

    PA_TOP_15("top15", Dispersion.CARDIOID, 1.0f, 40.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.PA_TOP_15_WOOFER_WIDTH_PX,
                    SpeakerGeometry.PA_TOP_15_WOOFER_COUNT), false, false, true),

    CARDIOID_SUBWOOFER("cardsub", Dispersion.CARDIOID, 1.0f, 20.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.CARDIOID_SUBWOOFER_WOOFER_WIDTH_PX,
                    SpeakerGeometry.CARDIOID_SUBWOOFER_WOOFER_COUNT), true, false, true),

    HORN_SUBWOOFER("hornsub", Dispersion.OMNIDIRECTIONAL, 1.0f, 45.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.HORN_SUBWOOFER_WOOFER_WIDTH_PX,
                    SpeakerGeometry.HORN_SUBWOOFER_WOOFER_COUNT), true, false, true),

    SEALED_BOOKSHELF("sealed", Dispersion.CARDIOID, 1.0f, 50.0f,
            SpeakerGeometry.apertureRadiusMetres(SpeakerGeometry.SEALED_BOOKSHELF_WOOFER_WIDTH_PX,
                    SpeakerGeometry.SEALED_BOOKSHELF_WOOFER_COUNT), false, false, true);

    public enum Dispersion {
        OMNIDIRECTIONAL,
        CARDIOID,
        BIDIRECTIONAL,
        CONE
    }

    // The row of the kind table this kind plays as.
    private final String kindId;
    private final Dispersion dispersion;
    private final float directivity;
    private final float beamAngle;
    private final double apertureRadiusMetres;
    private final boolean subwoofer;
    private final boolean fullRange;
    private final boolean bassManaged;

    SpeakerAcoustics(String kindId, Dispersion dispersion, float directivity, float beamAngle,
            double apertureRadiusMetres,
                     boolean subwoofer, boolean fullRange, boolean bassManaged) {
        this.kindId = kindId;
        this.dispersion = dispersion;
        this.directivity = directivity;
        this.beamAngle = beamAngle;
        this.apertureRadiusMetres = apertureRadiusMetres;
        this.subwoofer = subwoofer;
        this.fullRange = fullRange;
        this.bassManaged = bassManaged;
    }

    public String kindId() {
        return kindId;
    }

    public Dispersion getDispersion() {
        return dispersion;
    }

    public float getDirectivity() {
        return directivity;
    }

    public float getBeamAngle() {
        return beamAngle;
    }

    public double getApertureRadiusMetres() {
        return apertureRadiusMetres;
    }

    public boolean isSubwoofer() {
        return subwoofer;
    }

    public boolean isFullRange() {
        return fullRange;
    }

    public boolean isBassManaged() {
        return bassManaged;
    }

    private static final Map<String, SpeakerAcoustics> BY_NAME = byName();

    private static Map<String, SpeakerAcoustics> byName() {
        Map<String, SpeakerAcoustics> out = new HashMap<>();
        for (SpeakerAcoustics kind : values()) out.put(kind.name(), kind);
        return Map.copyOf(out);
    }

    // The kind a member table names by its block's kind; null for a name this build does not know.
    public static SpeakerAcoustics named(String name) {
        return name == null ? null : BY_NAME.get(name);
    }

}
