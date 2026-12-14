package com.nachtraben.soundstage.block;

import com.nachtraben.soundstage.audio.link.MemberChanges;
import com.nachtraben.soundstage.audio.video.ScreenDisplays;
import com.nachtraben.soundstage.block.speaker.SpeakerBlockEntity;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.block.speaker.SpeakerMount;
import com.nachtraben.soundstage.block.speaker.SpeakerSettings;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.video.CaptionPageName;
import com.nachtraben.soundstage.core.video.DisplayLayout;
import com.nachtraben.soundstage.core.video.EpochCache;
import com.nachtraben.soundstage.core.video.SoundbarDock;
import com.nachtraben.soundstage.registry.ModBlockEntities;
import com.nachtraben.soundstage.registry.ModBlocks;
import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.platform.block.ArmaBlockEntity;
import dev.armadeus.armalib.platform.block.SaveView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import com.nachtraben.soundstage.core.acoustics.Aim;
import com.nachtraben.soundstage.network.SpeakerSettingsS2CPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;

public class ScreenBlockEntity extends ArmaBlockEntity implements LinkLock.Member, SpeakerEndpoint {


    public enum FitMode {
        FIT,
        FILL,
    }

    @Nullable
    private BlockPos movedFrom;
    private transient boolean checkIn;
    private BlockPos receiverPos;
    private LinkLock receiverLock = LinkLock.NONE;

    private FitMode fitMode = FitMode.FIT;

    private static final SpeakerFinish DEFAULT_SOUNDBAR_FINISH =
            SpeakerKind.SOUNDBAR.defaultFinish();
    private static final SpeakerSettings DEFAULT_SOUNDBAR_SETTINGS =
            new SpeakerSettings(ChannelMode.CENTER, 0f, 0f, 0,
                    SpeakerBlockEntity.DEFAULT_VOLUME_PERCENT);
    private static final String SOUNDBAR_KEYS = SpeakerSettings.SOUNDBAR_KEYS;

    private boolean soundbar = false;
    private SpeakerFinish soundbarFinish = DEFAULT_SOUNDBAR_FINISH;
    private boolean soundbarGrille = false;
    private SpeakerSettings soundbarSettings = DEFAULT_SOUNDBAR_SETTINGS;
    // The bar's offset across its wall the last time the whole wall was loaded; NaN when it never was.
    private float knownAcross = Float.NaN;

    // Moved on by a change to this screen's wall alone, so a screen elsewhere does not make every wall walk again.
    private long layoutEpoch;

    // A layout reaches at most MAX_SPAN - 1 cells from its screen, so only screens joined to the change within twice
    // that can see it.
    static void layoutChanged(Level level, BlockPos changed) {
        bumpLayouts(level, changed, 2 * (DisplayLayout.MAX_SPAN - 1), null);
    }

    // A load walks one span further, so a screen it passes within a span would bump nothing more when it loads too.
    private static void layoutLoaded(Level level, BlockPos loaded) {
        bumpLayouts(level, loaded, 3 * (DisplayLayout.MAX_SPAN - 1), LoadWalks.of(level));
    }

