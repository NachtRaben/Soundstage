package com.nachtraben.soundstage.core.video;

import com.sedmelluq.discord.lavaplayer.container.flac.FlacStreamInfo;
import com.sedmelluq.discord.lavaplayer.container.flac.frame.FlacFrameReader;
import com.sedmelluq.discord.lavaplayer.filter.AudioPipeline;
import com.sedmelluq.discord.lavaplayer.filter.AudioPipelineFactory;
import com.sedmelluq.discord.lavaplayer.filter.PcmFormat;
import com.sedmelluq.discord.lavaplayer.natives.aac.AacDecoder;
import com.sedmelluq.discord.lavaplayer.natives.mp3.Mp3Decoder;
import com.sedmelluq.discord.lavaplayer.natives.opus.OpusDecoder;
import com.sedmelluq.discord.lavaplayer.natives.vorbis.VorbisDecoder;
import com.sedmelluq.discord.lavaplayer.tools.io.BitStreamReader;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioProcessingContext;
import dev.armadeus.armaweave.media.AudioData;
import dev.armadeus.armaweave.media.AudioDecoder;
import dev.armadeus.armaweave.media.AudioDecoderConfig;
import dev.armadeus.armaweave.media.Codec;
import dev.armadeus.armaweave.media.EncodedChunk;
import dev.armadeus.armaweave.media.container.MediaTrack;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

// A demuxed sound decoded in the server by LavaPlayer, or the media module for AC-3, E-AC-3, DTS,
// TrueHD and multichannel Opus; five or more channels also feed the 5.1 tap from the same samples.
public final class ModuleSound {

    // LavaPlayer's AAC decoder hands its sound out this much late: its limiter's attack time, measured at 48 kHz.
    public static final long AAC_DECODER_DELAY_MILLIS = 15;

    private static final int SILENCE_RATE = 48_000;
    private static final int OPUS_RATE = 48_000;
    private static final long PACKET_NANOS = 20_000_000L;

    // Opens one of the media module's audio decoders, which run in its decoder process.
    @FunctionalInterface
    public interface Decoders {
        AudioDecoder open(AudioDecoderConfig config) throws IOException;
    }

    private ModuleSound() {
    }

    // track null plays silence, for a picture with no sound; tap null when no receiver wants 5.1.
    public static ModuleFeed.Sound open(AudioProcessingContext context, MediaTrack track, SurroundTap tap,
                                        Decoders decoders) throws IOException {
        RunOutput output = new RunOutput(context);
        ModuleFeed.Sound first = track == null ? new Silence(new Out(output, null))
                : decoder(output, track, tap, decoders);
        return new Following(output, tap, decoders, track, first);
    }

    private static ModuleFeed.Sound decoder(RunOutput output, MediaTrack track, SurroundTap tap, Decoders decoders)
            throws IOException {
        if (!ModuleSoundFormats.reads(track)) {
            throw new IOException(track.codec + " sound is not read inside the server");
        }
        if (ModuleSoundFormats.isPcm(track)) return new Pcm(new Out(output, tap), track);
        return switch (track.codecId) {
            case AAC -> new Aac(new Out(output, tap), aacConfig(track.config, track.channels));
            case MP3 -> new Mp3(new Out(output, tap));
            case FLAC -> new Flac(new Out(output, tap), flacInfo(track.config));
            case OPUS -> track.channels <= 2 ? new Opus(new Out(output, tap), Math.max(1, track.channels))
                    : new ByModule(new Out(output, tap), decoders, track);
            case AC3, EAC3, DTS, TRUEHD, MP2, WMA1, WMA2, WMAPRO, ALAC, PCM ->
                    new ByModule(new Out(output, tap), decoders, track);
            case VORBIS -> track.channels <= 2 ? new Vorbis(new Out(output, tap), track.config)
                    : new ByModule(new Out(output, tap), decoders, track);
            default -> throw new IOException(track.codec + " sound is not read inside the server");
        };
    }

