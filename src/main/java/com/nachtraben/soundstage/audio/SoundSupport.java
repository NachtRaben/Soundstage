package com.nachtraben.soundstage.audio;

import dev.armadeus.armalib.audio.ArmaAudio;
import dev.armadeus.armalib.audio.NativeSupport;
import dev.armadeus.armalib.audio.opus.OpusCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// Receivers send sound only where the Opus library loads; LavaPlayer has none for Windows on ARM or musl Linux.
public final class SoundSupport {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private SoundSupport() {}

    public static boolean available() {
        return OpusCodec.available();
    }

    // The system in plain words when no library is made for it; null when one is, and it failed to load.
    public static String unsupportedSystem() {
        NativeSupport support = ArmaAudio.nativeSupport();
        return support.supported() ? null : support.name();
    }

    public static void serverStarting() {
        if (available()) return;
        String system = unsupportedSystem();
        if (system != null) {
            LOGGER.warn("Soundstage can't play sound on this server: it doesn't support {}. Receivers stay silent.",
                    system);
        } else {
            LOGGER.warn("Soundstage can't play sound on this server: its sound encoder didn't load. Receivers stay "
                    + "silent.", OpusCodec.unavailableCause());
        }
    }
}
