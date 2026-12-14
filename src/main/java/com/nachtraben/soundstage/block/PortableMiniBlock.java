package com.nachtraben.soundstage.block;

import com.nachtraben.soundstage.audio.PortableAudioManager;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.client.SoundstageClientInit;
import com.nachtraben.soundstage.registry.ModBlockEntities;
import com.nachtraben.soundstage.util.ItemData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;


public class PortableMiniBlock extends PartyBoxBlock {
    public PortableMiniBlock(Properties properties) {
        super(SpeakerKind.PORTABLE_MINI, properties);
    }

    @Override
    protected void applyCarried(Level level, BlockPos pos, ItemStack stack, PartyBoxBlockEntity speaker,
            Player placer) {
        if (speaker instanceof PortableMiniBlockEntity mini
                && placer instanceof ServerPlayer player && level instanceof ServerLevel serverLevel) {
            PortableAudioManager.onPlaced(player, serverLevel, pos, stack, mini);
        }
    }

    @Override
    protected void writeDroppedItem(ItemStack drop, BlockEntity blockEntity) {
        super.writeDroppedItem(drop, blockEntity);
        if (blockEntity instanceof PortableMiniBlockEntity mini && mini.itemSessionId() != null) {
            ItemData.setPortableSession(drop, mini.itemSessionId());
        }
    }

    // Mining a Mini that drops takes it by hand, as picking it up does; whose hand decides whether its placer keeps it.
    @Override
    protected void breaking(Level level, BlockPos pos, BlockState state, Player player) {
        if (player instanceof ServerPlayer hand && level instanceof ServerLevel server
                && level.getBlockEntity(pos) instanceof PortableMiniBlockEntity mini) {
            PortableAudioManager.onMined(hand, mini, !hand.isCreative() && BlockBreaks.dropsItems(server));
        }
    }

    // Capture live playback position before super.removed tears down the audio player.
    @Override
    protected void removed(Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof PortableMiniBlockEntity mini) PortableAudioManager.onRemoved(mini);
        super.removed(level, pos);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
            BlockHitResult hitResult) {
        if (holdsLinkTool(player)) {
            return InteractionResult.PASS;
        }
        BlockEntity entity = level.getBlockEntity(pos);
        if (!(entity instanceof PortableMiniBlockEntity mini)) {
            return InteractionResult.PASS;
        }
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer
                    && level instanceof ServerLevel sl) {
                if (LinkLock.refusesClick(level, player, pos, mini.playsFor(), mini.receiverLock(), ClickEdit.BREAKS)) {
                    return InteractionResult.CONSUME;
                }
                PortableAudioManager.onScoop(serverPlayer, sl, pos, state, mini);
            }
            return InteractionResult.SUCCESS;
        }
        if (level.isClientSide()) {
            SoundstageClientInit.openSpeakerScreen(mini);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
            BlockEntityType<T> type) {
        return createTickerHelper(type, ModBlockEntities.portableMini().get(),
                (tickLevel, tickPos, tickState, be) -> {
                    tickSpeaker(tickLevel, tickPos, be);
                    PortableMiniBlockEntity.tickPortable(tickLevel, tickPos, tickState, be);
                });
    }
}
