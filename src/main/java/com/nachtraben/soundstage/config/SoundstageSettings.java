package com.nachtraben.soundstage.config;

import com.nachtraben.soundstage.core.AudioSourceSettings;
import com.nachtraben.soundstage.core.acoustics.ReachLimit;

import java.util.List;

public interface SoundstageSettings extends AudioSourceSettings {

    int MAX_QUEUE_SIZE = 10000;

    default void setOauthRefreshToken(String token) {}

    default void setVrOauthRefreshToken(String token) {}

    default List<String> urlAllowPatterns() { return List.of(); }

    default List<String> urlDenyPatterns() { return List.of(); }

    default int maxPlaylistTracks() { return 25; }

    default int maxQueueSize() { return 100; }

    default int maxPlayingReceivers() { return 16; }

    default boolean enableVideo() { return true; }

    default boolean enableMediaFolder() { return true; }


    default int maxVideoHeight() { return 1080; }

    default int maxPicturesEncoding() { return 0; }

    default List<String> encodersOff() { return List.of(); }

    default int maxPlayerKbps() { return 0; }

    default int maxUploadKbps() { return 0; }

    default int reachCap() { return ReachLimit.DEFAULT; }

    default String hive365Key() { return ""; }

    default String voteServerName() { return ""; }
}
