package com.nachtraben.soundstage.client.gui;

import com.nachtraben.soundstage.client.armaweave.ArmaWeaveScreens;
import dev.armadeus.armalib.ui.UiToast;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

public final class NowPlayingToast {
    private NowPlayingToast() {
    }

    public static void show(BlockPos receiverPos, String title, String artist, String artworkUrl) {
        UiToast.builder(receiverPos.immutable())
                .heading(Component.translatable("soundstage.toast.now_playing"))
                .title(title)
                .subtitle(artist)
                .artwork(artworkUrl)
                .page(ArmaWeaveScreens.cards(), "toast_page.html")
                .show();
    }
}
