package com.nachtraben.soundstage.block.speaker;

import com.nachtraben.soundstage.block.ClickEdit;
import org.jetbrains.annotations.Nullable;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.block.LinkLock;
import com.nachtraben.soundstage.block.SpeakerEndpoint;
import com.nachtraben.soundstage.audio.AudioManagerState;
import com.nachtraben.soundstage.block.ReceiverBlockEntity;
import com.nachtraben.soundstage.block.SoundstageEntityBlock;
import com.nachtraben.soundstage.client.SoundstageClientInit;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.PlacementFacing;
import com.nachtraben.soundstage.util.ItemData;
import com.nachtraben.soundstage.util.PlayerMessage;
import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.platform.block.UseResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShearsItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.function.Function;

public abstract class AbstractSpeakerBlock extends SoundstageEntityBlock {
    public static final IntegerProperty ROTATION = BlockStateProperties.ROTATION_16;

    public static final BooleanProperty GRILLE = BooleanProperty.create("grille");
    public static final EnumProperty<SpeakerMount> MOUNT = EnumProperty.create("mount", SpeakerMount.class);

    // Every speaker holds back flowing water and lava as a full block does, whatever its shape.
    public AbstractSpeakerBlock(Properties properties, Function<Properties, ? extends BaseEntityBlock> copy) {
        super(properties.forceSolidOn(), copy);
        this.registerDefaultState(this.stateDefinition.any().setValue(ROTATION, 0).setValue(GRILLE, true)
                .setValue(MOUNT, SpeakerMount.FLOOR));
    }

    public static final int SPEAKER_FACINGS = 8;

    public abstract SpeakerKind kind();

    public static SpeakerMount mountOf(BlockState state) {
        return state.hasProperty(MOUNT) ? state.getValue(MOUNT) : SpeakerMount.FLOOR;
    }

