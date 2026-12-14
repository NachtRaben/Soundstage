package com.nachtraben.soundstage.block;

import com.nachtraben.soundstage.audio.ReceiverDirectory;
import com.nachtraben.soundstage.block.speaker.SpeakerBlock;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.client.SoundstageClientInit;
import com.nachtraben.soundstage.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

public class PartyBoxBlock extends SpeakerBlock {
    public PartyBoxBlock(Properties properties) {
        this(SpeakerKind.PARTY_BOX, properties);
    }

    protected PartyBoxBlock(SpeakerKind kind, Properties properties) {
        super(kind, properties);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof PartyBoxBlockEntity speaker) {
            speaker.setPitch(0.0f);
            speaker.setYawOffset(0.0f);
            if (!level.isClientSide() && placer instanceof Player player) {
                speaker.setOwnerUUID(player.getUUID());
                applyCarried(level, pos, stack, speaker, player);
                ReceiverDirectory.placed(level, pos, player.getUUID());
            }
        }
    }

    // Runs before add-ons are told of the placement, so they see the speaker as it will be.
    protected void applyCarried(Level level, BlockPos pos, ItemStack stack, PartyBoxBlockEntity speaker,
            Player placer) {
    }

    @Override
    protected void removed(Level level, BlockPos pos) {
        super.removed(level, pos);
        ReceiverDirectory.removed(level, pos);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
            BlockHitResult hitResult) {
        if (holdsLinkTool(player)) {
            return InteractionResult.PASS;
        }

        BlockEntity entity = level.getBlockEntity(pos);
        if (!(entity instanceof PartyBoxBlockEntity sbe)) {
            return InteractionResult.PASS;
        }

        if (level.isClientSide()) {
            if (player.isShiftKeyDown()) {
                SoundstageClientInit.openSpeakerConfigScreen(sbe);
            } else {
                SoundstageClientInit.openSpeakerScreen(sbe);
            }
        }
        return InteractionResult.SUCCESS;
    }
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
            BlockEntityType<T> type) {
        return createTickerHelper(type, ModBlockEntities.partyBox().get(),
                (tickLevel, tickPos, tickState, be) -> {
                    tickSpeaker(tickLevel, tickPos, be);
                    PartyBoxBlockEntity.tick(tickLevel, tickPos, tickState, be);
                });
    }
}
