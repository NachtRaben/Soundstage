package com.nachtraben.soundstage.block;

import com.nachtraben.soundstage.item.SpeakerLinkItem;
import dev.armadeus.armalib.platform.block.ArmaEntityBlock;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Function;

public abstract class SoundstageEntityBlock extends ArmaEntityBlock {

    protected SoundstageEntityBlock(Properties properties, Function<Properties, ? extends BaseEntityBlock> copy) {
        super(properties, copy);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return DRAWN_BY_BLOCK_ENTITY;
    }

    protected static boolean holdsLinkTool(Player player) {
        return player.getMainHandItem().getItem() instanceof SpeakerLinkItem
                || player.getOffhandItem().getItem() instanceof SpeakerLinkItem;
    }
}
