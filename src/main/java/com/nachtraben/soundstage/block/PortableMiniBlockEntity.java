package com.nachtraben.soundstage.block;

import com.nachtraben.soundstage.audio.AudioManager;
import com.nachtraben.soundstage.audio.AudioManagerState;
import com.nachtraben.soundstage.audio.TrackScheduler;
import com.nachtraben.soundstage.registry.ModBlockEntities;
import com.nachtraben.soundstage.registry.ModComponents;
import dev.armadeus.armalib.platform.block.SaveView;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
//? if >=1.20.5 {
import net.minecraft.core.component.DataComponentMap;
//?}

import java.util.UUID;

public class PortableMiniBlockEntity extends PartyBoxBlockEntity {
    private @Nullable UUID sessionId;
    private @Nullable UUID releasedId;

    public PortableMiniBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.portableMini().get(), pos, state);
    }

    public @Nullable UUID portableSessionId() {
        return sessionId;
    }

    public void setSessionId(UUID sessionId) {
        if (sessionId == null || sessionId.equals(this.sessionId)) return;
        this.sessionId = sessionId;
        setChanged();
    }

    // The id its state went back to item form under, once broken or scooped; asked again, the same id.
    public @Nullable UUID releasedId() {
        return releasedId;
    }

    public void released(UUID id) {
        this.releasedId = id;
    }

    // The id a drop of this block carries: read only, so asking for drops or a pick-block copy changes nothing.
    public @Nullable UUID itemSessionId() {
        return releasedId != null ? releasedId : sessionId;
    }

    public boolean isLinkedExternally() {
        return linkedReceiverPos() != null;
    }

    @Override
    public BlockPos getReceiverPos() {
        BlockPos external = linkedReceiverPos();
        return external != null ? external : this.getBlockPos();
    }

    public void applyPortableState(PortableSpeakerState state) {
        if (state == null) return;
        state.applyTo(receiverState());
        setChanged();
    }

    public PortableSpeakerState capturePortableState(int maxQueue) {
        if (level instanceof ServerLevel serverLevel && !isLinkedExternally()) {
            TrackScheduler scheduler = AudioManagerState.scheduler(getBlockPos(), serverLevel);
            if (scheduler != null) scheduler.persistNow();
        }
        return PortableSpeakerState.capture(receiverState(), maxQueue);
    }

    @Override
    protected void save(SaveView.Writer out) {
        super.save(out);
        if (sessionId != null) out.putUuid("portableSession", sessionId);
    }

    @Override
    protected void load(SaveView.Reader in) {
        super.load(in);
        UUID loaded = in.getUuid("portableSession");
        if (loaded != null) this.sessionId = loaded;
    }

    //? if >=1.20.5 {
    @Override
    protected void collectComponents(DataComponentMap.Builder components) {
        super.collectComponents(components);
        UUID id = itemSessionId();
        if (id != null) components.set(ModComponents.PORTABLE_SESSION.get(), id);
    }
    //?}

    public static void tickPortable(Level level, BlockPos pos, BlockState state, PortableMiniBlockEntity be) {
        if (level.isClientSide()) return;
        ServerLevel serverLevel = (ServerLevel) level;
        if (!be.isLinkedExternally()) {
            be.receiverState().tick(serverLevel, pos, be);
            return;
        }
        // Linked to another receiver, it is that receiver's speaker: its own queue stops, saved first.
        TrackScheduler own = AudioManagerState.scheduler(pos, serverLevel);
        if (own != null) {
            own.persistNow();
            be.setPlaying(false);
            AudioManager.get().removePlayer(pos, serverLevel);
        }
    }
}
