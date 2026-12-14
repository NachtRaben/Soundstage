package com.nachtraben.soundstage.block.speaker;

import com.nachtraben.soundstage.audio.link.MemberChanges;
import com.nachtraben.soundstage.block.LinkLock;
import com.nachtraben.soundstage.block.LinkedChanges;
import com.nachtraben.soundstage.block.Moves;
import com.nachtraben.soundstage.block.SpeakerEndpoint;
import com.nachtraben.soundstage.core.acoustics.model.SpeakerReach;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.PcmRing;
import com.nachtraben.soundstage.core.acoustics.model.Placement;
import com.nachtraben.soundstage.core.link.CoalescedChange;
import com.nachtraben.soundstage.network.SpeakerSettingsS2CPacket;
import com.nachtraben.soundstage.registry.ModComponents;
import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.platform.block.ArmaBlockEntity;
import dev.armadeus.armalib.platform.block.SaveView;
import lombok.Getter;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
//? if >=1.20.5 {
import net.minecraft.core.component.DataComponentMap;
//?}

public class SpeakerBlockEntity extends ArmaBlockEntity implements LinkLock.Member, SpeakerEndpoint {
    private BlockRun.Place run;
    // Cached for the settings published every few ticks; only ever dropped, by SpeakerPlacement.
    private SpeakerSettingsS2CPacket.Placement placement;
    private int acousticPlacement = Placement.UNMEASURED;
    private boolean placementDirty = false;
    private final CoalescedChange placementChange = new CoalescedChange(SpeakerPlacementCheck.WINDOW_TICKS);
    private AABB runBounds;
    private boolean runBoundsKnown;
    private boolean isPlaying = false;
    @Nullable
    private BlockPos receiverPos = null;
    private LinkLock receiverLock = LinkLock.NONE;
    private BlockPos movedFrom;
    private transient boolean checkIn;
    // Asked once on the first server tick, whether loaded or placed: a tall speaker saved whole in one block heals.
    private transient boolean halfChecked;
    @Getter
    private ChannelMode channelMode = ChannelMode.MONO;
    @Getter
    private float pitch = 0.0f;
    @Getter
    private float yawOffset = 0.0f;

    private static final int DANCE_TICKS = 4;

    public static final int MIN_DELAY_MS = 0;
    public static final int MAX_DELAY_MS = PcmRing.MAX_DELAY_FRAMES * 20;

    @Getter
    private int delayMs = 0;

    public static final int MIN_VOLUME_PERCENT = 0;
    public static final int MAX_VOLUME_PERCENT = 100;
    public static final int DEFAULT_VOLUME_PERCENT = 100;

    @Getter
    private int volumePercent = DEFAULT_VOLUME_PERCENT;

    @Getter
    private boolean mirrored = false;

    private SpeakerFinish finish;

