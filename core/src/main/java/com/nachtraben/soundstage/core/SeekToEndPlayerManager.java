package com.nachtraben.soundstage.core;

import com.sedmelluq.discord.lavaplayer.player.AudioConfiguration;
import com.sedmelluq.discord.lavaplayer.player.AudioConfiguration.ResamplingQuality;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerOptions;
import com.sedmelluq.discord.lavaplayer.player.DefaultAudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.track.InternalAudioTrack;
import com.sedmelluq.discord.lavaplayer.track.TrackStateListener;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioFrameBuffer;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioTrackExecutor;
import com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor;

import java.util.function.Supplier;

// LavaPlayer applies a seek only while a track's read runs, so here every read lasts until its sound has all been
// taken: a seek in the last buffered seconds then lands instead of ending the track.
public class SeekToEndPlayerManager extends DefaultAudioPlayerManager {

    private static final long TAKEN_POLL_MILLIS = 20;

    private final Supplier<ResamplingQuality> quality;

    public SeekToEndPlayerManager() {
        this(() -> Resampling.DEFAULT);
    }

    public SeekToEndPlayerManager(Supplier<ResamplingQuality> quality) {
        this.quality = quality;
        getConfiguration().setResamplingQuality(quality.get());
    }

    @Override
    public void executeTrack(TrackStateListener listener, InternalAudioTrack track, AudioConfiguration configuration,
                             AudioPlayerOptions playerOptions) {
        // Read before the track's pipeline is built, so a change applies from the next track.
        configuration.setResamplingQuality(quality.get());
        AudioTrackExecutor own = track.createLocalExecutor(this);
        Integer bufferMillis = playerOptions.frameBufferDuration.get();
        AudioTrackExecutor executor = own != null ? own : new Executor(track, configuration, playerOptions,
                isUsingSeekGhosting(), bufferMillis != null ? bufferMillis : getFrameBufferDuration());
        track.assignExecutor(executor, true);
        getExecutor().execute(() -> executor.execute(listener));
    }

    static final class Executor extends LocalAudioTrackExecutor {
        private volatile boolean seeking;
        private volatile boolean stopped;

        Executor(InternalAudioTrack track, AudioConfiguration configuration, AudioPlayerOptions playerOptions,
                 boolean useSeekGhosting, int bufferMillis) {
            super(track, configuration, playerOptions, useSeekGhosting, bufferMillis);
        }

        @Override
        public void executeProcessingLoop(ReadExecutor read, SeekExecutor seek, boolean waitOnEnd) {
            if (seek == null || !waitOnEnd) {
                super.executeProcessingLoop(read, seek, waitOnEnd);
                return;
            }
            super.executeProcessingLoop(() -> {
                read.performRead();
                awaitTaken();
            }, seek, true);
        }

        @Override
        public void setPosition(long timecode) {
            // While set, a buffer found empty was emptied for this seek: awaitTaken waits for its interrupt.
            seeking = true;
            try {
                super.setPosition(timecode);
            } finally {
                seeking = false;
            }
        }

        // After LavaPlayer's own stop, so its interrupt is always taken for a stop rather than a failure.
        @Override
        public void stop() {
            super.stop();
            stopped = true;
        }

        // A read that swallowed the stop's interrupt still ends here: a stopped track's sound is never taken.
        private void awaitTaken() throws InterruptedException {
            AudioFrameBuffer buffer = getAudioBuffer();
            while ((buffer.getRemainingCapacity() < buffer.getFullCapacity() || seeking) && !stopped) {
                Thread.sleep(TAKEN_POLL_MILLIS);
            }
            if (Thread.interrupted() || stopped) throw new InterruptedException("the last sound was cut short");
        }
    }
}
