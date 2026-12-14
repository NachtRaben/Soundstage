package com.nachtraben.soundstage.core.listen;

import com.nachtraben.soundstage.core.AudibleClock;
import com.sedmelluq.discord.lavaplayer.filter.AudioPipeline;
import com.sedmelluq.discord.lavaplayer.filter.AudioPipelineFactory;
import com.sedmelluq.discord.lavaplayer.filter.PcmFormat;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.track.BaseAudioTrack;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioFrameBuffer;
import com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor;

// A playing item each listener's game fetches for itself: on the server it holds the receiver's place and opens
// nothing until it is stopped.
public final class ListenedTrack extends BaseAudioTrack {
    private static final int FRAMES_AHEAD = 6;

    private final String key;
    private final ListenedSourceManager source;

    ListenedTrack(AudioTrackInfo info, String key, ListenedSourceManager source) {
        super(info);
        this.key = key;
        this.source = source;
    }

    public String key() {
        return key;
    }

    @Override
    // LavaPlayer stops a track nobody pulls from and calls one that yields nothing stuck, so it yields silence,
    // which the server's encoder takes and drops.
    public void process(LocalAudioTrackExecutor executor) throws Exception {
        short[] silence = new short[AudibleClock.FRAME_SAMPLES * 2];
        AudioPipeline pipeline = AudioPipelineFactory.create(executor.getProcessingContext(), new PcmFormat(2, 48_000));
        try {
            executor.executeProcessingLoop(() -> {
                AudioFrameBuffer ahead = executor.getAudioBuffer();
                while (true) {
                    if (ahead.getFullCapacity() - ahead.getRemainingCapacity() >= FRAMES_AHEAD) {
                        Thread.sleep(20);
                        continue;
                    }
                    pipeline.process(silence, 0, silence.length);
                }
            }, null);
        } finally {
            pipeline.close();
        }
    }

    @Override
    public AudioSourceManager getSourceManager() {
        return source;
    }

    @Override
    protected AudioTrack makeShallowClone() {
        return new ListenedTrack(trackInfo, key, source);
    }
}
