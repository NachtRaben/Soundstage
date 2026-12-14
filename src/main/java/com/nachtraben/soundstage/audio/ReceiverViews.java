package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.block.LinkedChanges;
import com.nachtraben.soundstage.core.view.ReceiverView;
import com.nachtraben.soundstage.core.view.ViewerTable;
import com.nachtraben.soundstage.network.ReceiverViewS2CPacket;
import dev.armadeus.armalib.platform.Players;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

// Who follows a receiver's view (a page all of it, a remote its settings): the whole on asking or coming back in reach,
// then changed parts once a tick at most, out of reach only that. Unfollowed costs nothing; isViewed is any thread's.
public final class ReceiverViews {
    private record Key(ServerLevel level, long pos) {}

    private static final class Viewed {
        final ServerLevel level;
        final BlockPos pos;
        ReceiverView sent = ReceiverView.EMPTY;
        long trackSentAt;
        boolean dirty;
        boolean built;
        // Whether the parts only a page shows have been read since a page last followed.
        boolean wholeBuilt;
        Object queueOf;
        long queueRevision;
        long membersRevision;
        long linkedStamp;

        Viewed(ServerLevel level, BlockPos pos) {
            this.level = level;
            this.pos = pos;
        }
    }

    private static final ViewerTable<Key> TABLE = new ViewerTable<>();
    private static final Map<Key, Viewed> VIEWED = new HashMap<>();
    // Receivers an open page in reach follows, which the idle sweep reads from its own thread.
    private static final Set<Key> PINNED = ConcurrentHashMap.newKeySet();

    private ReceiverViews() {
    }

    // scope is ViewerTable.PAGE or PANEL; dimension, the asking page's, so a request from a dimension the player has
    // left is let go. True when a page's receiver is loaded and in reach, so its session is worth waking.
    public static boolean opened(ServerPlayer player, BlockPos pos, int scope, String dimension) {
        ServerLevel level = Players.level(player);
        if (!dimension.isEmpty() && !dimension.equals(ReceiverDirectory.dimension(level))) return false;
        Key key = new Key(level, pos.asLong());
        int kind = kind(scope);
        ViewerTable.Viewer viewer = TABLE.open(key, player.getUUID(), kind);
        VIEWED.computeIfAbsent(key, k -> new Viewed(level, pos.immutable()));
        boolean inReach = reachable(level, pos, player);
        ViewerTable.setReach(viewer, inReach);
        if (!inReach) Network.sendToPlayer(player, ReceiverViewS2CPacket.away(pos));
        pin(key);
        return inReach && kind == ViewerTable.PAGE;
    }

    // Anything but a remote's ask is a page's.
    private static int kind(int scope) {
        return scope == ViewerTable.PANEL ? ViewerTable.PANEL : ViewerTable.PAGE;
    }

    // Matched by dimension when the page names one: a window can be closed after its player has left that dimension.
    public static void closed(ServerPlayer player, BlockPos pos, int scope, String dimension) {
        long packed = pos.asLong();
        TABLE.close(player.getUUID(), kind(scope), key -> key.pos() == packed
                && (dimension.isEmpty() || dimension.equals(ReceiverDirectory.dimension(key.level()))));
        prune();
    }

    // Something the view shows may have changed; whatever did is sent at the end of the tick.
    public static void changed(ServerLevel level, BlockPos pos) {
        Viewed viewed = VIEWED.get(new Key(level, pos.asLong()));
        if (viewed != null) viewed.dirty = true;
    }

    // Whether an open page in reach follows this receiver, from any thread.
    public static boolean isViewed(ServerLevel level, BlockPos pos) {
        return PINNED.contains(new Key(level, pos.asLong()));
    }

    // The players whose open page was last told the receiver is in reach.
    public static List<ServerPlayer> of(ServerLevel level, BlockPos pos) {
        Map<UUID, ViewerTable.Viewer> viewers = TABLE.viewers(new Key(level, pos.asLong()));
        if (viewers.isEmpty()) return List.of();
        List<ServerPlayer> out = new ArrayList<>(viewers.size());
        for (Map.Entry<UUID, ViewerTable.Viewer> entry : viewers.entrySet()) {
            if (!entry.getValue().page() || !entry.getValue().reach()) continue;
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(entry.getKey());
            if (player != null && player.level() == level) out.add(player);
        }
        return out;
    }

    public static void forgetPlayer(UUID id) {
        TABLE.forgetPlayer(id);
        prune();
    }

    public static void forgetAll() {
        TABLE.clear();
        VIEWED.clear();
        PINNED.clear();
    }

    // Each viewer's reach is judged as often as the audiences are; what changed is sent once a tick.
    public static void tick(MinecraftServer server) {
        if (VIEWED.isEmpty()) return;
        boolean recheck = server.getTickCount() % ReceiverAudience.RECHECK_TICKS == 0;
        long now = System.currentTimeMillis();
        for (Map.Entry<Key, Viewed> entry : List.copyOf(VIEWED.entrySet())) {
            Viewed viewed = entry.getValue();
            if (recheck) recheck(server, entry.getKey(), viewed);
            if (viewed.dirty || owed(entry.getKey())) flush(server, entry.getKey(), viewed, now);
        }
        prune();
    }

