package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.SoundstageInit;
import net.minecraft.core.BlockPos;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

// Sound Physics Perfected passes over a sound whose name holds one of its blacklist's entries, ignoring case and the
// entry's outer spaces; the name is the game's own for a sound instance, which carries each speaker's position.
final class PerfectedBlacklist {
    static final String[] NONE = new String[0];

    private PerfectedBlacklist() {
    }

    static String[] entries(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) return NONE;
        String[] out = new String[list.size()];
        int count = 0;
        for (int i = 0; i < list.size(); i++) {
            if (!(list.get(i) instanceof String entry)) continue;
            String trimmed = entry.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty()) out[count++] = trimmed;
        }
        return count == out.length ? out : Arrays.copyOf(out, count);
    }

    // As the game's sound instance writes itself, lowered once so a match needs no case folding.
    static String instanceName(BlockPos speaker) {
        return ("SoundInstance[" + SoundstageInit.MODID + ":" + StreamingSoundInstance.soundPath(speaker) + "]")
                .toLowerCase(Locale.ROOT);
    }

    static boolean names(String[] entries, String instanceName) {
        for (String entry : entries) {
            if (instanceName.contains(entry)) return true;
        }
        return false;
    }
}
