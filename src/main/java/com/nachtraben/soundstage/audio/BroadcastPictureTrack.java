package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.audio.video.PictureFanOut;
import com.nachtraben.soundstage.audio.video.VideoCapableTrack;
import com.nachtraben.soundstage.audio.video.VideoSink;
import com.nachtraben.soundstage.core.video.PictureSize;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import org.jetbrains.annotations.Nullable;

// A broadcast's leg on one receiver whose link has a picture: its displays show the broadcast's one picture.
final class BroadcastPictureTrack extends LiveInputTrack implements VideoCapableTrack {
    private final PictureFanOut.Member picture;

    BroadcastPictureTrack(AudioTrackInfo info, LiveInputSession session, PictureFanOut.Member picture) {
        super(info, session);
        this.picture = picture;
    }

    @Override
    public void setVideoSink(@Nullable VideoSink sink) {
        picture.sink(sink);
    }

    @Override
    public void setPictureTarget(PictureSize.Target target) {
        picture.target(target);
    }

    @Override
    protected AudioTrack makeShallowClone() {
        return new BroadcastPictureTrack(trackInfo, session(), picture);
    }
}
