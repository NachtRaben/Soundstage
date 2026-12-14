package com.nachtraben.soundstage.block;

import com.nachtraben.soundstage.core.link.MemberEntry;
import com.nachtraben.soundstage.audio.ReceiverDirectory;
import com.nachtraben.soundstage.audio.AudioManagerState;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.client.SoundstageClientInit;
import com.nachtraben.soundstage.core.PlacementFacing;
import com.nachtraben.soundstage.registry.ModBlockEntities;
import com.nachtraben.soundstage.util.ItemData;
import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.platform.block.UseResult;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;

public class ReceiverBlock extends SoundstageEntityBlock {
    public static final IntegerProperty ROTATION = BlockStateProperties.ROTATION_16;
    protected static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 6, 16);

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    public ReceiverBlock(Properties properties) {
        super(properties, ReceiverBlock::new);
        this.registerDefaultState(this.stateDefinition.any().setValue(ROTATION, 0));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        float yaw = context.getRotation();
        return this.defaultBlockState().setValue(ROTATION,
                PlacementFacing.rotationToward(yaw, 4));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ROTATION);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return ModBlockEntities.RECEIVER_BLOCK_ENTITY.get().create(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
            BlockEntityType<T> type) {
        return createTickerHelper(type, ModBlockEntities.RECEIVER_BLOCK_ENTITY.get(),
                (lvl, p, s, be) -> be.tick(lvl, p, s));
    }

    @Override
    protected ItemStack cloneItem(ItemStack stack, BlockGetter level, BlockPos pos, BlockState state) {
        if (level.getBlockEntity(pos) instanceof ReceiverBlockEntity receiver) {
            ItemData.setFinish(stack, receiver.getFinish());
        }
        return stack;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer,
            ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide() && placer instanceof Player player) {
            BlockEntity entity = level.getBlockEntity(pos);
            if (entity instanceof ReceiverBlockEntity receiver) {
                receiver.setOwnerUUID(player.getUUID());
                ReceiverDirectory.placed(level, pos, player.getUUID());
                //? if <1.20.5 {
                /*var carried = com.nachtraben.soundstage.util.ItemData.finish(stack);
                if (carried != null) receiver.setFinish(carried);
                *///?}
            }
        }
    }

    @Override
    protected UseResult useWithItem(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, BlockHitResult hit) {
        var skip = UseResult.PASS;
        if (!(stack.getItem() instanceof BlockItem blockItem)
                || !SpeakerFinish.isCasingMaterial(blockItem.getBlock())
                || !(level.getBlockEntity(pos) instanceof ReceiverBlockEntity receiver)) {
            return skip;
        }
        if (level.isClientSide()) {
            return UseResult.SUCCESS;
        }
        if (LinkLock.refusesClick(level, player, pos, pos, LinkLock.NONE, ClickEdit.BUILDS)) {
            return UseResult.CONSUME;
        }
        receiver.setFinish(receiver.getFinish().withCasing(blockItem.getBlock()));
        level.playSound(null, pos, blockItem.getBlock().defaultBlockState().getSoundType().getPlaceSound(),
                SoundSource.BLOCKS, 1.0f, 0.9f);
        return UseResult.SUCCESS;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
            BlockHitResult hitResult) {
        if (holdsLinkTool(player)) {
            return InteractionResult.PASS;
        }
        BlockEntity entity = level.getBlockEntity(pos);
        if (level.isClientSide() && entity instanceof ReceiverBlockEntity cbe) {
            SoundstageClientInit.openReceiverScreen(cbe);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected void writeDroppedItem(ItemStack drop, BlockEntity blockEntity) {
        if (blockEntity instanceof ReceiverBlockEntity receiver) ItemData.setFinish(drop, receiver.getFinish());
    }

    @Override
    protected void removed(Level level, BlockPos pos) {
        onReceiverRemoved(level, pos);
    }

    public static void onReceiverRemoved(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        ReceiverDirectory.removed(level, pos);
        AudioManagerState.removePlayer(pos, serverLevel);
        unlinkSpeakers(level, pos);
        unlinkScreens(level, pos);
    }

    private static void unlinkSpeakers(Level level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof ReceiverBlockEntity cbe)) return;
        for (MemberEntry member : cbe.members().members()) {
            if (!member.audio()) continue;
            SpeakerEndpoint speaker = SpeakerEndpoint.at(level, BlockPos.of(member.pos()));
            if (SpeakerEndpoint.names(speaker, pos)) speaker.relink(null);
        }
        cbe.clearSpeakers();
        cbe.setChanged();
    }

    private static void unlinkScreens(Level level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof ReceiverBlockEntity cbe)) return;
        for (BlockPos screenPos : new ArrayList<>(cbe.getScreens())) {
            if (WorldAccess.blockEntityIfLoaded(level, screenPos)
                    instanceof ScreenBlockEntity screen
                    && pos.equals(screen.getReceiverPos())) {
                screen.setReceiverPos(null);
            }
        }
        cbe.clearScreens();
        cbe.setChanged();
    }
}
