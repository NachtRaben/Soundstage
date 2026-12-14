package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.audio.video.VideoSink;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.video.HlsReader;
import com.nachtraben.soundstage.core.video.WebMediaLoader;
import com.sedmelluq.discord.lavaplayer.source.twitch.TwitchStreamAudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor;
import dev.armadeus.armaweave.embed.ResourceRequest;
import dev.armadeus.armaweave.media.hls.HlsVariant;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;

// A Twitch channel or past broadcast read by the media module's reader: its sound decoded here, its picture the
// rendition the room takes, passed as it is.
public final class TwitchVideoTrack extends TwitchStreamAudioTrack implements CopyTrack {

    private final TwitchVideoSourceManager sourceManager;
    private final String vodId;
    private final CopyRuns runs;
    private final TrackAudioChoice audio;
    private volatile boolean awaitingScreen;
    private volatile HlsPass playing;

    TwitchVideoTrack(AudioTrackInfo trackInfo, TwitchVideoSourceManager sourceManager) {
        super(trackInfo, sourceManager);
        this.sourceManager = sourceManager;
        this.vodId = TwitchVod.idOf(trackInfo.identifier);
        this.runs = new CopyRuns(describes(), ServerEncoders.PLANNER);
        this.audio = new TrackAudioChoice(trackInfo.identifier);
    }

    @Override
    public CopyRuns runs() {
        return runs;
    }

    @Override
    public TrackAudioChoice audio() {
        return audio;
    }

    @Override
    public PictureRetake pictureRetake() {
        return HlsPass.retake(playing, runs, awaitingScreen, isSeekable());
    }

    @Override
    public void process(LocalAudioTrackExecutor executor) throws Exception {
        VideoSink sink = runs.videoSink();
        boolean video = sink != null && sink.wantsPicture() && SoundstageConfig.get().enableVideo();
        boolean showing = video && sink.hasScreens();
        awaitingScreen = video && !showing;
        if (!video) runs.abandonPicture();
        WebMediaLoader loader = new WebMediaLoader(sourceManager::getHttpInterface);
        HlsPass.play(describes(), runs, executor, showing, (chooser, cap) -> open(loader, chooser, cap),
                stream -> playing = stream);
    }

    private HlsReader open(WebMediaLoader loader, Function<List<HlsVariant>, HlsVariant> chooser, int cap)
            throws IOException, InterruptedException {
        if (vodId != null) {
            // A fresh token each time the track starts: the one from loading may have run out.
            String master = TwitchVod.masterAddress(TwitchVod.fetch(sourceManager, vodId),
                    ThreadLocalRandom.current().nextInt(1_000_000));
            return TwitchVod.open(loader, master, chooser, cap);
        }
        String channel = getChannelName();
        return HlsReader.open(loader, request(TwitchMaster.address(channel)),
                TwitchMaster.fetch(sourceManager, channel),
                chooser, cap, HlsPass.SOUND_WAIT_MILLIS);
    }

    private static ResourceRequest request(String address) {
        return ResourceRequest.builder(address, ResourceRequest.Destination.VIDEO).build();
    }

    private String describes() {
        return vodId != null ? "Twitch video " + vodId : "Twitch channel " + getChannelName();
    }

    @Override
    public void setPosition(long position) {
        runs.seek(position, super::setPosition);
    }

    @Override
    public void stop() {
        runs.stop(super::stop);
    }

    @Override
    protected AudioTrack makeShallowClone() {
        return new TwitchVideoTrack(trackInfo, sourceManager);
    }
}
