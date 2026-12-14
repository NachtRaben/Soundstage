package com.nachtraben.soundstage.audio.link;

import com.nachtraben.soundstage.core.link.MemberEntry;
import com.nachtraben.soundstage.core.link.MemberTable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Compares a playing receiver's member table, which its sound follows, with its saved speaker and screen lists. Only
// what still differs one check later is logged, and once while it lasts, so a change caught between looks never is.
final class MemberCheck {

    static final int EVERY_TICKS = 200;
    private static final int MAX_LINES = 8;
    private static final Logger LOG = LoggerFactory.getLogger("Soundstage");

    private Set<String> lastFound = Set.of();
    private Set<String> reported = Set.of();

    static boolean due(Level level, BlockPos receiver) {
        return Math.floorMod(level.getGameTime() + receiver.asLong(), EVERY_TICKS) == 0;
    }

    void run(ServerLevel level, BlockPos receiver, MemberTable table, Map<MemberEntry.Key, String> leftOut,
             List<BlockPos> speakers, List<BlockPos> screens) {
        Map<String, String> found = new LinkedHashMap<>();
        listing(found, receiver, table, leftOut, speakers, false);
        listing(found, receiver, table, leftOut, screens, true);
        report(found);
    }

    // A member the table left out by its own judgement is named
    // with the reason: it stays silent while the list keeps it.
    private static void listing(Map<String, String> found, BlockPos receiver, MemberTable table,
                                Map<MemberEntry.Key, String> leftOut, List<BlockPos> listed, boolean screen) {
        Set<Long> positions = new HashSet<>();
        for (BlockPos pos : listed) {
            positions.add(pos.asLong());
            if (table.contains(pos.asLong(), screen)) continue;
            String why = leftOut.get(new MemberEntry.Key(pos.asLong(), screen));
            String what = "the " + noun(screen) + " at " + pos.toShortString() + " is linked but "
                    + (why == null ? "missing from its member table" : "left out of its member table: " + why);
            found.put("missing " + screen + " " + pos.asLong(), line(receiver, what));
        }
        for (MemberEntry entry : table.members()) {
            if (entry.type().screen() != screen || positions.contains(entry.pos())) continue;
            found.put("extra " + screen + " " + entry.pos(), line(receiver, "its member table still holds the "
                    + noun(screen) + " at " + BlockPos.of(entry.pos()).toShortString() + ", which is not linked"));
        }
    }

    // A difference that goes away and comes back is a new change, and is logged again.
    private void report(Map<String, String> found) {
        Set<String> told = new HashSet<>();
        int lines = 0, held = 0;
        for (Map.Entry<String, String> difference : found.entrySet()) {
            String key = difference.getKey();
            if (reported.contains(key)) told.add(key);
            if (reported.contains(key) || !lastFound.contains(key)) continue;
            told.add(key);
            if (lines == MAX_LINES) {
                held++;
                continue;
            }
            LOG.warn(difference.getValue());
            lines++;
        }
        if (held > 0) {
            LOG.warn("{} more differences between Soundstage's member tables and speaker lists are not shown", held);
        }
        reported = told;
        lastFound = Set.copyOf(found.keySet());
    }

    private static String noun(boolean screen) {
        return screen ? "screen" : "speaker";
    }

    private static String line(BlockPos receiver, String what) {
        return "Receiver at " + receiver.toShortString() + ": " + what;
    }
}