    // What the media module is asked to open for a track it decodes; also what a server asks whether it can.
    public static AudioDecoderConfig moduleConfig(MediaTrack track) {
        boolean opus = track.codecId == Codec.OPUS;
        return AudioDecoderConfig.builder().codec(track.codecId).codecString(opus ? "opus" : track.codec)
                .description(opus ? withoutPreSkip(track.config) : track.config)
                .sampleRate(opus ? OPUS_RATE : track.sampleRate).channels(track.channels).build();
    }

    // The priming an OpusHead declares: its pre-skip, in samples at 48 kHz.
    static long preSkipNanos(byte[] head) {
        if (head == null || head.length < 12) return 0;
        int samples = (head[10] & 0xff) | (head[11] & 0xff) << 8;
        return samples * 1_000_000_000L / OPUS_RATE;
    }

    // An OpusHead whose pre-skip is zero: the module's decoder would drop it at every start, a seek's too, and the
    // run already drops the priming the file declares, as it does for every decoder.
    static byte[] withoutPreSkip(byte[] head) {
        if (head == null || head.length < 12) return head;
        byte[] copy = head.clone();
        copy[10] = 0;
        copy[11] = 0;
        return copy;
    }

    // LavaPlayer's AAC decoder takes 8 bytes at most (YouTube pads its 2 to 16); a layout given by a program config
    // element, as ffmpeg writes 5.1(side), is restated as the standard layout of as many channels, made the same way.
    static byte[] aacConfig(byte[] config, int channels) {
        if (config == null || config.length < 2) return config;
        int objectType = (config[0] & 0xff) >> 3;
        int rateIndex = ((config[0] & 7) << 1) | ((config[1] & 0xff) >> 7);
        int layout = (config[1] >> 3) & 0x0f;
        if (layout == 0 && objectType != 31 && rateIndex != 15 && channels >= 1 && channels <= 8 && channels != 7) {
            return new byte[]{config[0], (byte) ((config[1] & 0x80) | ((channels == 8 ? 7 : channels) << 3))};
        }
        return config.length <= 8 ? config : Arrays.copyOf(config, 8);
    }

    // Matroska's CodecPrivate starts with "fLaC"; MP4's dfLa holds the metadata blocks alone. STREAMINFO is first.
    static FlacStreamInfo flacInfo(byte[] config) throws IOException {
        int at = config != null && config.length >= 4
                && "fLaC".equals(new String(config, 0, 4, StandardCharsets.US_ASCII)) ? 4 : 0;
        if (config == null || config.length < at + 4 + FlacStreamInfo.LENGTH || (config[at] & 0x7f) != 0) {
            throw new IOException("the FLAC setup has no stream information");
        }
        return new FlacStreamInfo(Arrays.copyOfRange(config, at + 4, at + 4 + FlacStreamInfo.LENGTH), false);
    }

    // Where a decoder's PCM goes: up to two channels straight to LavaPlayer's pipeline; more are mixed to stereo
    // there and folded to 5.1 for the tap, from the same samples, so the two stay aligned.
    private static final class Out {
        private final RunOutput output;
        private final SurroundTap tap;
        private AudioPipeline pipeline;
        private int channels;
        private int rate;
        private short[] stereo = new short[0];
        private short[] zeros = new short[0];
        private short[] marked = new short[0];
        private int markedFrames;
        private boolean starting;
        private long fromMillis;
        private long clearNanos;
        private long heardNanos;
        private long frontNanos;
        private long cutNanos;
        private long skip;
        private long written;

        Out(RunOutput output, SurroundTap tap) {
            this.output = output;
            this.tap = tap;
        }

        // The sound goes on in the frame the run's sound reached; the decoder's first sound is at heardNanos. Silence
        // fills the way to it from where the last sound ended, and what the decoder has before that end is dropped.
        void start(long startNanos, long heardNanos) {
            starting = true;
            fromMillis = output.frameAt(Math.floorDiv(startNanos, 1_000_000L));
            clearNanos = output.soundEnd(startNanos);
            this.heardNanos = heardNanos;
            frontNanos = 0;
            cutNanos = 0;
            markedFrames = 0;
            skip = 0;
            written = 0;
        }

