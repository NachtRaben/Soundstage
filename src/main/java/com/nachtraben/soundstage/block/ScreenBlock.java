package com.nachtraben.soundstage.block;

import com.nachtraben.soundstage.api.receiver.Action;
import com.nachtraben.soundstage.audio.ReceiverActions;
import com.nachtraben.soundstage.block.speaker.AbstractSpeakerBlock;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.block.speaker.SpeakerSettings;
import com.nachtraben.soundstage.client.SoundstageClientInit;
import com.nachtraben.soundstage.core.video.DisplayLayout;
import com.nachtraben.soundstage.item.SpeakerLinkItem;
import com.nachtraben.soundstage.registry.ModBlockEntities;
import com.nachtraben.soundstage.registry.ModBlocks;
import com.nachtraben.soundstage.registry.ModItems;
import com.nachtraben.soundstage.util.ItemData;
import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.platform.block.UseResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

public class ScreenBlock extends SoundstageEntityBlock {
    public static final Property<Direction> FACING = HorizontalDirectionalBlock.FACING;

    // One sixteenth deep, flush with the picture, so the outline sits on it.
    private static final VoxelShape NORTH_SHAPE = Block.box(0, 0, 15, 16, 16, 16);
    private static final VoxelShape SOUTH_SHAPE = Block.box(0, 0, 0, 16, 16, 1);
    private static final VoxelShape WEST_SHAPE = Block.box(15, 0, 0, 16, 16, 16);
    private static final VoxelShape EAST_SHAPE = Block.box(0, 0, 0, 1, 16, 16);

