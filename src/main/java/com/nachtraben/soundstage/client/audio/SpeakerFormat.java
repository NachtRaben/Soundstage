package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.core.PcmHandoff;
import com.nachtraben.soundstage.core.acoustics.AirFilter;
import com.nachtraben.soundstage.engine.EngineCaps;
import com.nachtraben.soundstage.mixin.client.OpenAlUtilInvoker;
import org.lwjgl.openal.EXTFloat32;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteOrder;
import javax.sound.sampled.AudioFormat;

// What a speaker's stream hands its engine source: float where the device takes it, so sound over full scale reaches
// the mixer and the game's own output limiter, else 16-bit.
public final class SpeakerFormat {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    // The air filter's table is fitted at the rate speakers stream at.
    private static final float RATE = (float) AirFilter.RATE;
    private static final AudioFormat FLOAT32 = new AudioFormat(AudioFormat.Encoding.PCM_FLOAT, RATE, 32, 1,
            PcmHandoff.FLOAT32.bytesPerSample(), RATE, PcmHandoff.FLOAT32.order() == ByteOrder.BIG_ENDIAN);
    private static final AudioFormat PCM16 = new AudioFormat(RATE, 16, 1, true, false);

    private static volatile PcmHandoff chosen;
    private static volatile EngineCaps caps;
    private static volatile boolean unknownLogged;

    private SpeakerFormat() {
    }

    // At the end of each sound-engine start, before any stream is made for it.
    public static void engineStarted() {
        chosen = choose();
        unknownLogged = false;
        if (JitterAudioStream.startsByDeviceClock(caps)) {
            LOGGER.info("speakers start together by the sound device's clock, {} ms ahead",
                    JitterAudioStream.joinStartLeadNanos(caps) / 1_000_000L);
        } else {
            LOGGER.info("the sound engine can't start speakers by the device's clock, so a speaker "
                    + "joining a playing group restarts the group");
        }
    }

    // What the running sound engine supports, read once at its start; null before any start or when it couldn't be.
    static EngineCaps caps() {
        return caps;
    }

    private static PcmHandoff choose() {
        EngineCaps caps;
        try {
            caps = EngineCaps.read();
            SpeakerFormat.caps = caps;
        } catch (RuntimeException | LinkageError e) {
            SpeakerFormat.caps = null;
            LOGGER.warn("the sound device could not be asked what it supports ({}), so a speaker louder "
                    + "than full scale clips", e.toString());
            return PcmHandoff.PCM16;
        }
        if (!caps.float32()) {
            LOGGER.warn("this sound device takes no float sound, so a speaker louder than full scale "
                    + "clips");
            return PcmHandoff.PCM16;
        }
        if (!gameTakesFloat()) {
            LOGGER.warn("the game's sound format check does not take float sound, perhaps changed by "
                    + "another mod, so a speaker louder than full scale clips");
            return PcmHandoff.PCM16;
        }
        return PcmHandoff.FLOAT32;
    }

    // Asked through the game's own check, so another mod that replaces it is seen before any stream relies on it.
    private static boolean gameTakesFloat() {
        try {
            return OpenAlUtilInvoker.soundstage$audioFormatToOpenAl(FLOAT32) == EXTFloat32.AL_FORMAT_MONO_FLOAT32;
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    static PcmHandoff handoff() {
        PcmHandoff known = chosen;
        if (known != null) return known;
        if (!unknownLogged) {
            unknownLogged = true;
            LOGGER.warn("a speaker started before the sound engine was known, so it uses 16-bit sound");
        }
        return PcmHandoff.PCM16;
    }

    static AudioFormat audioFormat(PcmHandoff handoff) {
        return handoff.isFloat32() ? FLOAT32 : PCM16;
    }

    // Only the one float format a speaker's stream declares; any other float stream is left to the game's own code.
    public static boolean isSpeakerFloat(AudioFormat format) {
        return AudioFormat.Encoding.PCM_FLOAT.equals(format.getEncoding())
                && format.getChannels() == FLOAT32.getChannels()
                && format.getSampleSizeInBits() == FLOAT32.getSampleSizeInBits()
                && format.getFrameSize() == FLOAT32.getFrameSize()
                && format.getSampleRate() == FLOAT32.getSampleRate()
                && format.getFrameRate() == FLOAT32.getFrameRate()
                && format.isBigEndian() == FLOAT32.isBigEndian();
    }
}
