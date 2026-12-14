package com.nachtraben.soundstage.block;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public record PortableSpeakerState(
        String currentTrackData,
        long currentTrackPosition,
        List<String> queueData,
        boolean queueResumes,
        int volume,
        int loopMode,
        boolean shuffle,
        boolean levelling,
        boolean locked,
        Optional<UUID> owner,
        String audioLanguage) {

    public static final Codec<PortableSpeakerState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.optionalFieldOf("current_track", "").forGetter(PortableSpeakerState::currentTrackData),
            Codec.LONG.optionalFieldOf("track_position", 0L).forGetter(PortableSpeakerState::currentTrackPosition),
            Codec.STRING.listOf().optionalFieldOf("queue", List.of()).forGetter(PortableSpeakerState::queueData),
            Codec.BOOL.optionalFieldOf("queue_resumes", false).forGetter(PortableSpeakerState::queueResumes),
            Codec.INT.optionalFieldOf("volume", IAudioReceiver.DEFAULT_VOLUME).forGetter(PortableSpeakerState::volume),
            Codec.INT.optionalFieldOf("loop_mode", 0).forGetter(PortableSpeakerState::loopMode),
            Codec.BOOL.optionalFieldOf("shuffle", false).forGetter(PortableSpeakerState::shuffle),
            Codec.BOOL.optionalFieldOf("levelling", false).forGetter(PortableSpeakerState::levelling),
            Codec.BOOL.optionalFieldOf("locked", false).forGetter(PortableSpeakerState::locked),
            UUIDUtil.CODEC.optionalFieldOf("owner").forGetter(PortableSpeakerState::owner),
            Codec.STRING.optionalFieldOf("audio_language", "").forGetter(PortableSpeakerState::audioLanguage)
    ).apply(instance, PortableSpeakerState::new));

    public static PortableSpeakerState fresh(UUID owner) {
        return new PortableSpeakerState("", 0L, List.of(), false, IAudioReceiver.DEFAULT_VOLUME,
                0, false, false, false, Optional.ofNullable(owner), "");
    }

    public boolean hasMedia() {
        return !currentTrackData.isEmpty() || !queueData.isEmpty();
    }

    public void applyTo(ReceiverState target) {
        target.setCurrentTrackData(currentTrackData);
        target.setCurrentTrackPosition(Math.max(0L, currentTrackPosition));
        target.setQueueData(queueData);
        target.setQueueResumes(queueResumes);
        target.setVolume(volume);
        target.setLoopMode(loopMode);
        target.setShuffle(shuffle);
        target.setLevelling(levelling);
        target.setLocked(locked);
        owner.ifPresent(target::setOwnerUUID);
        target.setAudioLanguage(audioLanguage.isEmpty() ? null : audioLanguage);
    }

    public static PortableSpeakerState capture(ReceiverState source, int maxQueue) {
        List<String> queue = source.queueData();
        List<String> kept = queue.size() > maxQueue ? queue.subList(0, Math.max(0, maxQueue)) : queue;
        String language = source.audioLanguage();
        return new PortableSpeakerState(
                source.currentTrackData() == null ? "" : source.currentTrackData(),
                Math.max(0L, source.currentTrackPosition()),
                List.copyOf(kept),
                source.queueResumes(),
                source.volume(),
                source.loopMode(),
                source.shuffle(),
                source.levelling(),
                source.locked(),
                Optional.ofNullable(source.ownerUUID()),
                language == null ? "" : language);
    }
}
