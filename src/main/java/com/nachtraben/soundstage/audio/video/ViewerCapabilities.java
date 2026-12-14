package com.nachtraben.soundstage.audio.video;

import com.nachtraben.soundstage.core.video.QuietLog;
import com.nachtraben.soundstage.core.video.VideoCapabilities;
import com.nachtraben.soundstage.network.ClientBudget;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ViewerCapabilities {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    static final long LOG_NANOS = 60_000_000_000L;

    private static final class Entry {
        VideoCapabilities known;
        VideoCapabilities pending;

        Entry(VideoCapabilities known) {
            this.known = known;
        }
    }

    private static final Map<UUID, Entry> KNOWN = new ConcurrentHashMap<>();
    private static final QuietLog<UUID> HELD_LOG = new QuietLog<>(LOG_NANOS);

    private ViewerCapabilities() {
    }

    public static void report(ServerPlayer player, VideoCapabilities capabilities) {
        report(player.getUUID(), player.getScoreboardName(), capabilities, System.nanoTime());
    }

    // A change past the budget is held, and the latest one held is taken at the next refill.
    static boolean report(UUID player, String name, VideoCapabilities capabilities, long nowNanos) {
        boolean[] held = {false};
        KNOWN.compute(player, (id, entry) -> {
            if (entry == null) {
                ClientBudget.DECODER_REPORTS.take(player, nowNanos);
                return new Entry(capabilities);
            }
            if (capabilities.equals(entry.known)) {
                entry.pending = null;
            } else if (ClientBudget.DECODER_REPORTS.take(player, nowNanos)) {
                entry.known = capabilities;
                entry.pending = null;
            } else {
                entry.pending = capabilities;
                held[0] = true;
            }
            return entry;
        });
        if (held[0]) {
            long skipped = HELD_LOG.tryLog(player, nowNanos);
            if (skipped >= 0) {
                LOGGER.info("{} is changing what its video decoder can show faster than a game does; "
                        + "the changes wait, one a minute{}.", name,
                        skipped > 0 ? " (" + skipped + " more since the last line)" : "");
            }
        }
        return !held[0];
    }

    public static VideoCapabilities of(ServerPlayer player) {
        return of(player.getUUID(), System.nanoTime());
    }

    static VideoCapabilities of(UUID player, long nowNanos) {
        VideoCapabilities[] known = {null};
        KNOWN.computeIfPresent(player, (id, entry) -> {
            if (entry.pending != null && ClientBudget.DECODER_REPORTS.take(player, nowNanos)) {
                entry.known = entry.pending;
                entry.pending = null;
            }
            known[0] = entry.known;
            return entry;
        });
        return known[0] == null ? VideoCapabilities.LEGACY : known[0];
    }

    public static void forget(UUID player) {
        KNOWN.remove(player);
        HELD_LOG.forgetIf(player::equals);
    }
}
