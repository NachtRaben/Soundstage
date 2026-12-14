package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.ProviderAttempt;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// The decoders a stream passed over, for the decoders page: each provider's last attempt, in the order of those
// attempts, its message cut short. The page words each one through its outcome in the player's language.
public final class ProviderReasons {
    private static final int MESSAGE_CHARS = 60;

    private ProviderReasons() {
    }

    public static List<ProviderAttempt> latest(List<ProviderAttempt> attempts) {
        Map<String, ProviderAttempt> byId = new LinkedHashMap<>();
        for (ProviderAttempt a : attempts) {
            String id = a.provider() == null ? "decoder" : a.provider();
            byId.remove(id);
            byId.put(id, new ProviderAttempt(id, a.outcome(), shortened(a.message())));
        }
        return List.copyOf(byId.values());
    }

    // The attempt that passed over provider `id`, or null when it was not passed over.
    public static ProviderAttempt of(List<ProviderAttempt> skipped, String id) {
        if (skipped == null || id == null) return null;
        for (ProviderAttempt a : skipped) {
            if (id.equals(a.provider())) return a;
        }
        return null;
    }

    private static String shortened(String message) {
        String m = message.trim();
        return m.length() > MESSAGE_CHARS ? m.substring(0, MESSAGE_CHARS) + "…" : m;
    }
}
