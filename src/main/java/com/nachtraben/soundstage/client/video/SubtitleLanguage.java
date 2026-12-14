package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.network.SubtitleLanguageC2SPacket;
import dev.armadeus.armalib.platform.client.ClientNetwork;
import net.minecraft.client.Minecraft;

import java.util.Locale;

// Tells the server which language this player reads subtitles in, so Auto can pick their track.
public final class SubtitleLanguage {

    private static String told;

    private SubtitleLanguage() {
    }

    public static String gameLanguage() {
        return Minecraft.getInstance().getLanguageManager().getSelected().toLowerCase(Locale.ROOT);
    }

    public static String preferred() {
        String chosen = SoundstageAppearance.get().subtitleLanguage();
        if (chosen != null && !chosen.isBlank()) return chosen;
        return gameLanguage();
    }

    public static void tick() {
        if (Minecraft.getInstance().getConnection() == null) return;
        String now = preferred();
        if (now.equals(told)) return;
        if (ClientNetwork.sendToServer(new SubtitleLanguageC2SPacket(now))) told = now;
    }

    public static void clear() {
        told = null;
    }
}