    public ScreenBlock(Properties properties) {
        super(properties, ScreenBlock::new);
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction clickedFace = context.getClickedFace();
        Direction facing = clickedFace.getAxis().isHorizontal()
                ? clickedFace
                : context.getHorizontalDirection().getOpposite();
        return this.defaultBlockState().setValue(FACING, facing);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case SOUTH -> SOUTH_SHAPE;
            case WEST -> WEST_SHAPE;
            case EAST -> EAST_SHAPE;
            default -> NORTH_SHAPE;
        };
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return ModBlockEntities.SCREEN_BLOCK_ENTITY.get().create(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                  BlockEntityType<T> type) {
        if (level.isClientSide()) {
            return null;
        }
        return createTickerHelper(type, ModBlockEntities.SCREEN_BLOCK_ENTITY.get(),
                (lvl, p, s, be) -> be.tick(lvl, p, s));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer,
                            ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide() || !(placer instanceof Player player)) {
            return;
        }
        if (!(level.getBlockEntity(pos) instanceof ScreenBlockEntity screen)) {
            return;
        }
        Direction facing = state.getValue(FACING);
        for (BlockPos neighbourPos : ScreenBlockEntity.inPlaneNeighbours(pos, facing)) {
            if (!(WorldAccess.blockEntityIfLoaded(level, neighbourPos)
                    instanceof ScreenBlockEntity neighbour)
                    || neighbour.getBlockState().getValue(FACING) != facing
                    || neighbour.getReceiverPos() == null) {
                continue;
            }
            BlockPos receiverPos = neighbour.getReceiverPos();
            // The link tool's own rules: the receiver's say, its reach and its cap.
            if (!(WorldAccess.blockEntityIfLoaded(level, receiverPos)
                    instanceof ReceiverBlockEntity receiver)
                    || ReceiverActions.refusal(level, receiverPos, receiver, player, Action.LINK) != null
                    || !SpeakerLinkItem.withinMesh(level, pos, receiverPos) || receiver.full(pos, true)) {
                continue;
            }
            SpeakerLinkItem.relink(level, screen, null, receiver, true);
            return;
        }
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        ScreenBlockEntity.layoutChanged(level, pos);
    }

    @Override
    protected void removed(Level level, BlockPos pos) {
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof ScreenBlockEntity screen) {
            screen.removedFromWorld();
        }
    }

    // Added to the list the game rolls for this block, so a creative break or a replacement drops no bar.
    @Override
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> drops = new ArrayList<>(super.getDrops(state, params));
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof ScreenBlockEntity screen
                && screen.dropsSoundbarOnRemoval()) {
            drops.add(soundbarDrop(screen));
        }
        return drops;
    }

    private static ItemStack soundbarDrop(ScreenBlockEntity screen) {
        ItemStack drop = new ItemStack(ModItems.speaker(SpeakerKind.SOUNDBAR).get());
        ItemData.setFinish(drop, screen.getSoundbarFinish());
        ItemData.setSettings(drop, screen.getSoundbarSettings());
        ItemData.setBlockState(drop, AbstractSpeakerBlock.GRILLE, screen.isSoundbarGrille());
        return drop;
    }

    private static @Nullable ScreenBlockEntity anchorOf(Level level, BlockPos pos, BlockState state) {
        if (!(level.getBlockEntity(pos) instanceof ScreenBlockEntity screen)) return null;
        DisplayLayout layout = screen.getDisplayLayout();
        if (layout == null) return screen;
        BlockPos anchorPos = ScreenBlockEntity.anchorPosition(pos, state.getValue(FACING), layout);
        return WorldAccess.blockEntityIfLoaded(level, anchorPos) instanceof ScreenBlockEntity anchor
                ? anchor : screen;
    }

    @Override
    protected UseResult useWithItem(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                    InteractionHand hand, BlockHitResult hit) {
        if (holdsLinkTool(player)) {
            return UseResult.PASS;
        }
        ScreenBlockEntity anchor = anchorOf(level, pos, state);
        if (anchor == null) return UseResult.PASS;
        ScreenBlockEntity holder = anchor.dockHolder();

        if (stack.is(ModItems.speaker(SpeakerKind.SOUNDBAR).get()) && holder == null) {
            if (level.isClientSide()) return UseResult.SUCCESS;
            if (LinkLock.refusesClick(level, player, pos, anchor.getReceiverPos(), anchor.receiverLock(),
                    ClickEdit.BUILDS)) {
                return UseResult.CONSUME;
            }
            SpeakerFinish finish = ItemData.finish(stack);
            SpeakerSettings settings = ItemData.settings(stack);
            BlockState carried = ItemData.blockState(stack,
                    ModBlocks.speaker(SpeakerKind.SOUNDBAR).get().defaultBlockState());
            boolean grille = carried.hasProperty(AbstractSpeakerBlock.GRILLE)
                    && carried.getValue(AbstractSpeakerBlock.GRILLE);
            if (!anchor.dockSoundbar(finish, grille, settings)) return UseResult.CONSUME;
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            level.playSound(null, pos, SoundEvents.METAL_PLACE, SoundSource.BLOCKS, 1.0f, 1.0f);
            return UseResult.SUCCESS;
        }

        if (holder != null) {
            boolean shears = stack.getItem() instanceof ShearsItem;
            Block material = stack.getItem() instanceof BlockItem blockItem ? blockItem.getBlock() : null;
            boolean casing = material != null && SpeakerFinish.isCasingMaterial(material);
            boolean grilleMat = material != null && SpeakerFinish.isGrilleMaterial(material);
            if (shears || casing || grilleMat) {
                if (level.isClientSide()) return UseResult.SUCCESS;
                ClickEdit edit = shears && !holder.isSoundbarGrille() ? ClickEdit.BREAKS : ClickEdit.LOCK_ONLY;
                if (LinkLock.refusesClick(level, player, holder.getBlockPos(), holder.getReceiverPos(),
                        holder.receiverLock(), edit)) {
                    return UseResult.CONSUME;
                }
                if (shears) {
                    if (holder.isSoundbarGrille()) {
                        holder.setSoundbarFinish(holder.getSoundbarFinish(), false);
                        level.playSound(null, pos, SoundEvents.SHEEP_SHEAR, SoundSource.BLOCKS, 1.0f, 1.0f);
                    } else {
                        Block.popResource(level, pos, soundbarDrop(holder));
                        holder.clearSoundbar();
                        level.playSound(null, pos, SoundEvents.METAL_BREAK, SoundSource.BLOCKS, 0.9f, 1.1f);
                    }
                } else if (casing) {
                    holder.setSoundbarFinish(holder.getSoundbarFinish().withCasing(material),
                            holder.isSoundbarGrille());
                    level.playSound(null, pos, material.defaultBlockState().getSoundType().getPlaceSound(),
                            SoundSource.BLOCKS, 1.0f, 0.9f);
                } else {
                    holder.setSoundbarFinish(holder.getSoundbarFinish().withGrille(material), true);
                    level.playSound(null, pos, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, 1.0f, 1.0f);
                }
                return UseResult.SUCCESS;
            }
        }
        return UseResult.PASS;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hitResult) {
        if (holdsLinkTool(player)) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide() && level.getBlockEntity(pos) instanceof ScreenBlockEntity screen) {
            SoundstageClientInit.openDisplayScreen(screen);
        }
        return InteractionResult.SUCCESS;
    }
}
