package com.nachtraben.soundstage.core;

import com.sedmelluq.discord.lavaplayer.container.adts.AdtsStreamProvider;
import com.sedmelluq.discord.lavaplayer.container.mpegts.MpegTsElementaryInputStream;
import com.sedmelluq.discord.lavaplayer.container.mpegts.PesPacketInputStream;
import com.sedmelluq.discord.lavaplayer.source.soundcloud.SoundCloudSegmentDecoder;
import com.sedmelluq.discord.lavaplayer.tools.io.SeekableInputStream;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioProcessingContext;

import java.io.IOException;
import java.io.InputStream;
import java.util.function.Supplier;

public final class SoundCloudAacSegmentDecoder implements SoundCloudSegmentDecoder {

    @FunctionalInterface
    public interface InitSource {
        Fmp4Init load() throws IOException;
    }

    private final Supplier<SeekableInputStream> segments;
    private final InitSource initSource;
    private Fmp4Init init;
    private InputStream stream;

    public SoundCloudAacSegmentDecoder(Supplier<SeekableInputStream> segments, InitSource initSource) {
        this.segments = segments;
        this.initSource = initSource;
    }

    @Override
    public void prepareStream(boolean beginning) throws IOException {
        if (init == null) init = initSource.load();
    }

    @Override
    public void resetStream() throws IOException {
        if (stream != null) {
            InputStream closing = stream;
            stream = null;
            closing.close();
        }
    }

    @Override
    public void playStream(AudioProcessingContext context, long startPosition, long desiredPosition)
            throws InterruptedException, IOException {
        if (init == null) init = initSource.load();
        if (stream == null) {
            stream = new PesPacketInputStream(new MpegTsElementaryInputStream(
                    new Fmp4ToTs().convert(init, segments.get()), MpegTsElementaryInputStream.ADTS_ELEMENTARY_STREAM));
        }
        AdtsStreamProvider provider = new AdtsStreamProvider(stream, context);
        try {
            provider.setInitialSeek(desiredPosition, startPosition);
            provider.provideFrames();
        } finally {
            provider.close();
        }
    }

    @Override
    public void close() throws IOException {
        resetStream();
    }
}
