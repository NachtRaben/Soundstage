package com.nachtraben.soundstage.audio.video;

import dev.armadeus.armalib.platform.Players;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

// The language each player reads subtitles in, as their own client tells it: the game's or one they picked.
public final class SubtitleLanguages {

    public static final int MAX_LENGTH = 16;
    private static final Pattern CODE = Pattern.compile("[a-z]{2,8}(_[a-z0-9]{2,8})?");

    private static final Map<UUID, String> TOLD = new ConcurrentHashMap<>();
    private static final AtomicInteger EPOCH = new AtomicInteger();

    private SubtitleLanguages() {
    }

    public static boolean valid(String language) {
        return language != null && language.length() <= MAX_LENGTH && CODE.matcher(language).matches();
    }

    public static void tell(UUID player, String language) {
        String code = code(language);
        if (!valid(code)) return;
        if (!Objects.equals(TOLD.put(player, code), code)) EPOCH.incrementAndGet();
    }

    public static @Nullable String told(UUID player) {
        return TOLD.get(player);
    }

    // Until a client says, the game language it reported stands in, held to the same form as a told one.
    public static String of(ServerPlayer player) {
        String told = TOLD.get(player.getUUID());
        if (told != null) return told;
        String reported = code(Players.language(player));
        return valid(reported) ? reported : "";
    }

    private static String code(String language) {
        return language == null ? "" : language.strip().toLowerCase(Locale.ROOT);
    }

    public static int epoch() {
        return EPOCH.get();
    }

    public static void forget(UUID player) {
        TOLD.remove(player);
    }
}
