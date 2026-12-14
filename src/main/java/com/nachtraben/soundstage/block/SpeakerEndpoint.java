package com.nachtraben.soundstage.block;

import com.nachtraben.soundstage.network.SpeakerSettingsS2CPacket.Placement;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.block.speaker.SpeakerMount;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.util.WorldAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

public interface SpeakerEndpoint {

    BlockPos getBlockPos();

    BlockState getBlockState();

    SpeakerKind kind();

    boolean isSpeaker();

    @Nullable BlockPos playsFor();

    void relink(@Nullable BlockPos receiver);

    LinkLock receiverLock();

    Block block();

    boolean isGrille();

    void setGrille(boolean grille);

    ChannelMode getChannelMode();

    float getPitch();

    float getYawOffset();

    int getDelayMs();

    int getVolumePercent();

    boolean isMirrored();

    SpeakerMount getMount();

    void setChannelMode(ChannelMode mode);

    void setPitch(float pitch);

    void setYawOffset(float yaw);

    void setDelayMs(int delayMs);

    void setVolumePercent(int percent);

    void setMirrored(boolean mirrored);

    // Where the speaker sends its sound from and to, as the settings packet carries it.
    Placement placement();

    // Packed boundary planes, front muffling and port choke; 0 when unmeasured.
    default int acousticPlacement() {
        return 0;
    }

    default int getDelayFrames() {
        return delayFrames(getDelayMs());
    }

    static int delayFrames(int delayMs) {
        return delayMs / 20;
    }

    default boolean supportsTilt() {
        return kind().supportsTilt();
    }

    // A box below the top of a line-array hang takes its aim from the top box.
    default boolean aimedByHangTop() {
        return false;
    }

    default SpeakerMount[] allowedMounts() {
        return kind().allowedMounts();
    }

    static boolean names(@Nullable SpeakerEndpoint found, BlockPos receiver) {
        return found != null && found.isSpeaker() && receiver.equals(found.playsFor());
    }

    @Nullable
    static SpeakerEndpoint at(Level level, BlockPos pos) {
        return WorldAccess.blockEntityIfLoaded(level, pos) instanceof SpeakerEndpoint found && found.isSpeaker()
                ? found : null;
    }
}
