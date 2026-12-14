package com.nachtraben.soundstage.core.listen;

import com.nachtraben.soundstage.core.AudibleClock;
import com.nachtraben.soundstage.core.Resampling;
import com.nachtraben.soundstage.core.StreamSyncState;
import com.sedmelluq.discord.lavaplayer.container.adts.AdtsAudioTrack;
import com.sedmelluq.discord.lavaplayer.container.mp3.Mp3AudioTrack;
import com.sedmelluq.discord.lavaplayer.format.StandardAudioDataFormats;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.player.DefaultAudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.player.event.TrackExceptionEvent;
import com.sedmelluq.discord.lavaplayer.tools.io.NonSeekableInputStream;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioFrame;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.net.ScreenedHttp;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.LockSupport;

// One game's own connection to a live stream: read, decoded and handed on in 20 ms frames on this game's clock, as
// the server's encoder hands on its own; a lost or refused connection is tried again, waiting longer each time.
public final class ListenedStream implements AutoCloseable {
    public interface Opener {
        // Null when this game has no such item to open.
        ScreenedHttp.Response open(String url) throws IOException, InterruptedException;
    }

    public interface Sink {
        void frame(long sequence, byte[] pcm, boolean resumedAfterGap);

        void playing();

        void failed(String why, long retryMillis);
    }

    static final long FIRST_RETRY_MILLIS = 1_000;
    static final long MAX_RETRY_MILLIS = 60_000;
    // The same lead the server's encoder bursts at a start, so a client fills at once and no more.
    private static final long PREFILL_NANOS = StreamSyncState.PREROLL_FRAMES * AudibleClock.FRAME_NANOS;

    private final String url;
    private final Opener opener;
    private final Sink sink;
    private final Thread thread;
    private volatile boolean closed;
    private volatile String trackFailure;
    private long sequence;

    private ListenedStream(String key, String url, Opener opener, Sink sink) {
        this.url = url;
        this.opener = opener;
        this.sink = sink;
        this.thread = DaemonThreads.create("Soundstage-Listen-" + key, this::run);
    }

    public static ListenedStream start(String key, String url, Opener opener, Sink sink) {
        ListenedStream stream = new ListenedStream(key, url, opener, sink);
        stream.thread.start();
        return stream;
    }

    // Never blocks: the stream's own thread ends its decoder and then its connection.
    @Override
    public void close() {
        closed = true;
        thread.interrupt();
    }

    public boolean isClosed() {
        return closed;
    }

    private void run() {
        long retryMillis = FIRST_RETRY_MILLIS;
        while (!closed) {
            String why;
            boolean played = false;
            try (ScreenedHttp.Response opened = opener.open(url)) {
                // An item this game doesn't know plays nothing; asking again would get the same answer.
                if (closed || opened == null) break;
                if (opened.status() != 200) throw new IOException("the station answered " + opened.status());
                played = play(opened);
                why = trackFailure != null ? trackFailure : "the station closed the stream";
            } catch (InterruptedException e) {
                break;
            } catch (Exception e) {
                why = e.getMessage() != null ? e.getMessage() : e.toString();
            }
            if (closed) break;
            if (played) retryMillis = FIRST_RETRY_MILLIS;
            sink.failed(why, retryMillis);
            try {
                Thread.sleep(retryMillis);
            } catch (InterruptedException e) {
                break;
            }
            retryMillis = Math.min(MAX_RETRY_MILLIS, retryMillis * 2);
        }
    }

    // True once any sound came; returns when the stream ends, fails or is closed.
    private boolean play(ScreenedHttp.Response opened) throws InterruptedException {
        trackFailure = null;
        AudioPlayer player = Decoders.MANAGER.createPlayer();
        player.addListener(event -> {
            if (event instanceof TrackExceptionEvent failure) trackFailure = failure.exception.getMessage();
        });
        boolean played = false;
        try {
            player.playTrack(track(opened));
            long nextNanos = System.nanoTime() - PREFILL_NANOS;
            long lastNanos = 0L;
            while (!closed) {
                AudioFrame frame = next(player);
                if (frame == null) {
                    if (player.getPlayingTrack() == null) return played;
                    nextNanos = System.nanoTime() - PREFILL_NANOS;
                    continue;
                }
                long now = System.nanoTime();
                boolean resumed = lastNanos != 0L && now - lastNanos > StreamSyncState.RESUME_GAP_NANOS;
                lastNanos = now;
                sink.frame(sequence++, frame.getData(), resumed);
                if (!played) {
                    played = true;
                    sink.playing();
                }
                nextNanos += AudibleClock.FRAME_NANOS;
                long sleep = nextNanos - System.nanoTime();
                if (sleep > 0) LockSupport.parkNanos(sleep);
            }
            return played;
        } finally {
            player.destroy();
        }
    }

    private static AudioFrame next(AudioPlayer player) throws InterruptedException {
        try {
            return player.provide(AudibleClock.FRAME_NANOS, TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            return null;
        }
    }

    private AudioTrack track(ScreenedHttp.Response opened) {
        AudioTrackInfo info = new AudioTrackInfo("", "", Long.MAX_VALUE, url, true, url);
        return aac(opened.headers()) ? new AdtsAudioTrack(info, opened.body())
                : new Mp3AudioTrack(info, new NonSeekableInputStream(opened.body()));
    }

    static boolean aac(Map<String, String> headers) {
        for (Map.Entry<String, String> header : headers.entrySet()) {
            if (!"content-type".equalsIgnoreCase(header.getKey()) || header.getValue() == null) continue;
            String type = header.getValue().toLowerCase(Locale.ROOT);
            return type.startsWith("audio/aac") || type.startsWith("audio/x-aac");
        }
        return false;
    }

    // Built on the first stream this game opens, never on a game that hears no station.
    private static final class Decoders {
        static final AudioPlayerManager MANAGER = make();

        private static AudioPlayerManager make() {
            DefaultAudioPlayerManager manager = new DefaultAudioPlayerManager();
            manager.getConfiguration().setOutputFormat(StandardAudioDataFormats.DISCORD_PCM_S16_LE);
            // The game is not told the server's choice, so it converts at the default.
            manager.getConfiguration().setResamplingQuality(Resampling.DEFAULT);
            return manager;
        }
    }
}