        void format(int channels, int rate) {
            if (pipeline != null) return;
            this.channels = channels;
            this.rate = rate;
            pipeline = AudioPipelineFactory.create(output.context(), new PcmFormat(Math.min(2, channels), rate));
        }

        // The next sample's sound loses frontNanos at its start and endNanos at its end, as its container marks.
        void sample(long frontNanos, long endNanos) throws InterruptedException {
            finish();
            this.frontNanos += frontNanos;
            cutNanos = endNanos;
        }

        // Zeros for this long, in the decoder's own format.
        void silence(long millis) throws InterruptedException {
            if (starting) begin();
            zeros(frames(millis * 1_000_000L), true);
        }

        // Interleaved frames from the buffer's position to its limit.
        void pcm(ShortBuffer in) throws InterruptedException {
            if (starting) begin();
            skip += frames(frontNanos);
            frontNanos = 0;
            if (cutNanos == 0) {
                decoded(in);
                return;
            }
            int samples = in.remaining();
            if (marked.length < markedFrames * channels + samples) {
                marked = Arrays.copyOf(marked, markedFrames * channels + samples);
            }
            in.get(marked, markedFrames * channels, samples);
            markedFrames += samples / channels;
        }

        // The pipeline's frames start on the run's frame: zeros up to where the last sound ended go to it alone,
        // then zeros to this sound's first on both outputs.
        private void begin() throws InterruptedException {
            starting = false;
            pipeline.seekPerformed(fromMillis, fromMillis);
            long from = fromMillis * 1_000_000L, clear = Math.max(from, clearNanos), keep = Math.max(clear, heardNanos);
            int padded = frames(clear - from);
            zeros(padded, false);
            if (tap != null) tap.start(clear);
            zeros(frames(keep - from) - padded, true);
            skip = frames(keep - heardNanos);
        }

        // A marked sample is whole: its frames go on less the end its container cut.
        private void finish() throws InterruptedException {
            if (cutNanos == 0) return;
            int kept = Math.max(0, markedFrames - frames(cutNanos));
            cutNanos = 0;
            markedFrames = 0;
            decoded(ShortBuffer.wrap(marked, 0, kept * channels));
        }

        private void decoded(ShortBuffer in) throws InterruptedException {
            int dropped = (int) Math.min(skip, in.remaining() / channels);
            skip -= dropped;
            in.position(in.position() + dropped * channels);
            put(in);
        }

        private void zeros(int frames, boolean tapped) throws InterruptedException {
            int width = tapped ? channels : Math.min(2, channels);
            if (frames <= 0) return;
            if (zeros.length < frames * width) zeros = new short[frames * width];
            if (tapped) {
                put(ShortBuffer.wrap(zeros, 0, frames * width));
            } else {
                pipeline.process(zeros, 0, frames * width);
                written += frames;
            }
        }

        private void put(ShortBuffer in) throws InterruptedException {
            int frames = in.remaining() / channels;
            if (frames == 0) return;
            written += frames;
            if (channels <= 2) {
                pipeline.process(in);
                return;
            }
            if (stereo.length < frames * 2) stereo = new short[frames * 2];
            if (tap != null) tap.write(in, channels, rate);
            Downmix.toStereo(in, channels, stereo);
            pipeline.process(stereo, 0, frames * 2);
        }

        private int frames(long nanos) {
            return nanos <= 0 ? 0 : (int) ((nanos * rate + 500_000_000L) / 1_000_000_000L);
        }

        // The sound ends here: the run keeps the frame it ends in, for the next sound to start in.
        void flush() throws InterruptedException {
            if (pipeline == null) return;
            finish();
            if (starting) return;
            output.ending();
            pipeline.flush();
            output.ended(fromMillis * 1_000_000L + written * 1_000_000_000L / rate);
        }

        void close() {
            if (pipeline != null) pipeline.close();
        }
    }

    private abstract static class Direct implements ModuleFeed.Sound {
        private ByteBuffer direct = ByteBuffer.allocateDirect(1 << 14);

