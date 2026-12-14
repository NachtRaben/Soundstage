package com.nachtraben.soundstage.client.video;

import net.minecraft.core.BlockPos;

public final class PageVideo {
    private PageVideo() {}

    public static boolean stopped(BlockPos receiverPos) {
        return ClientVideoReceivers.stoppedTooSlow(receiverPos);
    }
}
