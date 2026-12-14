package com.nachtraben.soundstage.config;

public final class SoundstageAppearance {

    private SoundstageAppearance() {}

    private static final AppearanceSettings DEFAULTS = new AppearanceSettings() {};

    private static volatile AppearanceSettings settings = DEFAULTS;

    public static void install(AppearanceSettings platformSettings) {
        settings = platformSettings == null ? DEFAULTS : platformSettings;
    }

    public static AppearanceSettings get() {
        return settings;
    }
}