        ByteBuffer direct(byte[] data) {
            if (direct.capacity() < data.length) {
                direct = ByteBuffer.allocateDirect(Integer.highestOneBit(data.length) << 1);
            }
            direct.clear();
            direct.put(data).flip();
            return direct;
        }
    }

    private static final class Aac extends Direct {
        private final Out out;
        private final byte[] config;
        private AacDecoder decoder;
        private ShortBuffer output;

        Aac(Out out, byte[] config) {
            this.out = out;
            this.config = config;
        }

        @Override
        public void start(long startNanos, long firstNanos) {
            out.start(startNanos, firstNanos);
        }

        @Override
        public void sample(byte[] data, long frontNanos, long endNanos) throws InterruptedException {
            out.sample(frontNanos, endNanos);
            if (decoder == null) {
                decoder = new AacDecoder();
                if (decoder.configure(config) != 0) {
                    throw new IllegalStateException("the AAC sound's setup is not valid");
                }
            }
            decoder.fill(direct(data));
            if (output == null) {
                AacDecoder.StreamInfo info = decoder.resolveStreamInfo();
                if (info == null) return;
                out.format(info.channels, info.sampleRate);
                output = ByteBuffer.allocateDirect(info.frameSize * info.channels * 2).order(ByteOrder.nativeOrder())
                        .asShortBuffer();
            }
            while (decoder.decode(output, false)) {
                out.pcm(output);
                output.clear();
            }
        }

        @Override
        public long delayMillis() {
            return AAC_DECODER_DELAY_MILLIS;
        }

        // A flush ends the stream: what follows a hole opens a decoder as the run's start did, whose reading of the
        // stream's format takes its first packet, so the sound after it keeps the delay the pictures were told.
        @Override
        public void flush() throws InterruptedException {
            out.flush();
            if (decoder != null) decoder.close();
            decoder = null;
            output = null;
        }

        @Override
        public void close() {
            out.close();
            if (decoder != null) decoder.close();
        }
    }

    private static final class Mp3 extends Direct {
        private static final ByteBuffer NOTHING = ByteBuffer.allocateDirect(0);
        private final Out out;
        private final Mp3Decoder decoder = new Mp3Decoder();
        private ShortBuffer output;
        private int channels;
        private int frameSamples;

        Mp3(Out out) {
            this.out = out;
        }

        @Override
        public void start(long startNanos, long firstNanos) {
            out.start(startNanos, firstNanos);
        }

        @Override
        public void sample(byte[] data, long frontNanos, long endNanos) throws InterruptedException {
            out.sample(frontNanos, endNanos);
            boolean header = data.length >= Mp3Decoder.HEADER_SIZE && Mp3Decoder.isValidFrame(data, 0);
            if (output == null) {
                if (!header) return;
                channels = Mp3Decoder.getFrameChannelCount(data, 0);
                out.format(channels, Mp3Decoder.getFrameSampleRate(data, 0));
                output = ByteBuffer.allocateDirect((int) Mp3Decoder.MPEG1_SAMPLES_PER_FRAME * channels * 2)
                        .order(ByteOrder.nativeOrder()).asShortBuffer();
            }
            if (header) frameSamples = (int) Mp3Decoder.getSamplesPerFrame(data, 0) * channels;
            ByteBuffer in = direct(data);
            // Room for one frame exactly: given more, mpg123 reports wanting input and the decoded frame is lost.
            while (decoder.decode(in, (ShortBuffer) output.clear().limit(frameSamples)) > 0) {
                out.pcm(output);
                in = NOTHING;
            }
        }

        @Override
        public void flush() throws InterruptedException {
            out.flush();
        }

        @Override
        public void close() {
            out.close();
            decoder.close();
        }
    }

    private static final class Flac implements ModuleFeed.Sound {
        private final Out out;
        private final FlacStreamInfo info;
        private final int[][] raw;
        private final short[][] planar;
        private final int[] scratch = new int[FlacFrameReader.TEMPORARY_BUFFER_SIZE];
        private final short[] interleaved;
        private final ShortBuffer view;

