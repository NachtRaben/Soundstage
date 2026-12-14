package com.nachtraben.soundstage.block;

import com.nachtraben.soundstage.audio.link.PartyBoxMembers;
import com.nachtraben.soundstage.audio.AudioManagerState;
import com.nachtraben.soundstage.audio.ReceiverDirectory;
import com.nachtraben.soundstage.block.speaker.SpeakerBlockEntity;
import com.nachtraben.soundstage.registry.ModBlockEntities;
import dev.armadeus.armalib.platform.block.SaveView;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collections;
import java.util.List;

public class PartyBoxBlockEntity extends SpeakerBlockEntity implements IAudioReceiver {
    private final ReceiverState receiverState = new ReceiverState();
    private final PartyBoxMembers members = new PartyBoxMembers();

    public PartyBoxBlockEntity(BlockPos pos, BlockState state) {
        this(ModBlockEntities.partyBox().get(), pos, state);
    }

    protected PartyBoxBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    protected void save(SaveView.Writer out) {
        super.save(out);
        receiverState.save(out);
    }

    @Override
    protected void load(SaveView.Reader in) {
        super.load(in);
        receiverState.load(in);
    }

    @Override
    protected void trimUpdateTag(SaveView.Writer out) {
        super.trimUpdateTag(out);
        out.remove("queueData");
        out.remove("currentTrackData");
    }

    @Override
    public ReceiverState receiverState() {
        return receiverState;
    }

    @Override
    public void receiverChanged(boolean sendToClients) {
        setChanged();
        if (sendToClients) syncToClients();
    }

    protected BlockPos linkedReceiverPos() {
        return super.getReceiverPos();
    }

    @Override
    public BlockPos getReceiverPos() { return this.getBlockPos(); }

    @Override
    public void setPlaying(boolean playing) {
        if (isPlaying() == playing) return;
        super.setPlaying(playing);
        syncToClients();
    }

    private void syncToClients() {
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(),
                    Block.UPDATE_CLIENTS);
        }
    }
    public List<BlockPos> getSpeakers() { return Collections.singletonList(getBlockPos()); }

    public PartyBoxMembers members() {
        return members;
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide()) {
            AudioManagerState
                    .removePlayer(getBlockPos(), (ServerLevel) level);
            ReceiverDirectory.unloaded(level, getBlockPos());
        }
    }

    public static void tick(Level level, BlockPos pos, BlockState state, PartyBoxBlockEntity be) {
        if (!level.isClientSide()) {
            be.receiverState.tick((ServerLevel) level, pos, be);
        }
    }
}