    public boolean changeMount(Level level, BlockPos pos, BlockState state, SpeakerMount mount) {
        if (!kind().allowsMount(mount)) return false;
        if (mountOf(state) != mount) {
            int rotation = SpeakerMount.rotationOnMount(mount, state.getValue(ROTATION));
            level.setBlock(pos, state.setValue(MOUNT, mount).setValue(ROTATION, rotation), 3);
        }
        return true;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        SpeakerKind kind = kind();
        Direction clicked = context.getClickedFace();
        SpeakerMount mount = kind.mountForFace(clicked);
        float yaw = context.getRotation();
        int rotation = mount == SpeakerMount.WALL && clicked.getAxis().isHorizontal()
                ? SpeakerMount.wallRotation(clicked)
                : PlacementFacing.rotationToward(yaw, kind.placementFacings());
        return this.defaultBlockState().setValue(ROTATION, rotation).setValue(MOUNT, mount);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ROTATION, GRILLE, MOUNT);
    }

    // The block that holds this one's speaker: its own, or for a tall speaker's upper half the block below.
    protected BlockPos speakerPos(BlockGetter level, BlockState state, BlockPos pos) {
        return pos;
    }

    // Where a click on any block names a speaker: a use, a pick or the link tool on either half acts on the speaker.
    public static BlockPos speakerAt(BlockGetter level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getBlock() instanceof AbstractSpeakerBlock block ? block.speakerPos(level, state, pos) : pos;
    }

    @Override
    protected ItemStack cloneItem(ItemStack stack, BlockGetter level, BlockPos clickedPos, BlockState clicked) {
        BlockPos pos = speakerPos(level, clicked, clickedPos);
        BlockState state = level.getBlockState(pos);
        if (level.getBlockEntity(pos) instanceof SpeakerBlockEntity speaker) {
            ItemData.setFinish(stack, speaker.getFinish());
            ItemData.setSettings(stack, speaker.settings());
        }
        ItemData.setBlockState(stack, GRILLE, state.getValue(GRILLE));
        return stack;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (placer != null) {
            BlockEntity entity = level.getBlockEntity(pos);
            if (entity instanceof SpeakerBlockEntity speaker) {
                //? if <1.20.5 {
                /*var carriedFinish = com.nachtraben.soundstage.util.ItemData.finish(stack);
                if (carriedFinish != null) speaker.setFinish(carriedFinish);
                var carriedSettings = com.nachtraben.soundstage.util.ItemData.settings(stack);
                if (carriedSettings != null) speaker.applySettings(carriedSettings);
                *///?}
                if (mountOf(state) == SpeakerMount.FLOOR) {
                    var aim = PlacementFacing.aimAfterPlacement(placer.getXRot());
                    speaker.setPitch(aim.pitch());
                    speaker.setYawOffset(aim.yawOffset());
                } else {
                    speaker.setPitch(0.0f);
                    speaker.setYawOffset(0.0f);
                }

                speaker.setChanged();
                if (!level.isClientSide()) {
                    level.sendBlockUpdated(pos, state, state, 3);
                }
            }
        }
        SpeakerPlacementCheck.scheduleWithRun(level, pos, state);
    }

    @Override
    protected void neighbourChanged(ServerLevel level, BlockPos pos, BlockState state, Direction side) {
        // A change beside a tall speaker's upper half is measured by the half that holds the speaker.
        BlockPos speaker = speakerPos(level, state, pos);
        BlockState held = speaker.equals(pos) ? state : level.getBlockState(speaker);
        SpeakerPlacementCheck.scheduleWithRun(level, speaker, held);
    }

    public ChannelMode[] getValidModes() {
        return kind().validModes();
    }

    @Override
    protected @NotNull InteractionResult useWithoutItem(@NotNull BlockState clicked, @NotNull Level level,
            @NotNull BlockPos clickedPos, Player player, @NotNull BlockHitResult hitResult) {
        if (holdsLinkTool(player)) {
            return InteractionResult.PASS;
        }
        BlockPos pos = speakerPos(level, clicked, clickedPos);
        BlockState state = level.getBlockState(pos);

        BlockEntity entity = level.getBlockEntity(pos);
        if (!(entity instanceof SpeakerBlockEntity sbe)) {
            return InteractionResult.PASS;
        }

        if (player.isShiftKeyDown()) {
            if (!level.isClientSide()) {
                if (!LinkLock.refusesClick(level, player, pos, sbe.playsFor(), sbe.receiverLock(), ClickEdit.BUILDS)) {
                    ChannelMode[] modes = getValidModes();
                    int nextIdx = 0;
                    for (int i = 0; i < modes.length; i++) {
                        if (modes[i] == sbe.getChannelMode()) {
                            nextIdx = (i + 1) % modes.length;
                            break;
                        }
                    }
                    sbe.setChannelMode(modes[nextIdx]);
                    sbe.setChanged();
                    level.sendBlockUpdated(pos, state, state, 3);
                    PlayerMessage.actionBar(player, Component.translatable("chat.soundstage.speaker.channel_set",
                            Component.translatable("gui.soundstage.channel."
                                    + modes[nextIdx].name().toLowerCase(Locale.ROOT))));
                }
            }
            return InteractionResult.SUCCESS;
        }

        if (level.isClientSide()) {
            SoundstageClientInit.openSpeakerConfigScreen(sbe);
        }
        return InteractionResult.SUCCESS;
    }

    public static boolean canEdit(Level level, Player player, SpeakerEndpoint speaker) {
        return editRefusal(level, player, speaker) == null;
    }

    // An edit that arrives by packet; a right-click asks LinkLock.refusesClick instead.
    public static @Nullable PlayerText editRefusal(Level level, Player player, SpeakerEndpoint speaker) {
        return LinkLock.memberRefusal(level, speaker.getBlockPos(), speaker.playsFor(), speaker.receiverLock(), player);
    }

    protected boolean acceptsFinish(BlockState state) {
        return true;
    }

    @Override
    protected @NotNull UseResult useWithItem(
            @NotNull ItemStack stack, @NotNull BlockState clicked,
            @NotNull Level level, @NotNull BlockPos clickedPos, @NotNull Player player,
            @NotNull InteractionHand hand, @NotNull BlockHitResult hit) {
        var skip = UseResult.PASS;
        BlockPos pos = speakerPos(level, clicked, clickedPos);
        BlockState state = level.getBlockState(pos);
        if (!acceptsFinish(state) || !(level.getBlockEntity(pos) instanceof SpeakerBlockEntity speaker)) {
            return skip;
        }
        boolean shears = stack.getItem() instanceof ShearsItem;
        Block material =
                stack.getItem() instanceof BlockItem blockItem ? blockItem.getBlock() : null;
        boolean casing = material != null && SpeakerFinish.isCasingMaterial(material);
        boolean grille = material != null && SpeakerFinish.isGrilleMaterial(material);
        if (!(shears || casing || grille)) return skip;
        if (shears && !state.getValue(GRILLE)) return skip;

        if (level.isClientSide()) {
            return UseResult.SUCCESS;
        }
        if (LinkLock.refusesClick(level, player, pos, speaker.playsFor(), speaker.receiverLock(), ClickEdit.BUILDS)) {
            return UseResult.CONSUME;
        }

        BlockState updated = state;
        if (shears) {
            updated = state.setValue(GRILLE, false);
            level.playSound(null, pos, SoundEvents.SHEEP_SHEAR,
                    SoundSource.BLOCKS, 1.0f, 1.0f);
        } else if (casing) {
            speaker.setFinish(speaker.getFinish().withCasing(material));
            level.playSound(null, pos, material.defaultBlockState().getSoundType().getPlaceSound(),
                    SoundSource.BLOCKS, 1.0f, 0.9f);
        } else {
            speaker.setFinish(speaker.getFinish().withGrille(material));
            updated = state.setValue(GRILLE, true);
            level.playSound(null, pos, SoundEvents.WOOL_PLACE,
                    SoundSource.BLOCKS, 1.0f, 1.0f);
        }
        if (updated != state) {
            level.setBlock(pos, updated, 3);
        } else {
            level.sendBlockUpdated(pos, state, state, 3);
        }
        return UseResult.SUCCESS;
    }

    //? if >=1.20.5 {
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        breaking(level, pos, state, player);
        return super.playerWillDestroy(level, pos, state, player);
    }
    //?} else {
    /*@Override
    public void playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        breaking(level, pos, state, player);
        super.playerWillDestroy(level, pos, state, player);
    }
    *///?}

    // A player's hand is breaking this block: the game's and the loader's break checks have let it, and it goes next.
    protected void breaking(Level level, BlockPos pos, BlockState state, Player player) {
    }

    @Override
    protected void writeDroppedItem(ItemStack drop, BlockEntity blockEntity) {
        if (!(blockEntity instanceof SpeakerBlockEntity speaker)) return;
        ItemData.setFinish(drop, speaker.getFinish());
        ItemData.setSettings(drop, speaker.settings());
    }

    public static void onSpeakerRemoved(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        AudioManagerState.removePlayer(pos, serverLevel);
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof SpeakerBlockEntity speaker) {
            BlockPos receiverPos = speaker.getReceiverPos();
            if (receiverPos != null) {
                BlockEntity ctrlEntity = WorldAccess
                        .blockEntityIfLoaded(level, receiverPos);
                if (ctrlEntity instanceof ReceiverBlockEntity cbe) {
                    cbe.unlinkSpeaker(pos);
                    cbe.setChanged();
                    level.sendBlockUpdated(receiverPos, cbe.getBlockState(), cbe.getBlockState(), 3);
                }
            }
        }
    }

    @Override
    protected void removed(Level level, BlockPos pos) {
        onSpeakerRemoved(level, pos);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            @NotNull Level level, @NotNull BlockState state,
            net.minecraft.world.level.block.entity.@NotNull BlockEntityType<T> type) {
        return (tickLevel, tickPos, tickState, be) -> {
            if (be instanceof SpeakerBlockEntity speaker) {
                tickSpeaker(tickLevel, tickPos, speaker);
            }
        };
    }

    protected static void tickSpeaker(Level level, BlockPos pos, SpeakerBlockEntity speaker) {
        SpeakerBlockEntity.serverTick(level, pos, speaker);
        SpeakerBlockEntity.clientTick(level, pos, speaker);
    }
}
