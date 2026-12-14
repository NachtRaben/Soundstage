package com.nachtraben.soundstage.block;

import com.nachtraben.soundstage.audio.ReceiverDirectory;
import com.nachtraben.soundstage.audio.AudioManagerState;
import com.nachtraben.soundstage.audio.link.ChunkPeek;
import com.nachtraben.soundstage.audio.link.MemberChanges;
import com.nachtraben.soundstage.audio.link.ReceiverMembers;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.client.audio.AudioDecoder;
import com.nachtraben.soundstage.core.dsp.SpeakerCrossovers;
import com.nachtraben.soundstage.core.TubeHeater;
import com.nachtraben.soundstage.core.link.MemberValidation;
import com.nachtraben.soundstage.core.video.DisplayLayout;
import com.nachtraben.soundstage.core.video.PictureStepMemory;
import com.nachtraben.soundstage.core.video.SubtitleChoice;
import com.nachtraben.soundstage.item.SpeakerLinkItem;
import com.nachtraben.soundstage.registry.ModBlockEntities;
import com.nachtraben.soundstage.util.WorldAccess;
import com.nachtraben.soundstage.registry.ModComponents;
import dev.armadeus.armalib.platform.block.ArmaBlockEntity;
import dev.armadeus.armalib.platform.block.SaveView;
import net.minecraft.core.SectionPos;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
//? if >=1.20.5 {
import net.minecraft.core.component.DataComponentMap;
//?}

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

public class ReceiverBlockEntity extends ArmaBlockEntity implements IAudioReceiver {
    // Far beyond any real setup; the receiver's page lists every one, and its list travels in one packet.
    public static final int MAX_SPEAKERS = 1024;
    // Four of the largest displays; at most MAX_SPEAKERS, which bounds the view packet's count of unloaded screens.
    public static final int MAX_SCREENS = 4 * DisplayLayout.MAX_SPAN * DisplayLayout.MAX_SPAN;

    private boolean isPlaying = false;
    // Its valves warm while it plays; a client's copy follows the playing the server sends.
    private final TubeHeater heater = new TubeHeater();
    private final ReceiverState receiverState = new ReceiverState();
    private final CopyOnWriteArrayList<BlockPos> speakers = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<BlockPos> screens = new CopyOnWriteArrayList<>();
    private final List<BlockPos> speakersView = Collections.unmodifiableList(speakers);
    private final List<BlockPos> screensView = Collections.unmodifiableList(screens);
    private final ReceiverMembers members = new ReceiverMembers();
    private boolean pictureEnabled = true;
    private int crossoverHz = SpeakerCrossovers.DEFAULT_HZ;
    private SpeakerFinish finish =
            SpeakerFinish.DEFAULT;