        Flac(Out out, FlacStreamInfo info) {
            this.out = out;
            this.info = info;
            int channels = info.channelCount;
            raw = new int[channels][info.maximumBlockSize];
            planar = new short[channels][info.maximumBlockSize];
            interleaved = new short[channels * info.maximumBlockSize];
            view = ShortBuffer.wrap(interleaved);
            out.format(channels, info.sampleRate);
        }

        @Override
        public void start(long startNanos, long firstNanos) {
            out.start(startNanos, firstNanos);
        }

        @Override
        public void sample(byte[] data, long frontNanos, long endNanos) throws InterruptedException {
            out.sample(frontNanos, endNanos);
            ByteArrayInputStream in = new ByteArrayInputStream(data);
            int samples;
            try {
                samples = FlacFrameReader.readFlacFrame(in, new BitStreamReader(in), info, raw, planar, scratch);
            } catch (IOException e) {
                throw new IllegalStateException("a FLAC frame could not be read", e);
            }
            int channels = info.channelCount;
            for (int s = 0; s < samples; s++) {
                for (int c = 0; c < channels; c++) interleaved[s * channels + c] = planar[c][s];
            }
            view.clear().limit(samples * channels);
            out.pcm(view);
        }

        @Override
        public void flush() throws InterruptedException {
            out.flush();
        }

        @Override
        public void close() {
            out.close();
        }
    }

    // Little-endian PCM of 16 or 24 bits, as a WAV file holds it; 24 bits keep their top 16.
    private static final class Pcm implements ModuleFeed.Sound {
        private final Out out;
        private final int channels;
        private final int bytes;
        private short[] pcm = new short[0];
        private ShortBuffer view = ShortBuffer.wrap(pcm);

        Pcm(Out out, MediaTrack track) {
            this.out = out;
            this.channels = track.channels;
            this.bytes = SoundFileDemuxer.PCM_S24.equals(track.codec) ? 3 : 2;
            out.format(channels, track.sampleRate);
        }

        @Override
        public void start(long startNanos, long firstNanos) {
            out.start(startNanos, firstNanos);
        }

        @Override
        public void sample(byte[] data, long frontNanos, long endNanos) throws InterruptedException {
            out.sample(frontNanos, endNanos);
            int samples = data.length / bytes / channels * channels;
            if (pcm.length < samples) {
                pcm = new short[samples];
                view = ShortBuffer.wrap(pcm);
            }
            for (int s = 0, at = bytes - 2; s < samples; s++, at += bytes) {
                pcm[s] = (short) ((data[at] & 0xff) | (data[at + 1] << 8));
            }
            view.clear().limit(samples);
            out.pcm(view);
        }

        @Override
        public void flush() throws InterruptedException {
            out.flush();
        }

        @Override
        public void close() {
            out.close();
        }
    }

    // LavaPlayer's Opus decoder, called as the others are: its packet router stamps the first packet's sound a packet
    // late, having counted that packet before it opened the decoder.
    private static final class Opus extends Direct {
        // The longest packet Opus codes: 120 ms.
        private static final int MAX_PACKET_SAMPLES = OPUS_RATE / 1000 * 120;
        private final Out out;
        private final OpusDecoder decoder;
        private final ShortBuffer output;

        Opus(Out out, int channels) {
            this.out = out;
            this.decoder = new OpusDecoder(OPUS_RATE, channels);
            this.output = ByteBuffer.allocateDirect(MAX_PACKET_SAMPLES * channels * 2).order(ByteOrder.nativeOrder())
                    .asShortBuffer();
            out.format(channels, OPUS_RATE);
        }

        @Override
        public void start(long startNanos, long firstNanos) {
            out.start(startNanos, firstNanos);
        }

        @Override
        public void sample(byte[] data, long frontNanos, long endNanos) throws InterruptedException {
            out.sample(frontNanos, endNanos);
            // A packet whose header states no length, or more than Opus codes, is skipped, as the router did.
            if (OpusDecoder.getPacketFrameSize(OPUS_RATE, data, 0, data.length) == 0) return;
            decoder.decode(direct(data), output);
            out.pcm(output);
        }

        @Override
        public void flush() throws InterruptedException {
            out.flush();
        }

        @Override
        public void close() {
            out.close();
            decoder.close();
        }
    }

