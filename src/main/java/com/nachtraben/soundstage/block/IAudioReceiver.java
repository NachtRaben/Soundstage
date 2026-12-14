package com.nachtraben.soundstage.block;

import com.nachtraben.soundstage.audio.link.MemberSource;
import com.nachtraben.soundstage.audio.PortableAudio;
import com.nachtraben.soundstage.audio.ControlRange;
import com.nachtraben.soundstage.core.LockRule;
import com.nachtraben.soundstage.core.dsp.SpeakerCrossovers;
import com.nachtraben.soundstage.core.video.SubtitleChoice;
import dev.armadeus.armalib.platform.Operators;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

public interface IAudioReceiver {
    int MIN_VOLUME = 0;
    int MAX_VOLUME = 200;
    int LAVAPLAYER_MAX_VOLUME = 100;
    int DEFAULT_VOLUME = 50;

    // The server's one rule for using a receiver (ControlReach); a carried speaker only in its holder's hands.
    static boolean withinControlRange(ServerPlayer player, BlockPos pos) {
        if (PortableAudio.isVirtualPos(pos)) {
            return PortableAudio.heldBy(player, pos);
        }
        return ControlRange.allows(player, pos);
    }

    // The state both kinds of receiver keep, and what a change to it does: it is saved, and sent when clients show it.
    ReceiverState receiverState();

    void receiverChanged(boolean sendToClients);

    default String getCurrentTrackData() {
        return receiverState().currentTrackData();
    }

    default void setCurrentTrackData(String data) {
        receiverState().setCurrentTrackData(data);
        receiverChanged(false);
    }

    default long getCurrentTrackPosition() {
        return receiverState().currentTrackPosition();
    }

    default void setCurrentTrackPosition(long position) {
        receiverState().setCurrentTrackPosition(position);
        receiverChanged(false);
    }

    default boolean isQueueResumes() {
        return receiverState().queueResumes();
    }

    default void setQueueResumes(boolean resumes) {
        receiverState().setQueueResumes(resumes);
    }

    default List<String> getQueueData() {
        return receiverState().queueData();
    }

    default void setQueueData(List<String> data) {
        receiverState().setQueueData(data);
        receiverChanged(false);
    }

    boolean isPlaying();

    void setPlaying(boolean playing);

    default int getVolume() {
        return receiverState().volume();
    }

    default void setVolume(int volume) {
        if (receiverState().setVolume(volume)) receiverChanged(true);
    }

    default int getLoopMode() {
        return receiverState().loopMode();
    }

    default void setLoopMode(int mode) {
        if (receiverState().setLoopMode(mode)) receiverChanged(true);
    }

    default boolean isShuffle() {
        return receiverState().shuffle();
    }

    default void setShuffle(boolean shuffle) {
        if (receiverState().setShuffle(shuffle)) receiverChanged(true);
    }

    List<BlockPos> getSpeakers();

    // What it plays through, as the server delivers it.
    MemberSource members();

    default boolean isLocked() {
        return receiverState().locked();
    }

    default void setLocked(boolean locked) {
        if (receiverState().setLocked(locked)) receiverChanged(true);
    }

    default boolean isPictureEnabled() {
        return true;
    }

    default void setPictureEnabled(boolean pictureEnabled) {
    }

    default int getCrossoverHz() {
        return SpeakerCrossovers.DEFAULT_HZ;
    }

    default void setCrossoverHz(int hz) {
    }

    default boolean isLevelling() {
        return receiverState().levelling();
    }

    default void setLevelling(boolean levelling) {
        if (receiverState().setLevelling(levelling)) receiverChanged(true);
    }

    default SubtitleChoice.Memory audioChoices() {
        return receiverState().audioChoices();
    }

    @Nullable
    default String audioLanguage() {
        return receiverState().audioLanguage();
    }

    default void setAudioLanguage(@Nullable String language) {
        if (receiverState().setAudioLanguage(language)) receiverChanged(true);
    }

    @Nullable
    default UUID getOwnerUUID() {
        return receiverState().ownerUUID();
    }

    default void setOwnerUUID(@Nullable UUID uuid) {
        receiverState().setOwnerUUID(uuid);
        receiverChanged(false);
    }

    default boolean mayControl(@Nullable UUID playerId, boolean operator) {
        return LinkLock.of(this).allows(playerId, operator);
    }

    default boolean mayControl(Player player) {
        return mayControl(player.getUUID(), operator(player));
    }

    static boolean operator(Player player) {
        return Operators.isOperator(player);
    }

    default boolean mayToggleLock(@Nullable UUID playerId, boolean operator) {
        return LockRule.mayToggle(getOwnerUUID(), playerId, operator);
    }

    default boolean mayToggleLock(Player player) {
        return mayToggleLock(player.getUUID(), operator(player));
    }
}
