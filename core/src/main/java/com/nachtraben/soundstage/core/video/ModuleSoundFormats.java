package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.Codec;
import dev.armadeus.armaweave.media.container.MediaTrack;

// The sound the server decodes from a demuxed file itself: LavaPlayer's decoders, or the media module's for the rest.
public final class ModuleSoundFormats {

    // Up to 7.1 is mixed to stereo and folded to 5.1 here; LavaPlayer's MP3 and Vorbis decoders take stereo at most.
    public static final int MAX_CHANNELS = 8;

    private ModuleSoundFormats() {
    }

    // A WAV file's PCM has no codec of its own in the media module, only its name.
    public static boolean reads(MediaTrack track) {
        if (isPcm(track)) return track.channels <= MAX_CHANNELS;
        return reads(track.codecId, track.channels);
    }

    public static boolean isPcm(MediaTrack track) {
        return SoundFileDemuxer.PCM_S16.equals(track.codec) || SoundFileDemuxer.PCM_S24.equals(track.codec);
    }

    public static boolean reads(Codec codec, int channels) {
        return switch (codec) {
            case AAC, FLAC, OPUS, VORBIS, AC3, EAC3, DTS, TRUEHD, ALAC, PCM, WMAPRO -> channels <= MAX_CHANNELS;
            case MP2, WMA1, WMA2 -> channels <= 2;
            case MP3 -> channels <= 2;
            default -> false;
        };
    }

    // Decoded by the media module, whose AC-3, E-AC-3, DTS, TrueHD, MPEG-1 Layer II, WMA, ALAC and PCM decoders a
    // server may lack: they come from FFmpeg's libraries. Multichannel Opus and Vorbis use its bundled decoders.
    public static boolean byModule(Codec codec, int channels) {
        return switch (codec) {
            case AC3, EAC3, DTS, TRUEHD, MP2, WMA1, WMA2, WMAPRO, ALAC, PCM -> true;
            case OPUS, VORBIS -> channels > 2;
            default -> false;
        };
    }
}
