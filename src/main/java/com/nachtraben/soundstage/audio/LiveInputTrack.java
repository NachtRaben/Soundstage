package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.api.LiveEnd;
import com.nachtraben.soundstage.api.LiveFeed;
import com.sedmelluq.discord.lavaplayer.filter.AudioPipeline;
import com.sedmelluq.discord.lavaplayer.filter.AudioPipelineFactory;
import com.sedmelluq.discord.lavaplayer.filter.PcmFormat;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.track.BaseAudioTrack;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioFrameBuffer;
import com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor;
import dev.armadeus.armalib.audio.opus.OpusCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class LiveInputTrack extends BaseAudioTrack {

    // The title Soundstage gives a share with none; a player's game shows it in their language.
    public static final String DEFAULT_TITLE = "Live audio";

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private static final int MAX_FRAMES_AHEAD = 3;

    private static final int FORWARD_RETAINED = 64;

    private static final long FRAME_MILLIS = OpusCodec.FRAME_SIZE * 1000L / OpusCodec.SAMPLE_RATE;

    private final LiveInputSession session;

    private final Map<Long, byte[]> forwarded = new ConcurrentHashMap<>();

    LiveInputTrack(LiveInputSession session, String title) {
        this(new AudioTrackInfo(title == null || title.isBlank() ? DEFAULT_TITLE : title, session.sharerName(),
                Long.MAX_VALUE, "soundstage-live:" + session.id(), true, null, null, null), session);
    }

    LiveInputTrack(AudioTrackInfo info, LiveInputSession session) {
        super(info);
        this.session = session;
    }

    public LiveInputSession session() {
        return session;
    }

    public byte[] takeForwarded(long timecodeMillis) {
        return forwarded.remove(timecodeMillis);
    }

    @Override
    public void process(LocalAudioTrackExecutor executor) throws Exception {
        LiveFeed feed = session.feed();
        short[] silence = new short[OpusCodec.FRAME_SIZE * OpusCodec.CHANNELS];
        forwarded.clear();
        AudioPipeline pipeline = AudioPipelineFactory.create(executor.getProcessingContext(),
                new PcmFormat(OpusCodec.CHANNELS, OpusCodec.SAMPLE_RATE));
        try {
            feed.rejoin();
            executor.executeProcessingLoop(() -> {
                AudioFrameBuffer ahead = executor.getAudioBuffer();
                long frame = 0;
                while (!session.ended()) {
                    if (feed.wentQuiet(System.nanoTime())) {
                        session.end(LiveEnd.WENT_QUIET);
                        break;
                    }
                    if (ahead.getFullCapacity() - ahead.getRemainingCapacity() >= MAX_FRAMES_AHEAD) {
                        Thread.sleep(10);
                        continue;
                    }
                    long timecode = frame * FRAME_MILLIS;
                    byte[] packet = feed instanceof StampedFeed stamped ? stamped.poll(timecode) : feed.poll();
                    if (packet != null && packet.length > LiveFeed.MAX_PACKET_BYTES) packet = null;
                    if (packet != null) forwarded.put(timecode, packet);
                    forwarded.remove(timecode - FORWARD_RETAINED * FRAME_MILLIS);
                    pipeline.process(silence, 0, silence.length);
                    frame++;
                }
            }, null);
        } catch (Exception e) {
            if (!session.ended()) {
                LOGGER.warn("{} on receiver {} could not be played", session.describe(),
                        session.pos().toShortString(), e);
                session.end(LiveEnd.FAILED);
            }
            throw e;
        } finally {
            pipeline.close();
            forwarded.clear();
        }
    }

    @Override
    protected AudioTrack makeShallowClone() {
        return new LiveInputTrack(trackInfo, session);
    }
}
