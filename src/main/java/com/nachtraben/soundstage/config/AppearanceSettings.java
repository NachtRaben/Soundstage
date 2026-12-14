package com.nachtraben.soundstage.config;

import com.nachtraben.soundstage.core.video.CaptionStyle;

public interface AppearanceSettings {

    default float driverExcursionGain() { return 1.0f; }

    default void setDriverExcursionGain(float gain) {}

    default boolean smoothUnshownMotion() { return true; }

    default void setSmoothUnshownMotion(boolean smooth) {}

    default boolean stationPage() { return true; }

    default void setStationPage(boolean page) {}

    default String stationVoteName() { return ""; }

    default void setStationVoteName(String name) {}

    default boolean stationMatchArtwork() { return true; }

    default void setStationMatchArtwork(boolean match) {}

    default boolean trackChangeToast() { return true; }

    default void setTrackChangeToast(boolean on) {}

    default boolean trackChangeToastArtwork() { return true; }

    default void setTrackChangeToastArtwork(boolean on) {}

    default boolean levelMeter() { return false; }

    default void setLevelMeter(boolean on) {}

    default MeterPlace meterPlace() { return MeterPlace.LEFT; }

    // In GUI units, inward from the place's edges; from the centre, right and down.
    default int meterOffsetX() { return 2; }

    default int meterOffsetY() { return 0; }

    default void setMeterPlace(MeterPlace place) {}

    default void setMeterOffsetX(int units) {}

    default void setMeterOffsetY(int units) {}

    default boolean showSubtitles() { return true; }

    default void setShowSubtitles(boolean showSubtitles) {}

    // Empty for the game's own language.
    default String subtitleLanguage() { return ""; }

    default void setSubtitleLanguage(String language) {}

    enum SubtitleSize {
        SMALL(CaptionStyle.SMALL), MEDIUM(CaptionStyle.MEDIUM), LARGE(CaptionStyle.LARGE);

        public final int percent;

        SubtitleSize(int percent) {
            this.percent = percent;
        }
    }

    default CaptionStyle captionStyle() { return CaptionStyle.TODAY; }

    default void setCaptionStyle(CaptionStyle style) {}

    default String cardStyle() { return "card"; }

    default void setCardStyle(String style) {}
}
