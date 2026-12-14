package com.nachtraben.soundstage.item;

import com.nachtraben.soundstage.audio.PortableAudioManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

public class PortableMiniItem extends DescribedBlockItem {
    public PortableMiniItem(Block block, Properties properties) {
        super(block, properties, "portable_mini", true);
    }

    //? if >=1.21.11 {
    /*@Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer) {
            PortableAudioManager.onItemUse(serverPlayer, stack, player.isSecondaryUseActive());
        }
        return InteractionResult.SUCCESS;
    }
    *///?} else {
    @Override
    public net.minecraft.world.InteractionResultHolder<ItemStack> use(Level level, Player player,
                                                                      InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer) {
            PortableAudioManager.onItemUse(serverPlayer, stack, player.isSecondaryUseActive());
        }
        return net.minecraft.world.InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
    //?}
}
