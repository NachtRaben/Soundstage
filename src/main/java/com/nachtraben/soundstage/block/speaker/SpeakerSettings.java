package com.nachtraben.soundstage.block.speaker;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.nachtraben.soundstage.core.ChannelMode;
import dev.armadeus.armalib.platform.block.SaveView;
import io.netty.buffer.ByteBuf;
import net.minecraft.util.Mth;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

public record SpeakerSettings(ChannelMode channelMode, float pitch, float yawOffset,
                              int delayMs, int volumePercent, boolean mirrored) {

    public SpeakerSettings(ChannelMode channelMode, float pitch, float yawOffset,
                           int delayMs, int volumePercent) {
        this(channelMode, pitch, yawOffset, delayMs, volumePercent, false);
    }

    public static final Codec<SpeakerSettings> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("channel_mode").forGetter(s -> s.channelMode().name()),
            Codec.FLOAT.fieldOf("pitch").forGetter(SpeakerSettings::pitch),
            Codec.FLOAT.fieldOf("yaw_offset").forGetter(SpeakerSettings::yawOffset),
            Codec.INT.fieldOf("delay_ms").forGetter(SpeakerSettings::delayMs),
            Codec.INT.fieldOf("volume_percent").forGetter(SpeakerSettings::volumePercent),
            Codec.BOOL.optionalFieldOf("mirrored", false).forGetter(SpeakerSettings::mirrored)
    ).apply(instance, (mode, pitch, yaw, delay, volume, mirrored) ->
            new SpeakerSettings(parseMode(mode), pitch, yaw, delay, volume, mirrored)));

    public static final StreamCodec<ByteBuf, SpeakerSettings> STREAM_CODEC = StreamCodec.of(
            (buf, s) -> {
                ByteBufCodecs.STRING_UTF8.encode(buf, s.channelMode().name());
                ByteBufCodecs.FLOAT.encode(buf, s.pitch());
                ByteBufCodecs.FLOAT.encode(buf, s.yawOffset());
                ByteBufCodecs.VAR_INT.encode(buf, s.delayMs());
                ByteBufCodecs.VAR_INT.encode(buf, s.volumePercent());
                ByteBufCodecs.BOOL.encode(buf, s.mirrored());
            },
            buf -> new SpeakerSettings(
                    parseMode(ByteBufCodecs.STRING_UTF8.decode(buf)),
                    ByteBufCodecs.FLOAT.decode(buf),
                    ByteBufCodecs.FLOAT.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.BOOL.decode(buf)));

    public SpeakerSettings forItem() {
        return withAim(0.0f, 0.0f);
    }

    public SpeakerSettings withChannelMode(ChannelMode next) {
        return new SpeakerSettings(next, pitch, yawOffset, delayMs, volumePercent, mirrored);
    }

    public SpeakerSettings withDelayMs(int next) {
        return new SpeakerSettings(channelMode, pitch, yawOffset, next, volumePercent, mirrored);
    }

    public SpeakerSettings withVolumePercent(int next) {
        return new SpeakerSettings(channelMode, pitch, yawOffset, delayMs, next, mirrored);
    }

    public SpeakerSettings withAim(float pitch, float yawOffset) {
        return new SpeakerSettings(channelMode, pitch, yawOffset, delayMs, volumePercent, mirrored);
    }

    public void write(SaveView.Writer out, String prefix) {
        out.putString(key(prefix, "channelMode"), channelMode.name());
        out.putFloat(key(prefix, "pitch"), pitch);
        out.putFloat(key(prefix, "yawOffset"), yawOffset);
        out.putInt(key(prefix, "delayMs"), delayMs);
        out.putInt(key(prefix, "volumePercent"), volumePercent);
        if (mirrored) out.putBoolean(key(prefix, "mirrored"), true);
    }

    // A screen saves its docked bar's settings under this prefix.
    public static final String SOUNDBAR_KEYS = "soundbar";

    public static SpeakerSettings readSoundbar(SaveView.Reader in) {
        return read(in, SOUNDBAR_KEYS, SpeakerKind.SOUNDBAR);
    }

    public static SpeakerSettings read(SaveView.Reader in, String prefix, SpeakerKind kind) {
        String storedMode = in.getStringOrNull(key(prefix, "channelMode"));
        ChannelMode mode = storedMode == null ? kind.validModes()[0] : parseMode(storedMode);
        return new SpeakerSettings(mode,
                in.getFloat(key(prefix, "pitch"), 0f),
                in.getFloat(key(prefix, "yawOffset"), 0f),
                in.getInt(key(prefix, "delayMs"), 0),
                in.getInt(key(prefix, "volumePercent"), SpeakerBlockEntity.DEFAULT_VOLUME_PERCENT),
                in.getBoolean(key(prefix, "mirrored"), false)).bounded(kind);
    }

    // Every value a speaker of this kind can hold, so settings from a save or an item never reach a listener unchecked.
    public SpeakerSettings bounded(SpeakerKind kind) {
        return new SpeakerSettings(boundedMode(channelMode, kind), boundedPitch(pitch, kind), boundedYaw(yawOffset),
                boundedDelayMs(delayMs), boundedVolumePercent(volumePercent),
                kind.supportsMirror() && mirrored);
    }

    public static ChannelMode boundedMode(ChannelMode mode, SpeakerKind kind) {
        ChannelMode[] modes = kind.validModes();
        for (ChannelMode valid : modes) {
            if (valid == mode) return mode;
        }
        return modes[0];
    }

    public static float boundedPitch(float pitch, SpeakerKind kind) {
        float limit = kind.maxUserPitch();
        return kind.supportsTilt() ? boundedAngle(pitch, -limit, limit) : 0.0f;
    }

    public static float boundedYaw(float yaw) {
        return boundedAngle(yaw, SpeakerBlockEntity.MIN_YAW_OFFSET, SpeakerBlockEntity.MAX_YAW_OFFSET);
    }

    public static int boundedDelayMs(int delayMs) {
        return Mth.clamp(delayMs, SpeakerBlockEntity.MIN_DELAY_MS, SpeakerBlockEntity.MAX_DELAY_MS);
    }

    public static int boundedVolumePercent(int volumePercent) {
        return Mth.clamp(volumePercent, SpeakerBlockEntity.MIN_VOLUME_PERCENT, SpeakerBlockEntity.MAX_VOLUME_PERCENT);
    }

    public static float boundedAngle(float value, float min, float max) {
        return Float.isFinite(value) ? Mth.clamp(value, min, max) : 0.0f;
    }

    private static String key(String prefix, String name) {
        return prefix.isEmpty() ? name : prefix + Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static ChannelMode parseMode(String name) {
        for (ChannelMode mode : ChannelMode.values()) {
            if (mode.name().equals(name)) return mode;
        }
        return ChannelMode.MONO;
    }
}