    private static void prune() {
        for (Iterator<Map.Entry<Key, Viewed>> it = VIEWED.entrySet().iterator(); it.hasNext(); ) {
            Key key = it.next().getKey();
            if (!TABLE.viewers(key).isEmpty()) {
                pin(key);
                continue;
            }
            it.remove();
            PINNED.remove(key);
        }
    }

    private static void pin(Key key) {
        if (TABLE.pinned(key)) PINNED.add(key);
        else PINNED.remove(key);
    }

    private static boolean owed(Key key) {
        for (ViewerTable.Viewer viewer : TABLE.viewers(key).values()) if (viewer.owed() && viewer.reach()) return true;
        return false;
    }

    private static boolean reachable(ServerLevel level, BlockPos pos, ServerPlayer player) {
        return ReceiverDirectory.receiver(level, pos) != null && IAudioReceiver.withinControlRange(player, pos);
    }

    // A viewer gone from the server is let go, one elsewhere is out of reach untold, and one whose reach changed is
    // told. The settings, members and displays are read again too, since not every change to them is reported.
    private static void recheck(MinecraftServer server, Key key, Viewed viewed) {
        viewed.dirty = true;
        for (Map.Entry<UUID, ViewerTable.Viewer> entry : List.copyOf(TABLE.viewers(key).entrySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                TABLE.remove(key, entry.getKey());
                continue;
            }
            ViewerTable.Viewer viewer = entry.getValue();
            if (player.level() != viewed.level) {
                ViewerTable.unseen(viewer);
                continue;
            }
            boolean inReach = reachable(viewed.level, viewed.pos, player);
            if (ViewerTable.setReach(viewer, inReach) && !inReach) {
                Network.sendToPlayer(player, ReceiverViewS2CPacket.away(viewed.pos));
            }
        }
    }

    private static void flush(MinecraftServer server, Key key, Viewed viewed, long now) {
        viewed.dirty = false;
        IAudioReceiver receiver = ReceiverDirectory.receiver(viewed.level, viewed.pos);
        if (receiver == null) return;
        boolean panelsOnly = TABLE.panelsOnly(key);
        ReceiverView current = build(viewed, receiver, panelsOnly);
        int changed = viewed.built ? ReceiverView.changed(viewed.sent, current, now - viewed.trackSentAt)
                : ReceiverView.ALL;
        if (panelsOnly) changed &= ReceiverView.CONTROLS;
        Map<Integer, ReceiverViewS2CPacket> packets = new HashMap<>(4);
        for (Map.Entry<UUID, ViewerTable.Viewer> entry : TABLE.viewers(key).entrySet()) {
            ViewerTable.Viewer viewer = entry.getValue();
            if (!viewer.reach()) continue;
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            // Gone to another dimension since the last reach check: it is owed the whole view when it comes back.
            if (player == null || player.level() != viewed.level) {
                ViewerTable.unseen(viewer);
                continue;
            }
            int sections = viewer.owed() ? viewer.sections() : changed & viewer.sections();
            viewer.paid();
            if (sections == 0) continue;
            ReceiverViewS2CPacket packet = packets.computeIfAbsent(sections,
                    s -> new ReceiverViewS2CPacket(viewed.pos, true, s, current));
            Network.sendToPlayer(player, packet);
        }
        viewed.sent = viewed.sent.with(changed, current);
        if ((changed & ReceiverView.TRACK) != 0) viewed.trackSentAt = now;
        viewed.built = true;
    }

    // The settings are read each time; with a page following, the track too, and the queue, members and displays only
    // when they may have moved. With remotes alone the rest keeps what was last read.
    private static ReceiverView build(Viewed viewed, IAudioReceiver receiver, boolean panelsOnly) {
        ReceiverView sent = viewed.sent;
        ReceiverView.Controls controls = ReceiverViewParts.controls(receiver);
        if (panelsOnly) {
            viewed.wholeBuilt = false;
            return new ReceiverView(controls, sent.track(), sent.queue(), sent.members(), sent.displays());
        }
        boolean fresh = !viewed.wholeBuilt;
        viewed.wholeBuilt = true;
        TrackScheduler scheduler = AudioManagerState.scheduler(viewed.pos, viewed.level);
        ReceiverView.Track track = scheduler == null ? null : scheduler.viewTrack();
        List<ReceiverView.QueueRow> queue = sent.queue();
        long queueRevision = scheduler == null ? 0 : scheduler.queueRevision();
        if (fresh || scheduler != viewed.queueOf || queueRevision != viewed.queueRevision) {
            queue = scheduler == null ? List.of() : scheduler.viewQueue();
            viewed.queueOf = scheduler;
            viewed.queueRevision = queueRevision;
        }
        List<ReceiverView.Member> members = sent.members();
        ReceiverView.Displays displays = sent.displays();
        long membersRevision = receiver.members().revision();
        long linked = LinkedChanges.server();
        boolean membersMoved = fresh || membersRevision != viewed.membersRevision;
        if (membersMoved) {
            members = ReceiverViewParts.members(receiver);
            viewed.membersRevision = membersRevision;
        }
        if (membersMoved || linked != viewed.linkedStamp) {
            displays = ReceiverViewParts.displays(viewed.level, receiver);
            viewed.linkedStamp = linked;
        }
        return new ReceiverView(controls, track == null ? sent.track() : track, queue, members, displays);
    }
}