    // A sound the media module decodes in its decoder process; every one of its decoders hands over WAV order.
    private static final class ByModule implements ModuleFeed.Sound {
        private final Out out;
        private final AudioDecoder decoder;
        private final String codec;
        private int channels;
        private short[] pcm = new short[0];
        private ShortBuffer view = ShortBuffer.wrap(pcm);
        private long packets;

        private final boolean vorbis;

        ByModule(Out out, Decoders decoders, MediaTrack track) throws IOException {
            this.out = out;
            this.codec = track.codecId.name();
            this.vorbis = track.codecId == Codec.VORBIS;
            this.decoder = decoders.open(moduleConfig(track));
        }

        @Override
        public void start(long startNanos, long firstNanos) {
            out.start(startNanos, firstNanos);
        }

        @Override
        public boolean firstPacketSilent() {
            return vorbis && packets == 0;
        }

        // The stamps only keep the decoder's input in order; what it gives back is written as it comes. The module's
        // decoder cuts each chunk's marked front and end itself, its output coming after the chunk that made it.
        @Override
        public void sample(byte[] data, long frontNanos, long endNanos) throws InterruptedException {
            decoder.decode(EncodedChunk.builder().data(data).ptsNanos(packets++ * PACKET_NANOS).key(true)
                    .discardStartNanos(frontNanos).discardEndNanos(endNanos).build());
            drain();
        }

        private void drain() throws InterruptedException {
            AudioData block;
            while ((block = decoder.poll()) != null) write(block);
            if (!decoder.alive()) {
                throw new IllegalStateException("the " + codec + " sound could not be decoded: " + decoder.failure());
            }
        }

        private void write(AudioData block) throws InterruptedException {
            int frames = block.frames();
            int from = block.channels();
            if (channels == 0) {
                channels = from;
                out.format(channels, block.sampleRate());
            } else if (from != channels) {
                throw new IllegalStateException("the " + codec + " decoder went from " + channels + " to " + from
                        + " channels");
            }
            if (pcm.length < frames * channels) {
                pcm = new short[frames * channels];
                view = ShortBuffer.wrap(pcm);
            }
            ByteBuffer bytes = ByteBuffer.wrap(block.pcm()).order(ByteOrder.LITTLE_ENDIAN);
            boolean floats = block.format() == AudioData.Format.F32;
            for (int f = 0; f < frames; f++) {
                for (int c = 0; c < channels; c++) {
                    int at = f * channels + c;
                    pcm[at] = floats ? toShort(bytes.getFloat(at * 4)) : bytes.getShort(at * 2);
                }
            }
            view.clear().limit(frames * channels);
            out.pcm(view);
        }

        // A flush ends the stream: what follows a hole starts afresh, as after a seek.
        @Override
        public void flush() throws InterruptedException {
            decoder.flush();
            drain();
            decoder.reset();
            packets = 0;
            out.flush();
        }

        @Override
        public void close() {
            decoder.close();
            out.close();
        }
    }

