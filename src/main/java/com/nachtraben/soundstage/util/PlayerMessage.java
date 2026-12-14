package com.nachtraben.soundstage.util;

import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.core.video.SubtitleChoice;
import dev.armadeus.armalib.platform.Players;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;

import java.util.Locale;

public final class PlayerMessage {

    private PlayerMessage() {}

    public static final String LOCKED = "chat.soundstage.locked";
    public static final String NOT_ALLOWED = "chat.soundstage.refused.not_allowed";

    public static MutableComponent of(PlayerText text) {
        return of(text, Locale.ENGLISH);
    }

    // A language is named in the reader's words, which only the reader's own game knows; English anywhere else.
    public static MutableComponent of(PlayerText text, Locale reader) {
        if (text.isLiteral()) return Component.literal(text.words());
        Object[] args = new Object[text.args().size()];
        for (int i = 0; i < args.length; i++) {
            String arg = text.args().get(i);
            PlayerText inner = PlayerText.nestedIn(arg);
            String language = PlayerText.languageIn(arg);
            if (inner != null) {
                args[i] = Component.translatable(inner.key(), inner.args().toArray());
            } else if (language != null) {
                String name = SubtitleChoice.languageName(language, reader);
                args[i] = name == null ? language : name;
            } else {
                args[i] = arg;
            }
        }
        return Component.translatable(text.key(), args);
    }

    public static MutableComponent decoded(String encoded) {
        return of(PlayerText.decode(encoded));
    }

    public static MutableComponent decoded(String encoded, Locale reader) {
        return of(PlayerText.decode(encoded), reader);
    }

    public static void actionBar(Player player, Component message) {
        if (player != null) Players.actionBar(player, message);
    }

    public static void chat(Player player, Component message) {
        if (player != null) Players.chat(player, message);
    }
}
