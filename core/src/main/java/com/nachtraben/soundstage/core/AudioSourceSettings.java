package com.nachtraben.soundstage.core;

import com.sedmelluq.discord.lavaplayer.player.AudioConfiguration.ResamplingQuality;

import java.util.List;

public interface AudioSourceSettings {

    List<String> DEFAULT_YOUTUBE_CLIENTS = List.of(
            "IosWithThumbnail", "AndroidWithThumbnail", "AndroidVrWithThumbnail",
            "MusicWithThumbnail", "WebWithThumbnail");

    default String oauthRefreshToken() { return ""; }

    // Android VR's own sign-in, apart from the TV clients' one above.
    default String vrOauthRefreshToken() { return ""; }

    default String poToken() { return ""; }

    default String visitorData() { return ""; }

    default boolean allowYoutubeSearch() { return true; }

    default List<String> youtubeClients() {
        return DEFAULT_YOUTUBE_CLIENTS;
    }

    // Empty for none: the server then reads YouTube's player script itself.
    default String youtubeCipherAddress() { return ""; }

    default String youtubeCipherPassword() { return ""; }

    default boolean enableYoutube() { return true; }

    default boolean enableSoundCloud() { return true; }

    default boolean enableBandcamp() { return true; }

    default boolean enableVimeo() { return true; }

    default boolean enableTwitch() { return true; }

    default boolean enableHttp() { return false; }
    default boolean urlAllowed(String address) { return true; }

    // A value that changes whenever the lists or the web-link switch do; null when they may change unseen.
    default Object linkPolicy() { return null; }

    default boolean allowPrivateNetworkHosts() { return false; }

    default ResamplingQuality resamplingQuality() { return Resampling.DEFAULT; }
}
