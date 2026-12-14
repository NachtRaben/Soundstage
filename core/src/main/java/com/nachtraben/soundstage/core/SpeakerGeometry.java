package com.nachtraben.soundstage.core;

public final class SpeakerGeometry {
    private SpeakerGeometry() {}

    public static final float MAIN_WOOFER_WIDTH_PX = 7.6f;
    public static final int MAIN_WOOFER_COUNT = 1;

    public static final float SATELLITE_WOOFER_WIDTH_PX = 4.6f;
    public static final int SATELLITE_WOOFER_COUNT = 1;

    public static final float CENTER_WOOFER_WIDTH_PX = 4.2f;
    public static final int CENTER_WOOFER_COUNT = 2;

    public static final float SUBWOOFER_WOOFER_WIDTH_PX = 13.5f;
    public static final int SUBWOOFER_WOOFER_COUNT = 1;

    public static final float PARTY_BOX_WOOFER_WIDTH_PX = 7.6f;
    public static final int PARTY_BOX_WOOFER_COUNT = 1;

    public static final float TOWER_WOOFER_WIDTH_PX = 7.2f;
    public static final int TOWER_WOOFER_COUNT = 2;

    public static final float SOUNDBAR_WOOFER_WIDTH_PX = 2.6f;
    public static final int SOUNDBAR_WOOFER_COUNT = 4;

    public static final float STUDIO_MONITOR_WOOFER_WIDTH_PX = 6.6f;
    public static final int STUDIO_MONITOR_WOOFER_COUNT = 1;

    public static final float STAGE_MONITOR_WOOFER_WIDTH_PX = 6.2f;
    public static final int STAGE_MONITOR_WOOFER_COUNT = 1;

    public static final float COMPACT_SUBWOOFER_WOOFER_WIDTH_PX = 7.6f;
    public static final int COMPACT_SUBWOOFER_WOOFER_COUNT = 2;

    public static final float SLIM_SUBWOOFER_WOOFER_WIDTH_PX = 5.8f;
    public static final int SLIM_SUBWOOFER_WOOFER_COUNT = 2;

    public static final float STAGE_SUBWOOFER_WOOFER_WIDTH_PX = 10.8f;
    public static final int STAGE_SUBWOOFER_WOOFER_COUNT = 1;

    public static final float IN_CEILING_WOOFER_WIDTH_PX = 9.6f;
    public static final int IN_CEILING_WOOFER_COUNT = 1;

    public static final float PA_HORN_MOUTH_WIDTH_PX = 11.2f;
    public static final int PA_HORN_MOUTH_COUNT = 1;

    public static final float LINE_ARRAY_WOOFER_WIDTH_PX = 6.0f;
    public static final int LINE_ARRAY_WOOFER_COUNT = 4;

    public static final float HERITAGE_MONITOR_WOOFER_WIDTH_PX = 7.4f;
    public static final int HERITAGE_MONITOR_WOOFER_COUNT = 1;

    public static final float GARDEN_BOLLARD_WOOFER_WIDTH_PX = 5.2f;
    public static final int GARDEN_BOLLARD_WOOFER_COUNT = 1;

    public static final float PORTABLE_MINI_WOOFER_WIDTH_PX = 2.4f;
    public static final int PORTABLE_MINI_WOOFER_COUNT = 2;

    public static final float PA_TOP_15_WOOFER_WIDTH_PX = 8.8f;
    public static final int PA_TOP_15_WOOFER_COUNT = 1;

    public static final float CARDIOID_SUBWOOFER_WOOFER_WIDTH_PX = 10.0f;
    public static final int CARDIOID_SUBWOOFER_WOOFER_COUNT = 1;

    public static final float HORN_SUBWOOFER_WOOFER_WIDTH_PX = 10.0f;
    public static final int HORN_SUBWOOFER_WOOFER_COUNT = 1;

    public static final float SEALED_BOOKSHELF_WOOFER_WIDTH_PX = 6.4f;
    public static final int SEALED_BOOKSHELF_WOOFER_COUNT = 1;

    private static final float BLOCK_UNITS_PER_METRE = 16.0f;

    private static final double EFFECTIVE_RADIUS_FACTOR = 0.39;

    public static double apertureRadiusMetres(float widthPixels, int count) {
        double widthBlocks = widthPixels / BLOCK_UNITS_PER_METRE;
        return EFFECTIVE_RADIUS_FACTOR * widthBlocks * Math.sqrt(count);
    }
}