    private static void bumpLayouts(Level level, BlockPos changed, int reach, @Nullable LoadWalks walks) {
        if (WorldAccess.blockEntityIfLoaded(level, changed) instanceof ScreenBlockEntity screen) screen.layoutEpoch++;
        MemberChanges.changed(level, changed);
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            if (walks != null) {
                if (walks.covered(changed, facing)) continue;
                walks.cover(changed, facing);
            }
            walk(level, changed, facing, reach, (pos, screen) -> {
                screen.layoutEpoch++;
                MemberChanges.changed(level, pos);
                if (walks != null && withinSpan(changed, pos)) walks.cover(pos, facing);
            });
        }
        LinkedChanges.changed(level);
    }

    private static boolean withinSpan(BlockPos a, BlockPos b) {
        int span = DisplayLayout.MAX_SPAN - 1;
        return Math.abs(a.getX() - b.getX()) <= span && Math.abs(a.getY() - b.getY()) <= span
                && Math.abs(a.getZ() - b.getZ()) <= span;
    }

    private final EpochCache<DisplayLayout> displayLayoutCache = new EpochCache<>();
    private final EpochCache<BlockPos> dockHolderCache = new EpochCache<>();
    private final EpochCache<Vec3> dockCentreCache = new EpochCache<>();
    private final CaptionPageName captionPage = new CaptionPageName();

    public ScreenBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.SCREEN_BLOCK_ENTITY.get(), pos, state);
    }

    @Nullable
    public BlockPos getReceiverPos() { return receiverPos; }

    // The caption page this display draws into when it is its display's anchor.
    public String captionPage(boolean sample, BlockPos receiver, int widthCells, int heightCells) {
        long source = sample ? worldPosition.asLong() : receiver.asLong();
        return captionPage.of(sample, source, widthCells, heightCells);
    }

    public LinkLock receiverLock() {
        return receiverLock;
    }

    @Override
    public void copyLock(LinkLock lock) {
        if (lock.equals(receiverLock)) return;
        receiverLock = lock;
        setChanged();
    }

    public void setReceiverPos(@Nullable BlockPos receiverPos) {
        BlockPos previous = this.receiverPos;
        receiverLock = LinkLock.read(level, receiverPos, receiverLock);
        if (Objects.equals(this.receiverPos, receiverPos)) return;
        this.receiverPos = receiverPos;
        MemberChanges.changed(level, worldPosition);
        MemberChanges.left(level, worldPosition, previous, true);
        if (soundbar && level instanceof ServerLevel serverLevel) {
            unlinkDockedFromReceiver(serverLevel, previous);
            linkDockedToReceiver(serverLevel, receiverPos);
        }
        setChanged();
        syncToClients();
    }

    public SpeakerFinish getSoundbarFinish() { return soundbarFinish; }
    public boolean isSoundbarGrille() { return soundbarGrille; }
    public SpeakerSettings getSoundbarSettings() { return soundbarSettings; }

    private long layoutKey() {
        return (layoutEpoch << 3) | (getBlockState().getValue(ScreenBlock.FACING).ordinal() & 0x7);
    }

    private BlockPos cellPos(DisplayLayout layout, int col, int row) {
        return worldPosition.relative(rightAxis(getBlockState().getValue(ScreenBlock.FACING)), col - layout.startCol())
                .relative(Direction.UP, row - layout.startRow());
    }

    @Nullable
    public BlockPos dockHolderPos() {
        Level currentLevel = level;
        DisplayLayout layout = getDisplayLayout();
        if (currentLevel == null || layout == null) return soundbar ? worldPosition : null;
        return dockHolderCache.get(layoutKey(), () -> findDockHolder(currentLevel, layout));
    }

    @Nullable
    private BlockPos findDockHolder(Level level, DisplayLayout layout) {
        List<Long> holders = holderCells(level, layout);
        long primary = SoundbarDock.primary(holders);
        return primary == SoundbarDock.NONE ? null
                : cellPos(layout, DisplayLayout.unpackCol(primary), DisplayLayout.unpackRow(primary));
    }

    private List<Long> holderCells(Level level, DisplayLayout layout) {
        List<Long> holders = new ArrayList<>(2);
        for (int col = 0; col < layout.widthCells(); col++) {
            for (int row = 0; row < layout.heightCells(); row++) {
                if (!layout.contains(col, row)) continue;
                BlockPos at = cellPos(layout, col, row);
                boolean holds = at.equals(worldPosition) ? soundbar
                        : WorldAccess.blockEntityIfLoaded(level,
                                at) instanceof ScreenBlockEntity other && other.soundbar;
                if (holds) holders.add(DisplayLayout.pack(col, row));
            }
        }
        return holders;
    }

    @Nullable
    public ScreenBlockEntity dockHolder() {
        BlockPos holder = dockHolderPos();
        if (holder == null || level == null) return null;
        return holder.equals(worldPosition) ? this
                : WorldAccess.blockEntityIfLoaded(level, holder) instanceof ScreenBlockEntity found ? found : null;
    }

    public Vec3 dockCentre() {
        DisplayLayout layout = getDisplayLayout();
        if (layout == null) return Vec3.atCenterOf(worldPosition);
        return dockCentreCache.get(layoutKey(), () -> {
            Direction right = rightAxis(getBlockState().getValue(ScreenBlock.FACING));
            double across = acrossWall(layout);
            return new Vec3(worldPosition.getX() + 0.5 + right.getStepX() * across,
                    worldPosition.getY() + 0.5 + SoundbarDock.upFrom(layout.startRow()),
                    worldPosition.getZ() + 0.5 + right.getStepZ() * across);
        });
    }

    private double acrossWall(DisplayLayout layout) {
        double read = SoundbarDock.rightOf(layout, layout.startCol());
        boolean known = level == null
                || SoundbarDock.wallKnown(layout, cell -> !level.isLoaded(cellPos(layout, DisplayLayout.unpackCol(cell),
                        DisplayLayout.unpackRow(cell))));
        double across = SoundbarDock.acrossOf(read, known, knownAcross);
        if (known && soundbar && level != null && !level.isClientSide() && (float) read != knownAcross) {
            knownAcross = (float) read;
            setChanged();
        }
        return across;
    }

    public boolean dockSoundbar(SpeakerFinish finish, boolean grille, SpeakerSettings settings) {
        DisplayLayout layout = getDisplayLayout();
        boolean free = level == null || layout == null ? !soundbar : SoundbarDock.canDock(holderCells(level, layout));
        if (!free) return false;
        this.soundbar = true;
        this.soundbarFinish = finish != null ? finish : DEFAULT_SOUNDBAR_FINISH;
        this.soundbarGrille = grille;
        this.soundbarSettings = settings != null ? settings.bounded(SpeakerKind.SOUNDBAR) : DEFAULT_SOUNDBAR_SETTINGS;
        if (level != null) layoutChanged(level, worldPosition);
        MemberChanges.changed(level, worldPosition);
        if (level instanceof ServerLevel serverLevel) {
            linkDockedToReceiver(serverLevel, receiverPos);
        }
        setChanged();
        syncToClients();
        return true;
    }

    public void setSoundbarFinish(SpeakerFinish finish, boolean grille) {
        this.soundbarFinish = finish != null ? finish : DEFAULT_SOUNDBAR_FINISH;
        this.soundbarGrille = grille;
        setChanged();
        syncToClients();
    }

    public void clearSoundbar() {
        if (!soundbar) return;
        if (level instanceof ServerLevel serverLevel) {
            unlinkDockedFromReceiver(serverLevel, receiverPos);
        }
        this.soundbar = false;
        this.soundbarFinish = DEFAULT_SOUNDBAR_FINISH;
        this.soundbarGrille = false;
        this.soundbarSettings = DEFAULT_SOUNDBAR_SETTINGS;
        this.knownAcross = Float.NaN;
        if (level != null) layoutChanged(level, worldPosition);
        setChanged();
        syncToClients();
    }

    private @Nullable ScreenBlockEntity dockHeir() {
        DisplayLayout layout = getDisplayLayout();
        if (!soundbar || layout == null || level == null) return null;
        // Another screen in a merged wall still holds a dock, so an heir cannot accept this one; drop it instead.
        if (holderCells(level, layout).size() > 1) return null;
        long heirCell = SoundbarDock.heir(layout, layout.startCol(), layout.startRow());
        if (heirCell == SoundbarDock.NONE) return null;
        BlockPos heirPos = cellPos(layout, DisplayLayout.unpackCol(heirCell), DisplayLayout.unpackRow(heirCell));
        return WorldAccess.blockEntityIfLoaded(level, heirPos) instanceof ScreenBlockEntity heir ? heir : null;
    }

    public boolean dropsSoundbarOnRemoval() {
        return SoundbarDock.dropsBar(soundbar, heirCellOrNone(), dockHeir() != null);
    }

    private long heirCellOrNone() {
        DisplayLayout layout = getDisplayLayout();
        return layout == null ? SoundbarDock.NONE : SoundbarDock.heir(layout, layout.startCol(), layout.startRow());
    }

    // A real removal, not a chunk unload: the dock passes to its heir, or the bar leaves its receiver's list.
    public void removedFromWorld() {
        if (handOverDock() || !soundbar || !(level instanceof ServerLevel serverLevel)) return;
        unlinkDockedFromReceiver(serverLevel, receiverPos);
    }

    private boolean handOverDock() {
        ScreenBlockEntity heir = dockHeir();
        if (!SoundbarDock.handsOver(soundbar, heirCellOrNone(), heir != null)) return false;
        SpeakerFinish finish = soundbarFinish;
        boolean grille = soundbarGrille;
        SpeakerSettings settings = soundbarSettings;
        clearSoundbar();
        return heir.dockSoundbar(finish, grille, settings);
    }

    @Override
    public boolean isSpeaker() {
        return soundbar && worldPosition.equals(dockHolderPos());
    }

    @Nullable
    @Override
    public BlockPos playsFor() {
        return isSpeaker() ? receiverPos : null;
    }

    @Override
    public void relink(@Nullable BlockPos receiver) {
        setReceiverPos(receiver);
    }

    @Override
    public SpeakerKind kind() { return SpeakerKind.SOUNDBAR; }

    @Override
    public Block block() { return ModBlocks.speaker(SpeakerKind.SOUNDBAR).get(); }

    @Override
    public boolean isGrille() { return soundbarGrille; }

    @Override
    public void setGrille(boolean grille) { setSoundbarFinish(soundbarFinish, grille); }

    @Override
    public ChannelMode getChannelMode() { return soundbarSettings.channelMode(); }

    @Override
    public float getPitch() { return 0.0f; }

    @Override
    public float getYawOffset() { return 0.0f; }

    @Override
    public int getDelayMs() { return soundbarSettings.delayMs(); }

    @Override
    public int getVolumePercent() { return soundbarSettings.volumePercent(); }

    @Override
    public boolean isMirrored() { return false; }

    @Override
    public SpeakerMount getMount() { return SpeakerMount.FLOOR; }

    @Override
    public void setChannelMode(ChannelMode mode) { changeSettings(soundbarSettings.withChannelMode(mode)); }

    @Override
    public void setDelayMs(int delayMs) { changeSettings(soundbarSettings.withDelayMs(delayMs)); }

    @Override
    public void setVolumePercent(int percent) { changeSettings(soundbarSettings.withVolumePercent(percent)); }

    @Override
    public boolean supportsTilt() { return false; }

    @Override
    public SpeakerMount[] allowedMounts() { return SpeakerMount.FLOOR_ONLY; }

    @Override
    public void setPitch(float pitch) {}

    @Override
    public void setYawOffset(float yaw) {}

    @Override
    public void setMirrored(boolean mirrored) {}

    private void changeSettings(SpeakerSettings requested) {
        SpeakerSettings next = requested.bounded(SpeakerKind.SOUNDBAR);
        if (next.equals(soundbarSettings)) return;
        soundbarSettings = next;
        MemberChanges.changed(level, worldPosition);
        setChanged();
        syncToClients();
    }

    private void linkDockedToReceiver(ServerLevel serverLevel, @Nullable BlockPos targetReceiver) {
        if (targetReceiver != null && isSpeaker()
                && WorldAccess.blockEntityIfLoaded(serverLevel, targetReceiver) instanceof ReceiverBlockEntity rbe) {
            if (rbe.linkSpeaker(worldPosition)) {
                rbe.setChanged();
                serverLevel.sendBlockUpdated(targetReceiver, rbe.getBlockState(), rbe.getBlockState(), 3);
            }
        }
    }

    private void unlinkDockedFromReceiver(ServerLevel serverLevel, @Nullable BlockPos targetReceiver) {
        if (targetReceiver != null
                && WorldAccess.blockEntityIfLoaded(serverLevel, targetReceiver) instanceof ReceiverBlockEntity rbe) {
            if (rbe.unlinkSpeaker(worldPosition)) {
                rbe.setChanged();
                serverLevel.sendBlockUpdated(targetReceiver, rbe.getBlockState(), rbe.getBlockState(), 3);
            }
        }
    }

    // The bar sounds from the middle of the wall it hangs under, facing out of it.
    @Override
    public SpeakerSettingsS2CPacket.Placement placement() {
        Direction facing = getBlockState().getValue(ScreenBlock.FACING);
        Vec3 centre = dockCentre();
        return SpeakerSettingsS2CPacket.Placement.docked(Aim.yawOf(facing.getStepX(), facing.getStepZ()),
                centre.x - (worldPosition.getX() + 0.5), centre.y - (worldPosition.getY() + 0.5),
                centre.z - (worldPosition.getZ() + 0.5));
    }

    public FitMode getFitMode() { return fitMode; }

    public void setFitMode(FitMode fitMode) {
        if (this.fitMode == fitMode) return;
        this.fitMode = fitMode;
        setChanged();
        syncToClients();
        LinkedChanges.changed(level);
    }

    public static BlockPos anchorPosition(BlockPos start, Direction facing, DisplayLayout layout) {
        return start.relative(rightAxis(facing), layout.anchorCol() - layout.startCol())
                .relative(Direction.UP, layout.anchorRow() - layout.startRow());
    }

    @Nullable
    public DisplayLayout getDisplayLayout() {
        Level currentLevel = level;
        if (currentLevel == null) {
            return null;
        }
        Direction facing = getBlockState().getValue(ScreenBlock.FACING);
        return displayLayoutCache.get(layoutKey(), () -> findDisplay(currentLevel, getBlockPos(), facing));
    }

    // The loaders cull a block entity by its own block, and a display's caption is drawn by its anchor alone.
    public AABB displayBox() {
        DisplayLayout layout = getDisplayLayout();
        if (box == null || layout != boxLayout) {
            box = layout == null ? new AABB(getBlockPos()) : spanOf(layout);
            boxLayout = layout;
        }
        return box;
    }

    private AABB spanOf(DisplayLayout layout) {
        Direction right = rightAxis(getBlockState().getValue(ScreenBlock.FACING));
        BlockPos first = getBlockPos().relative(right, -layout.startCol()).relative(Direction.UP, -layout.startRow());
        BlockPos last = first.relative(right, layout.widthCells() - 1).relative(Direction.UP, layout.heightCells() - 1);
        return new AABB(first).minmax(new AABB(last));
    }

    private DisplayLayout boxLayout;
    private AABB box;

    //? if forge {
    /*@Override
    public AABB getRenderBoundingBox() {
        return displayBox();
    }
    *///?}

    @Override
    protected void loaded() {
        receiverLock = LinkLock.read(level, receiverPos, receiverLock);
        if (level != null) {
            layoutLoaded(level, getBlockPos());
        }
        MemberChanges.changed(level, worldPosition);
    }

    private void syncToClients() {
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void save(SaveView.Writer out) {
        Moves.save(out, getBlockPos(), movedFrom);
        if (receiverPos != null) {
            out.putLong("receiverPos", receiverPos.asLong());
            receiverLock.save(out);
        }
        out.putInt("fitMode", fitMode.ordinal());
        if (soundbar) {
            out.putBoolean("soundbar", true);
            soundbarFinish.save(out);
            out.putBoolean("soundbarGrille", soundbarGrille);
            soundbarSettings.write(out, SOUNDBAR_KEYS);
            if (!Float.isNaN(knownAcross)) out.putFloat("soundbarAcross", knownAcross);
        }
    }

    @Override
    protected void load(SaveView.Reader in) {
        movedFrom = Moves.load(in, this);
        checkIn = true;
        Long storedReceiver = in.getLongOrNull("receiverPos");
        receiverPos = storedReceiver == null ? null : BlockPos.of(storedReceiver);
        receiverLock = receiverPos == null ? LinkLock.NONE : LinkLock.load(in);
        FitMode[] modes = FitMode.values();
        int storedFitMode = in.getInt("fitMode", FitMode.FIT.ordinal());
        FitMode was = fitMode;
        fitMode = storedFitMode >= 0 && storedFitMode < modes.length ? modes[storedFitMode] : FitMode.FIT;
        boolean dockedWas = soundbar;
        soundbar = in.getBoolean("soundbar", false);
        if (soundbar) {
            soundbarFinish = SpeakerFinish.load(in, DEFAULT_SOUNDBAR_FINISH);
            soundbarGrille = in.getBoolean("soundbarGrille", false);
            soundbarSettings = SpeakerSettings.readSoundbar(in);
            knownAcross = in.getFloat("soundbarAcross", Float.NaN);
        } else {
            knownAcross = Float.NaN;
            soundbarFinish = DEFAULT_SOUNDBAR_FINISH;
            soundbarGrille = false;
            soundbarSettings = DEFAULT_SOUNDBAR_SETTINGS;
        }
        if (soundbar != dockedWas && level != null) layoutChanged(level, worldPosition);
        if (fitMode != was) LinkedChanges.changed(level);
    }

    @Override
    protected void stripComponentKeys(SaveView.Writer out) {
        Moves.forget(out, "receiverPos");
        LinkLock.forget(out);
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public void tick(Level level, BlockPos pos, BlockState state) {
        if (level.isClientSide()) return;
        if ((movedFrom != null || checkIn) && level.getGameTime() % 20 == 0) {
            Moves.Rejoin rejoin = Moves.rejoin(level, pos, movedFrom, receiverPos, true);
            if (rejoin != Moves.Rejoin.WAIT) {
                if (movedFrom != null) setChanged();
                movedFrom = null;
                checkIn = false;
                if (rejoin == Moves.Rejoin.TOO_FAR) setReceiverPos(null);
            }
        }
        // Spread over the four ticks by position, and only for a linked screen: an idle one costs nothing.
        if (receiverPos != null && Math.floorMod(level.getGameTime() + pos.asLong(), 4) == 0) {
            ServerLevel serverLevel = (ServerLevel) level;
            if (isSpeaker()) {
                linkDockedToReceiver(serverLevel, receiverPos);
            }
            DisplayLayout layout = getDisplayLayout();
            if (layout != null) {
                ScreenDisplays.publish(serverLevel, pos, layout.widthCells(), layout.heightCells(),
                        anchorFitMode(level, pos, state, layout) == FitMode.FILL);
            }
        }
    }

    private FitMode anchorFitMode(Level level, BlockPos pos, BlockState state, DisplayLayout layout) {
        BlockPos anchor = anchorPosition(pos, state.getValue(ScreenBlock.FACING), layout);
        if (anchor.equals(pos)) return fitMode;
        return WorldAccess.blockEntityIfLoaded(level, anchor) instanceof ScreenBlockEntity screen
                ? screen.getFitMode() : fitMode;
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level == null) return;
        LinkedChanges.changed(level);
        // An unloading chunk removes its entities with their blocks still there: the wall is unchanged, and asking for
        // this block then would make its entity again, which 1.20.1's unload loop met anew without end.
        boolean replaced = MemberChanges.replaced(level, worldPosition, getBlockState());
        LoadWalks.removed(level);
        if (replaced) layoutChanged(level, getBlockPos());
        if (!level.isClientSide()) {
            if (replaced) {
                MemberChanges.left(level, worldPosition, receiverPos, true);
                if (soundbar) MemberChanges.left(level, worldPosition, receiverPos, false);
            }
            ScreenDisplays.forget(level, getBlockPos());
        }
    }

    static Direction rightAxis(Direction facing) {
        return facing.getCounterClockWise();
    }

    static BlockPos[] inPlaneNeighbours(BlockPos pos, Direction facing) {
        Direction right = rightAxis(facing);
        return new BlockPos[] {
                pos.relative(right), pos.relative(right.getOpposite()),
                pos.above(), pos.below(),
        };
    }

    private static long packPos(BlockPos pos, Direction facing) {
        Direction right = rightAxis(facing);
        return DisplayLayout.pack(pos.getX() * right.getStepX() + pos.getZ() * right.getStepZ(), pos.getY());
    }

    public static DisplayLayout findDisplay(Level level, BlockPos start, Direction facing) {
        long startCell = packPos(start, facing);
        Set<Long> cells = new HashSet<>();
        cells.add(startCell);
        boolean cut = walk(level, start, facing, DisplayLayout.MAX_SPAN - 1,
                (pos, screen) -> cells.add(packPos(pos, facing)));
        return DisplayLayout.of(cells, startCell, DisplayLayout.MAX_SPAN, cut);
    }

    // Each screen facing that way joined to start in its plane, within reach cells of it; true if one lay beyond.
    private static boolean walk(Level level, BlockPos start, Direction facing, int reach,
                                BiConsumer<BlockPos, ScreenBlockEntity> each) {
        long startCell = packPos(start, facing);
        int startCol = DisplayLayout.unpackCol(startCell);
        int startRow = DisplayLayout.unpackRow(startCell);

        Set<BlockPos> visited = new HashSet<>();
        Deque<BlockPos> frontier = new ArrayDeque<>();
        boolean cut = false;
        visited.add(start);
        frontier.add(start);

        while (!frontier.isEmpty()) {
            BlockPos current = frontier.poll();
            for (BlockPos candidate : inPlaneNeighbours(current, facing)) {
                if (!visited.add(candidate)) {
                    continue;
                }
                if (!(WorldAccess.blockEntityIfLoaded(level, candidate) instanceof ScreenBlockEntity screen)
                        || screen.getBlockState().getValue(ScreenBlock.FACING) != facing) {
                    continue;
                }
                long cell = packPos(candidate, facing);
                int col = DisplayLayout.unpackCol(cell);
                int row = DisplayLayout.unpackRow(cell);
                if (Math.abs(col - startCol) > reach || Math.abs(row - startRow) > reach) {
                    cut = true;
                    continue;
                }
                each.accept(candidate, screen);
                frontier.add(candidate);
            }
        }
        return cut;
    }

    public static List<BlockPos> memberPositions(BlockPos start, Direction facing, DisplayLayout layout) {
        Direction right = rightAxis(facing);
        List<BlockPos> positions = new ArrayList<>();
        for (int col = 0; col < layout.widthCells(); col++) {
            for (int row = 0; row < layout.heightCells(); row++) {
                if (!layout.contains(col, row)) {
                    continue;
                }
                positions.add(start.relative(right, col - layout.startCol())
                        .relative(Direction.UP, row - layout.startRow()));
            }
        }
        return positions;
    }
}
