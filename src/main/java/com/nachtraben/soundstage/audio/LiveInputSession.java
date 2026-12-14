package com.nachtraben.soundstage.audio;

import dev.armadeus.armalib.platform.Players;
import com.nachtraben.soundstage.api.LiveEnd;
import com.nachtraben.soundstage.api.LiveFeed;
import com.nachtraben.soundstage.api.LiveShare;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

public final class LiveInputSession implements LiveShare {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private static final AtomicLong IDS = new AtomicLong();

    private final long id = IDS.incrementAndGet();
    private final UUID sharer;
    private final String sharerName;
    private final ServerLevel level;
    private final BlockPos pos;
    private final TrackScheduler scheduler;
    private final LiveFeed feed;
    private final AtomicReference<LiveEnd> ended = new AtomicReference<>();

    LiveInputSession(ServerPlayer sharer, ServerLevel level, BlockPos pos, TrackScheduler scheduler, LiveFeed feed) {
        this(sharer.getUUID(), Players.name(sharer), level, pos, scheduler, feed);
    }

    // A broadcast's leg on one receiver: no player shares it.
    LiveInputSession(@Nullable UUID sharer, String sharerName, ServerLevel level, BlockPos pos,
                     TrackScheduler scheduler, LiveFeed feed) {
        this.sharer = sharer;
        this.sharerName = sharerName;
        this.level = level;
        this.pos = pos.immutable();
        this.scheduler = scheduler;
        this.feed = feed;
    }

    @Override
    public long id() {
        return id;
    }

    public UUID sharer() {
        return sharer;
    }

    public String sharerName() {
        return sharerName;
    }

    public ServerLevel level() {
        return level;
    }

    public BlockPos pos() {
        return pos;
    }

    // A broadcast's leg names its title; a share names its player.
    String describe() {
        return sharer == null ? "The broadcast of " + sharerName : "Share from " + sharerName;
    }

    TrackScheduler scheduler() {
        return scheduler;
    }

    public LiveFeed feed() {
        return feed;
    }

    @Override
    public boolean ended() {
        return ended.get() != null;
    }

    @Override
    public void end(LiveEnd reason) {
        end(reason, cutsSound(reason));
    }

    // cut: the receiver drops the share's sound at once for what it interrupted, if the share is still what it plays.
    void end(LiveEnd reason, boolean cut) {
        if (reason == null || !ended.compareAndSet(null, reason)) return;
        LOGGER.info("{} on receiver {} ended: {}", describe(), pos.toShortString(), reason);
        LiveInputSessions.forget(this);
        try {
            feed.ended(reason);
        } catch (Throwable t) {
            LOGGER.warn("A share's add-on failed when told the share ended: {}", t.toString());
        }
        if (cut) scheduler.cutShare(this);
    }

    // A cancelled share is silenced; a feed gone quiet, the receiver's own moves and its teardown move nothing more.
    static boolean cutsSound(LiveEnd reason) {
        return switch (reason) {
            case WENT_QUIET, RECEIVER_MOVED_ON, PAUSED, RECEIVER_GONE, SERVER_STOPPING -> false;
            default -> true;
        };
    }
}
