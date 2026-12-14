package com.nachtraben.soundstage.audio;

import com.sedmelluq.discord.lavaplayer.container.MediaContainerDetection;
import com.sedmelluq.discord.lavaplayer.source.twitch.TwitchStreamAudioSourceManager;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.config.Configurator;

public final class LibraryLogs {
    private LibraryLogs() {
    }

    // Their debug lines print sign-in tokens and whole stream addresses, which can carry a library's key or a PO token.
    public static void quiet() {
        Configurator.setLevel(YoutubeAudioSourceManager.class.getPackageName(), Level.INFO);
        Configurator.setLevel(MediaContainerDetection.class.getPackageName(), Level.INFO);
        Configurator.setLevel(TwitchStreamAudioSourceManager.class.getPackageName(), Level.INFO);
    }
}