    private static short toShort(float sample) {
        return (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(sample * 32767f)));
    }

    private static final class Vorbis extends Direct {
        private final Out out;
        private final byte[] info;
        private final byte[] setup;
        private VorbisDecoder decoder;
        private float[][] pcm;
        private short[] interleaved = new short[0];
        private ShortBuffer view = ShortBuffer.wrap(interleaved);
        private boolean fed;

        Vorbis(Out out, byte[] headers) throws IOException {
            byte[][] packets = XiphLacing.split(headers);
            if (packets.length != 3 || packets[0].length < 16) throw new IOException("the Vorbis setup is not valid");
            this.out = out;
            this.info = packets[0];
            this.setup = packets[2];
            open();
            out.format(pcm.length, ByteBuffer.wrap(info, 12, 4).order(ByteOrder.LITTLE_ENDIAN).getInt());
        }

        private void open() {
            decoder = new VorbisDecoder();
            decoder.initialise(ByteBuffer.allocateDirect(info.length).put(info).flip(),
                    ByteBuffer.allocateDirect(setup.length).put(setup).flip());
            pcm = new float[decoder.getChannelCount()][4096];
            fed = false;
        }

        @Override
        public void start(long startNanos, long firstNanos) {
            out.start(startNanos, firstNanos);
        }

        @Override
        public boolean firstPacketSilent() {
            return !fed;
        }

        @Override
        public void sample(byte[] data, long frontNanos, long endNanos) throws InterruptedException {
            out.sample(frontNanos, endNanos);
            fed = true;
            decoder.input(direct(data));
            int count;
            while ((count = decoder.output(pcm)) > 0) write(count);
        }

        private void write(int count) throws InterruptedException {
            int channels = pcm.length;
            if (interleaved.length < count * channels) {
                interleaved = new short[count * channels];
                view = ShortBuffer.wrap(interleaved);
            }
            for (int s = 0; s < count; s++) {
                for (int c = 0; c < channels; c++) interleaved[s * channels + c] = toShort(pcm[c][s]);
            }
            view.clear().limit(count * channels);
            out.pcm(view);
        }

        // A flush ends the stream: what follows a hole starts a fresh decoder, whose first packet primes the next.
        @Override
        public void flush() throws InterruptedException {
            out.flush();
            decoder.close();
            open();
        }

        @Override
        public void close() {
            out.close();
            decoder.close();
        }
    }

    // A stream may change its setup part-way, or its sound end before its picture: a decoder for the new setup, or
    // silence, takes over where it changes, on the same timeline. A decoder is kept through a hole in its sound.
    private static final class Following implements ModuleFeed.Sound {
        private final RunOutput output;
        private final SurroundTap tap;
        private final Decoders decoders;
        private ModuleFeed.Sound now;
        private MediaTrack part;
        private ModuleFeed.Sound kept;
        private MediaTrack keptPart;

        Following(RunOutput output, SurroundTap tap, Decoders decoders, MediaTrack part, ModuleFeed.Sound first) {
            this.output = output;
            this.tap = tap;
            this.decoders = decoders;
            this.part = part;
            this.now = first;
        }

        @Override
        public void start(long startNanos, long firstNanos) throws InterruptedException {
            now.start(startNanos, firstNanos);
        }

        @Override
        public void sample(byte[] data, long frontNanos, long endNanos) throws InterruptedException {
            now.sample(data, frontNanos, endNanos);
        }

        @Override
        public void silence(int millis) throws InterruptedException {
            now.silence(millis);
        }

        @Override
        public long delayMillis() {
            return now.delayMillis();
        }

        @Override
        public boolean firstPacketSilent() {
            return now.firstPacketSilent();
        }

        @Override
        public void flush() throws InterruptedException {
            now.flush();
            output.release();
        }

        @Override
        public void setup(MediaTrack next) throws IOException, InterruptedException {
            ModuleFeed.Sound last = now;
            if (next == null) {
                if (part == null) return;
                last.flush();
                kept = last;
                keptPart = part;
                now = new Silence(new Out(output, null));
            } else {
                boolean resumes = kept != null && ModuleFeed.sameSetup(next, keptPart);
                now = resumes ? kept : decoder(output, next, tap, decoders);
                if (!resumes && kept != null) kept.close();
                kept = null;
                keptPart = null;
                try {
                    last.flush();
                } finally {
                    last.close();
                }
            }
            part = next;
        }

        @Override
        public void close() {
            now.close();
            if (kept != null) kept.close();
        }
    }

    // Silence for as long as the run asks, on the run's frames as a sound's would be.
    private static final class Silence implements ModuleFeed.Sound {
        private final Out out;

        Silence(Out out) {
            this.out = out;
            out.format(2, SILENCE_RATE);
        }

        @Override
        public void start(long startNanos, long firstNanos) {
            out.start(startNanos, firstNanos);
        }

        @Override
        public void sample(byte[] data, long frontNanos, long endNanos) {
        }

        @Override
        public void silence(int millis) throws InterruptedException {
            out.silence(millis);
        }

        @Override
        public void flush() throws InterruptedException {
            out.flush();
        }

        @Override
        public void close() {
            out.close();
        }
    }
}