    public ReceiverBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.RECEIVER_BLOCK_ENTITY.get(), pos, state);
    }

    @Override
    protected void save(SaveView.Writer out) {
        finish.save(out);
        Moves.save(out, getBlockPos(), movedFrom);
        out.putBoolean("isPlaying", isPlaying);
        receiverState.save(out);
        out.putBoolean("pictureEnabled", pictureEnabled);
        out.putInt("crossoverHz", crossoverHz);
        out.putLongArray("speakers", ReceiverMembers.packed(speakers));
        out.putLongArray("screens", ReceiverMembers.packed(screens));
        members.save(out);
    }

    @Override
    protected void load(SaveView.Reader in) {
        movedFrom = Moves.load(in, this);
        finish = SpeakerFinish.load(in,
                SpeakerFinish.DEFAULT);
        isPlaying = in.getBoolean("isPlaying", false);
        heater.power(isPlaying, System.nanoTime());
        receiverState.load(in);
        pictureEnabled = in.getBoolean("pictureEnabled", true);
        crossoverHz = SpeakerCrossovers.orDefault(in.getInt("crossoverHz", SpeakerCrossovers.DEFAULT_HZ));

        List<BlockPos> speakersWere = List.copyOf(speakers), screensWere = List.copyOf(screens);
        speakers.clear();
        for (long pos : in.getLongArray("speakers")) {
            speakers.add(BlockPos.of(pos));
        }

        screens.clear();
        for (long pos : in.getLongArray("screens")) {
            screens.add(BlockPos.of(pos));
        }
        members.load(in, speakers, screens);
        if (!speakers.equals(speakersWere) || !screens.equals(screensWere)) LinkedChanges.changed(level);
    }

    public boolean isPlaying() { return isPlaying; }
    public void setPlaying(boolean playing) {
        if (this.isPlaying == playing) return;
        this.isPlaying = playing; setChanged(); syncToClients();
        heater.power(playing, System.nanoTime());
    }

    // The valves' glow now, from 0 to 1.
    public float tubeGlow() { return heater.glow(System.nanoTime()); }
    @Override
    public ReceiverState receiverState() {
        return receiverState;
    }

    @Override
    public void receiverChanged(boolean sendToClients) {
        setChanged();
        if (sendToClients) syncToClients();
    }

    public List<BlockPos> getSpeakers() { return speakersView; }
    public List<BlockPos> getScreens() { return screensView; }
    public ReceiverMembers members() { return members; }
    public boolean lists(BlockPos pos, boolean screen) { return (screen ? screens : speakers).contains(pos); }
    public boolean full(BlockPos member, boolean screen) { return !fits(List.of(member), screen); }
    public boolean fits(Collection<BlockPos> joining, boolean screen) {
        return LinkReach.fits(screen ? screens : speakers, joining, screen ? MAX_SCREENS : MAX_SPEAKERS);
    }
    public boolean linkSpeaker(BlockPos pos) { return link(speakers, pos, false); }
    public boolean linkScreen(BlockPos pos) { return link(screens, pos, true); }
    public boolean unlinkSpeaker(BlockPos pos) { return unlink(speakers, pos, false); }
    public boolean unlinkScreen(BlockPos pos) { return unlink(screens, pos, true); }

    public void clearSpeakers() {
        speakers.clear();
        members.cleared(false);
    }

    public void clearScreens() {
        screens.clear();
        members.cleared(true);
    }

    // Every change to who is listed passes through here, so the member table lists exactly the same members and no
    // way of joining passes the cap.
    private boolean link(CopyOnWriteArrayList<BlockPos> list, BlockPos pos, boolean screen) {
        if (full(pos, screen)) return false;
        boolean added = list.addIfAbsent(pos);
        if (!added && members.contains(pos, screen)) return false;
        members.linked(level, pos, screen);
        return true;
    }

    private boolean unlink(CopyOnWriteArrayList<BlockPos> list, BlockPos pos, boolean screen) {
        if (!list.remove(pos)) return false;
        if (!list.contains(pos)) members.unlinked(pos, screen);
        return true;
    }

    // Each viewer's own subtitle choice per track, kept while the world runs and never saved.
    private final transient SubtitleChoice.Memory viewerSubtitles =
            new SubtitleChoice.Memory();

    public SubtitleChoice.Memory viewerSubtitles() { return viewerSubtitles; }

    private final transient PictureStepMemory pictureSteps =
            new PictureStepMemory();

    public PictureStepMemory pictureSteps() { return pictureSteps; }

    public boolean isPictureEnabled() { return pictureEnabled; }
    public void setPictureEnabled(boolean pictureEnabled) {
        if (this.pictureEnabled == pictureEnabled) return;
        this.pictureEnabled = pictureEnabled; setChanged(); syncToClients();
    }
    @Override
    public int getCrossoverHz() { return crossoverHz; }
    @Override
    public void setCrossoverHz(int hz) {
        int allowed = SpeakerCrossovers.orDefault(hz);
        if (this.crossoverHz == allowed) return;
        this.crossoverHz = allowed; setChanged(); syncToClients();
    }
    public SpeakerFinish getFinish() { return finish; }

    public void setFinish(SpeakerFinish finish) {
        if (this.finish.equals(finish)) return;
        this.finish = finish;
        setChanged();
        syncToClients();
    }

    //? if >=1.20.5 {
    @Override
    protected void applyComponents(Components in) {
        SpeakerFinish stored = in.get(ModComponents.SPEAKER_FINISH.get());
        if (stored != null) {
            finish = stored;
        }
    }

    @Override
    protected void collectComponents(DataComponentMap.Builder components) {
        components.set(ModComponents.SPEAKER_FINISH.get(), finish);
    }
    //?}

    @Override
    protected void stripComponentKeys(SaveView.Writer out) {
        out.remove("casing");
        out.remove("grille");
        Moves.forget(out, "speakers", "screens", ReceiverMembers.FORMAT_KEY, ReceiverMembers.MEMBERS_KEY);
    }

    @Override
    public void setLocked(boolean locked) {
        if (!receiverState.setLocked(locked)) return;
        setChanged(); syncToClients();
        LinkLock.push(level, getBlockPos(), this, speakers);
        LinkLock.push(level, getBlockPos(), this, screens);
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    // No member lists: a client learns them from the receiver's page, and each member names its receiver itself.
    @Override
    protected boolean writeUpdateTag(SaveView.Writer out) {
        out.putBoolean("isPlaying", isPlaying);
        receiverState.saveControls(out);
        out.putBoolean("pictureEnabled", pictureEnabled);
        out.putInt("crossoverHz", crossoverHz);
        finish.save(out);
        return true;
    }

    private void syncToClients() {
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(),
                    Block.UPDATE_CLIENTS);
        }
    }

    private BlockPos movedFrom;

    public boolean memberMoved(BlockPos from, BlockPos to, boolean screen) {
        if (level == null) return false;
        if (!SpeakerLinkItem.withinMesh(level, to, getBlockPos())) return false;
        CopyOnWriteArrayList<BlockPos> list = screen ? screens : speakers;
        // The old place is let go first, so a move never counts twice against the cap.
        if (!from.equals(to) && list.contains(from) && !Moves.linkedTo(level, from, getBlockPos())) {
            unlink(list, from, screen);
        }
        if (!link(list, to.immutable(), screen) && !list.contains(to)) return false;
        setChanged();
        syncToClients();
        return true;
    }

    // The table judges its members with the receiver's own move in view, as the lists do.
    public void validateMembers() {
        if (level instanceof ServerLevel serverLevel) {
            members.validate(serverLevel, getBlockPos(), movedFromPacked(), mayReclaim(serverLevel));
        }
    }

    public void memberLeft(BlockPos member, boolean screen) {
        if (level != null) {
            members.revalidate(level, getBlockPos(), member, screen, movedFromPacked(), mayReclaim(level));
        }
    }

    public void peeked(int chunkX, int chunkZ, @Nullable Map<Long, ChunkPeek.Saved> found, long stamp) {
        if (level != null) {
            members.peeked(level, getBlockPos(), chunkX, chunkZ, found, stamp, movedFromPacked(), mayReclaim(level));
        }
    }

    @Nullable
    private Long movedFromPacked() {
        return movedFrom == null ? null : movedFrom.asLong();
    }

    // A member moved with its receiver may name the receiver again, but only once the old one is gone.
    private boolean mayReclaim(Level level) {
        return movedFrom != null && level.isLoaded(movedFrom)
                && !(WorldAccess.blockEntityIfLoaded(level, movedFrom) instanceof ReceiverBlockEntity);
    }

    private boolean holds(Level level, BlockPos member, BlockPos pos, boolean screen, boolean reclaim) {
        switch (MemberValidation.judge(pos.asLong(), ReceiverMembers.seen(level, member, screen), movedFromPacked(),
                reclaim)) {
            case KEEP -> { }
            case RECLAIM -> reclaim(level, member, pos, screen);
            case UNSEEN -> { return true; }
            default -> { return false; }
        }
        members.kept(level, member, screen);
        return true;
    }

    private static void reclaim(Level level, BlockPos member, BlockPos pos, boolean screen) {
        if (!screen) {
            SpeakerEndpoint found = SpeakerEndpoint.at(level, member);
            if (found != null) found.relink(pos);
        } else if (WorldAccess.blockEntityIfLoaded(level, member) instanceof ScreenBlockEntity found) {
            found.setReceiverPos(pos);
        }
    }

    public void tick(Level level, BlockPos pos, BlockState state) {
        if (!level.isClientSide()) {
            receiverState.tick((ServerLevel) level, pos, this);

            if (level.getGameTime() % 40 == 0) {
                boolean changed = false;
                boolean reclaim = mayReclaim(level);
                List<BlockPos> toRemove = new ArrayList<>();
                boolean allLoaded = true;
                for (BlockPos sp : speakers) {
                    if (!level.isLoaded(sp)) {
                        allLoaded = false;
                        continue;
                    }
                    if (!holds(level, sp, pos, false, reclaim)) toRemove.add(sp);
                }
                if (!toRemove.isEmpty()) {
                    speakers.removeAll(toRemove);
                    for (BlockPos gone : toRemove) members.unlinked(gone, false);
                    changed = true;
                }

                List<BlockPos> screensToRemove = new ArrayList<>();
                for (BlockPos sp : screens) {
                    if (!level.isLoaded(sp)) {
                        allLoaded = false;
                        continue;
                    }
                    if (!holds(level, sp, pos, true, reclaim)) screensToRemove.add(sp);
                }
                if (movedFrom != null && allLoaded) {
                    movedFrom = null;
                    changed = true;
                }
                if (!screensToRemove.isEmpty()) {
                    screens.removeAll(screensToRemove);
                    for (BlockPos gone : screensToRemove) members.unlinked(gone, true);
                    changed = true;
                }

                if (changed) {
                    setChanged();
                    level.sendBlockUpdated(pos, state, state, 3);
                }
            }
        }
    }

    // While it plays, from the server's tick whether or not its own chunk ticks: phantoms and saved chunks are checked.
    public void checkMembers(ServerLevel level) {
        members.check(level, getBlockPos(), movedFromPacked(), mayReclaim(level), speakers, screens);
    }

    @Override
    protected void loaded() {
        MemberChanges.changed(level, getBlockPos());
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && level.isClientSide()) {
            // A chunk unloading here is not the block going: the server may still send its sound, so it plays on.
            // Level.hasChunk is always true on a client; the chunk source has dropped the chunk by this point.
            if (level.getChunkSource().hasChunk(SectionPos.blockToSectionCoord(getBlockPos().getX()),
                    SectionPos.blockToSectionCoord(getBlockPos().getZ()))) {
                AudioDecoder.removeReceiver(getBlockPos());
            }
        }
        if (level != null && !level.isClientSide()) {
            AudioManagerState
                    .removePlayer(getBlockPos(), (ServerLevel) level);
            ReceiverDirectory.unloaded(level, getBlockPos());
            ChunkPeek.forget(level, getBlockPos());
        }
    }

}
