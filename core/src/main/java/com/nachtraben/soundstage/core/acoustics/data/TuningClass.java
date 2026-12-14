package com.nachtraben.soundstage.core.acoustics.data;

import java.util.List;

// What a running game does with a key: LIVE at once, RESTART at the next sound start or for receivers heard after,
// FIXED never: it describes the game's engine, data saved in the world, or a filter fitted to it. Tools may set any.
public enum TuningClass {
    LIVE, RESTART, FIXED;

    private static final List<String> FIXED_KEYS = List.of("bands.", "pan.", "directional.makeup_db", "volume.curve",
            "volume.max_percent", "map.tick_seconds", "placement.gap_half_blocks", "air.temperature_k",
            "air.humidity_pct", "playback.lfe_routing_db", "programme.measured_raise_db");
    private static final List<String> RESTART_KEYS = List.of("voices.streaming_pool", "playback.effects_share_seconds",
            "playback.effects_band_hz");

    public static TuningClass of(String key) {
        if (matches(FIXED_KEYS, key)) return FIXED;
        if (matches(RESTART_KEYS, key)) return RESTART;
        return LIVE;
    }

    // An entry ending in a dot names every key under it.
    private static boolean matches(List<String> entries, String key) {
        for (String e : entries) {
            if (e.endsWith(".") ? key.startsWith(e) : key.equals(e)) return true;
        }
        return false;
    }
}
