package com.nachtraben.soundstage.config;

// A setting's line on the operators' page: the spec's name and the setting's path. Naming one loads no settings.
public final class SettingIds {
    public static final String SPEC = "soundstage";

    private SettingIds() {}

    public static String id(String path) {
        return SPEC + "/" + path;
    }
}