    public SpeakerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
        if (state.getBlock() instanceof AbstractSpeakerBlock asb) {
            this.channelMode = asb.getValidModes()[0];
        }
        this.finish = defaultFinish();
    }

    public SpeakerKind kind() {
        return getBlockState().getBlock() instanceof SpeakerBlock speaker ? speaker.kind() : SpeakerKind.MAIN;
    }

    @Override
    public boolean isSpeaker() { return true; }

    @Override
    public BlockPos playsFor() { return getReceiverPos(); }

    @Override
    public void relink(@Nullable BlockPos receiver) {
        setReceiverPos(receiver);
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    @Override
    public Block block() { return getBlockState().getBlock(); }

    @Override
    public boolean isGrille() {
        BlockState state = getBlockState();
        return !state.hasProperty(AbstractSpeakerBlock.GRILLE) || state.getValue(AbstractSpeakerBlock.GRILLE);
    }

    @Override
    public void setGrille(boolean grille) {
        BlockState state = getBlockState();
        if (level != null && state.getBlock() instanceof AbstractSpeakerBlock) {
            level.setBlock(worldPosition, state.setValue(AbstractSpeakerBlock.GRILLE, grille), 3);
        }
    }

    @Override
    public SpeakerMount getMount() {
        return AbstractSpeakerBlock.mountOf(getBlockState());
    }

    private SpeakerFinish defaultFinish() {
        return kind().defaultFinish();
    }

    public SpeakerFinish getFinish() { return finish; }

    public void setFinish(SpeakerFinish finish) {
        if (this.finish.equals(finish)) return;
        this.finish = finish;
        setChanged();
    }

    //? if >=1.20.5 {
    @Override
    protected void applyComponents(Components in) {
        SpeakerFinish stored = in.get(ModComponents.SPEAKER_FINISH.get());
        SpeakerSettings storedSettings = in.get(ModComponents.SPEAKER_SETTINGS.get());
        if (storedSettings != null) applySettings(storedSettings.withAim(pitch, yawOffset));
        if (stored != null) {
            finish = stored;
        }
    }

    @Override
    protected void collectComponents(DataComponentMap.Builder components) {
        components.set(ModComponents.SPEAKER_FINISH.get(), finish);
        components.set(ModComponents.SPEAKER_SETTINGS.get(), settings().forItem());
    }
    //?}

    @Override
    protected void stripComponentKeys(SaveView.Writer out) {
        out.remove(SpeakerFinish.CASING_KEY);
        out.remove(SpeakerFinish.GRILLE_KEY);
        out.remove("placement");
        Moves.forget(out, "receiverPos");
        LinkLock.forget(out);
    }

    @Override
    protected void save(SaveView.Writer out) {
        Moves.save(out, getBlockPos(), movedFrom);
        out.putBoolean("isPlaying", isPlaying);
        if (receiverPos != null) {
            out.putLong("receiverPos", receiverPos.asLong());
            receiverLock.save(out);
        }
        out.putInt("placement", acousticPlacement);
        settings().write(out, "");
        finish.save(out);
    }

    @Override
    protected void load(SaveView.Reader in) {
        movedFrom = Moves.load(in, this);
        checkIn = true;
        isPlaying = in.getBoolean("isPlaying", false);
        Long storedReceiver = in.getLongOrNull("receiverPos");
        receiverPos = storedReceiver == null ? null : BlockPos.of(storedReceiver);
        receiverLock = receiverPos == null ? LinkLock.NONE : LinkLock.load(in);
        acousticPlacement = Placement.sanitize(in.getInt("placement", Placement.UNMEASURED));
        ChannelMode modeWas = channelMode;
        SpeakerSettings stored = SpeakerSettings.read(in, "", kind());
        channelMode = stored.channelMode();
        pitch = stored.pitch();
        yawOffset = stored.yawOffset();
        delayMs = stored.delayMs();
        volumePercent = stored.volumePercent();
        mirrored = stored.mirrored();
        finish = SpeakerFinish.load(in, defaultFinish());
        if (channelMode != modeWas) LinkedChanges.changed(level);
    }

    public void setPlaying(boolean playing) { isPlaying = playing; setChanged(); }
    public boolean isPlaying() { return isPlaying; }

    transient boolean danceAnnouncing = false;
    // How far its music carries for mobs, kept until its kind, trim or receiver's volume change.
    final transient SpeakerReach danceReach = new SpeakerReach();

    void setPlayingSynced(boolean playing) {
        if (isPlaying == playing) return;
        isPlaying = playing;
        setChanged();
        if (level != null) {
            BlockState state = getBlockState();
            level.sendBlockUpdated(worldPosition, state, state,
                    Block.UPDATE_CLIENTS);
        }
    }
    @Nullable
    public BlockPos getReceiverPos() { return receiverPos; }
    public LinkLock receiverLock() {
        return receiverLock;
    }

    @Override
    public void copyLock(LinkLock lock) {
        if (lock.equals(receiverLock)) return;
        receiverLock = lock;
        setChanged();
    }

    public void setReceiverPos(@Nullable BlockPos pos) {
        if (!Objects.equals(receiverPos, pos)) MemberChanges.left(level, worldPosition, receiverPos, false);
        this.receiverPos = pos;
        receiverLock = LinkLock.read(level, pos, receiverLock);
        MemberChanges.changed(level, worldPosition);
        setChanged();
    }
    public SpeakerSettings settings() {
        return new SpeakerSettings(channelMode, pitch, yawOffset, delayMs, volumePercent, mirrored);
    }

    public void applySettings(SpeakerSettings settings) {
        this.channelMode = SpeakerSettings.boundedMode(settings.channelMode(), kind());
        setPitch(settings.pitch());
        setYawOffset(settings.yawOffset());
        setDelayMs(settings.delayMs());
        setVolumePercent(settings.volumePercent());
        setMirrored(settings.mirrored());
        MemberChanges.changed(level, worldPosition);
        setChanged();
    }

    public void setMirrored(boolean mirrored) {
        boolean next = kind().supportsMirror() && mirrored;
        if (this.mirrored == next) return;
        this.mirrored = next;
        SpeakerPlacementCheck.schedule(level, worldPosition);
        setChanged();
    }

    public boolean supportsTilt() {
        return kind().supportsTilt();
    }

    public void setChannelMode(ChannelMode channelMode) {
        this.channelMode = SpeakerSettings.boundedMode(channelMode, kind());
        MemberChanges.changed(level, worldPosition);
        setChanged();
    }
    public void setPitch(float pitch) {
        this.pitch = SpeakerSettings.boundedPitch(pitch, kind());
        SpeakerPlacement.hangChanged(this);
        setChanged();
    }
    public void setYawOffset(float yawOffset) {
        this.yawOffset = SpeakerSettings.boundedYaw(yawOffset);
        SpeakerPlacement.hangChanged(this);
        setChanged();
    }

    public static final float MIN_YAW_OFFSET = -180.0f;
    public static final float MAX_YAW_OFFSET = 180.0f;

    public void setDelayMs(int delayMs) {
        this.delayMs = SpeakerSettings.boundedDelayMs(delayMs);
        MemberChanges.changed(level, worldPosition);
        setChanged();
    }

    @Override
    public SpeakerSettingsS2CPacket.Placement placement() {
        SpeakerSettingsS2CPacket.Placement held = placement;
        if (held == null) {
            held = SpeakerPlacement.of(this);
            placement = held;
        }
        return held;
    }

    @Override
    public int acousticPlacement() {
        return acousticPlacement;
    }

    // Keeps the saved placement while any neighbouring chunk is unloaded, retrying until every face is visible; a
    // change is taken at once, then at most once a window, the latest reading coalesced (CoalescedChange).
    void applyMeasuredPlacement(int packed, boolean dirty, long tick) {
        placementDirty = dirty;
        if (dirty) return;
        int sanitized = Placement.sanitize(packed);
        if (!placementChange.take(acousticPlacement, sanitized, tick)) return;
        acousticPlacement = sanitized;
        setChanged();
        MemberChanges.changed(level, worldPosition);
    }

    void forgetPlacement() {
        placement = null;
    }

    public void setVolumePercent(int volumePercent) {
        int clamped = SpeakerSettings.boundedVolumePercent(volumePercent);
        if (this.volumePercent == clamped) return;
        this.volumePercent = clamped;
        MemberChanges.changed(level, worldPosition);
        setChanged();
    }

    public static void serverTick(@NotNull Level level, @NotNull BlockPos pos,
                                  @NotNull SpeakerBlockEntity speaker) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!speaker.halfChecked) {
            speaker.halfChecked = true;
            TallSpeakerBlock.healLater(level, pos, speaker.getBlockState());
        }
        if ((speaker.placementDirty || speaker.placementChange.waiting())
                && Math.floorMod(level.getGameTime() + pos.asLong(), SpeakerPlacementCheck.RETRY_TICKS) == 0) {
            SpeakerPlacementCheck.schedule(serverLevel, pos);
        }
        if ((speaker.movedFrom != null || speaker.checkIn) && level.getGameTime() % 20 == 0) {
            Moves.Rejoin rejoin = Moves.rejoin(level, pos, speaker.movedFrom, speaker.receiverPos, false);
            if (rejoin != Moves.Rejoin.WAIT) {
                if (speaker.movedFrom != null) speaker.setChanged();
                speaker.movedFrom = null;
                speaker.checkIn = false;
                if (rejoin == Moves.Rejoin.TOO_FAR) {
                    speaker.setReceiverPos(null);
                    level.sendBlockUpdated(pos, speaker.getBlockState(), speaker.getBlockState(), 3);
                }
            }
        }
        // A party box is its own receiver and never sets the field, so it is asked through the method.
        if (speaker.getReceiverPos() == null
                || Math.floorMod(level.getGameTime() + pos.asLong(), DANCE_TICKS) != 0) {
            return;
        }
        SpeakerDance.serverTick(serverLevel, pos, speaker);
    }

    public static void clientTick(@NotNull Level level, @NotNull BlockPos pos,
                                  @NotNull SpeakerBlockEntity speaker) {
        if (!level.isClientSide()) {
            return;
        }
        SpeakerDance.clientTick(level, pos, speaker);
    }

    @Override
    protected void loaded() {
        LinkedChanges.changed(level);
        receiverLock = LinkLock.read(level, receiverPos, receiverLock);
        MemberChanges.changed(level, worldPosition);
        SpeakerPlacementCheck.runChanged(this);
        SpeakerPlacementCheck.schedule(level, worldPosition);
    }

    @Override
    public void clearRemoved() {
        super.clearRemoved();
        SpeakerRuns.changed(this);
        SpeakerPlacement.hangChanged(this);
        SpeakerPlacementCheck.runChanged(this);
        SpeakerPlacementCheck.schedule(level, worldPosition);
    }

    @Override
    public void setBlockState(BlockState state) {
        SpeakerRuns.changed(this);
        SpeakerPlacement.hangChanged(this);
        SpeakerPlacementCheck.runChanged(this);
        super.setBlockState(state);
        SpeakerRuns.changed(this);
        SpeakerPlacement.hangChanged(this);
        SpeakerPlacementCheck.runChanged(this);
        SpeakerPlacementCheck.schedule(level, worldPosition);
    }

    public BlockRun.Place run() {
        BlockRun.Place place = run;
        if (place == null) {
            place = SpeakerRuns.locate(level, worldPosition, getBlockState());
            run = place;
        }
        return place;
    }

    // Kept with the run, so a frame's cull test allocates nothing; null for a box drawn inside its own block.
    @Nullable
    public AABB runBounds() {
        if (!runBoundsKnown) {
            runBounds = SpeakerRunBounds.of(kind(), worldPosition, kind().runGroupSize() > 1 ? run() : BlockRun.SINGLE);
            runBoundsKnown = true;
        }
        return runBounds;
    }

    public void forgetRun() {
        run = null;
        runBoundsKnown = false;
    }

    @Override
    public boolean aimedByHangTop() {
        return kind().run().hangs() && run().index() > 0;
    }

    public SpeakerBlockEntity hangTop() {
        int index = kind().run().hangs() ? run().index() : 0;
        if (index == 0 || level == null) return this;
        return WorldAccess.blockEntityIfLoaded(level, worldPosition.above(index)) instanceof SpeakerBlockEntity top
                ? top : this;
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        SpeakerRuns.changed(this);
        SpeakerPlacement.hangChanged(this);
        SpeakerPlacementCheck.runChanged(this);
        LinkedChanges.changed(level);
        if (level != null && !level.isClientSide()) {
            if (MemberChanges.replaced(level, worldPosition, getBlockState())) {
                MemberChanges.left(level, worldPosition, receiverPos, false);
            }
        }
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
