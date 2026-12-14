package com.nachtraben.soundstage.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import java.util.List;
import java.util.function.Consumer;

public class DescribedBlockItem extends BlockItem {
    private static final String PREFIX = "tooltip.soundstage.block.";

    private final String roleKey;
    private final String specKey;
    private final String tipKey;

    public DescribedBlockItem(Block block, Properties properties, String id, boolean hasTip) {
        super(block, properties);
        this.roleKey = PREFIX + id + ".role";
        this.specKey = PREFIX + id + ".spec";
        this.tipKey = hasTip ? PREFIX + id + ".tip" : null;
    }

    //? if >=1.21.11 {
    /*@Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context,
                                net.minecraft.world.item.component.TooltipDisplay display,
                                Consumer<Component> tooltip, TooltipFlag flag) {
        describe(tooltip);
    }
    *///?} else if >=1.20.5 {
    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        describe(tooltip::add);
    }
    //?} else {
    /*@Override
    public void appendHoverText(ItemStack stack, @org.jetbrains.annotations.Nullable Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        describe(tooltip::add);
    }
    *///?}

    private void describe(Consumer<Component> tooltip) {
        tooltip.accept(Component.translatable(roleKey).withStyle(ChatFormatting.GRAY));
        tooltip.accept(Component.translatable(specKey).withStyle(ChatFormatting.DARK_AQUA));
        if (tipKey != null) {
            tooltip.accept(Component.translatable(tipKey).withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}
