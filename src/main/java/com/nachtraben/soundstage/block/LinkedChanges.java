package com.nachtraben.soundstage.block;

import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.atomic.AtomicLong;

// Counts the server's changes to linked blocks a receiver's page shows (a speaker or screen loading or leaving, links,
// a channel, a fit), so the displays of receivers whose pages are open are laid out again only when it moved.
public final class LinkedChanges {
    private static final AtomicLong SERVER = new AtomicLong();

    private LinkedChanges() {
    }

    public static void changed(@Nullable Level level) {
        if (level != null && !level.isClientSide()) SERVER.incrementAndGet();
    }

    public static long server() {
        return SERVER.get();
    }
}
