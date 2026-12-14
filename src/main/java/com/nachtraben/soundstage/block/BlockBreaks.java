package com.nachtraben.soundstage.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

// Whether a player may take a block away as if breaking it: the game's build rules, then the loader's break event,
// so adventure mode, spawn protection and protection mods can refuse it.
public final class BlockBreaks {
    @FunctionalInterface
    public interface LoaderCheck {
        boolean allows(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state, BlockEntity entity);
    }

    private static volatile LoaderCheck loader = (player, level, pos, state, entity) -> true;

    private BlockBreaks() {}

    public static void loader(LoaderCheck check) {
        loader = check;
    }

    public static boolean allowed(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state,
                                  BlockEntity entity) {
        return mayBuildHere(player, level, pos) && loader.allows(player, level, pos, state, entity);
    }

    // The game's own rules for changing a block here: adventure mode and spawn protection.
    public static boolean mayBuildHere(ServerPlayer player, ServerLevel level, BlockPos pos) {
        return player.mayBuild() && level.mayInteract(player, pos);
    }

    // Whether a block broken here drops its items: the game's block drops rule.
    public static boolean dropsItems(ServerLevel level) {
        //? if >=1.21.11 {
        /*return level.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.BLOCK_DROPS);
        *///?} else {
        return level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOBLOCKDROPS);
        //?}
    }
}
