package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.audio.video.SoundChoices;
import com.nachtraben.soundstage.audio.video.VideoCapableTrack;
import com.nachtraben.soundstage.audio.video.VideoSink;
import com.nachtraben.soundstage.core.video.AudioChoice;
import com.nachtraben.soundstage.core.video.PictureSize;

import java.util.List;

interface CopyTrack extends VideoCapableTrack {

    CopyRuns runs();

    TrackAudioChoice audio();

    @Override
    default void setVideoSink(VideoSink sink) {
        runs().setVideoSink(sink);
    }

    @Override
    default void setPictureTarget(PictureSize.Target target) {
        runs().setPictureTarget(target);
    }

    @Override
    default boolean surroundPending() {
        return runs().surroundPending();
    }

    @Override
    default boolean awaitsEncoderCheck() {
        return runs().awaitsEncoderCheck();
    }

    @Override
    default void setSoundChoices(SoundChoices choices) {
        audio().host(choices);
    }

    @Override
    default List<AudioChoice.Entry> audioEntries() {
        return audio().entries();
    }

    @Override
    default String audioKey() {
        return audio().key();
    }
}
