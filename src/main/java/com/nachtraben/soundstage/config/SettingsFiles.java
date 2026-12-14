package com.nachtraben.soundstage.config;

import dev.armadeus.armalib.config.Configs;
import dev.armadeus.armalib.core.config.ConfigSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// Settings are changed from page callbacks and server tasks, so a file that can't be written is logged, not thrown.
final class SettingsFiles {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private SettingsFiles() {
    }

    // The new value holds in memory either way; the next save that succeeds writes it. The file is written on ArmaLib's
    // writer thread, so a page callback never waits for the disk.
    static void save(ConfigSpec spec) {
        Configs.saveLater(spec, failure -> {
            if (failure != null) {
                LOGGER.warn("Could not save the settings file {}.aon; the change lasts until the game closes",
                        spec.name(), failure);
            }
        });
    }
}
