package com.nachtraben.soundstage.addon;

import com.nachtraben.soundstage.api.receiver.Action;
import dev.armadeus.armalib.platform.Permission;
import dev.armadeus.armalib.platform.Permissions;
import net.minecraft.server.level.ServerPlayer;

import java.util.EnumMap;
import java.util.Map;

// The server's permission nodes for players' actions on receivers, soundstage.receiver.<action>. Every default is
// level 0, so a server that sets none keeps the receiver's own lock as the only limit.
public final class ReceiverPermissions {
    public static final String MOD_ID = "soundstage";
    private static final Map<Action, String> NODES = new EnumMap<>(Action.class);
    private static final Map<Action, Permission> DECLARED = new EnumMap<>(Action.class);

    static {
        NODES.put(Action.ADD, "receiver.add");
        NODES.put(Action.CONTROL, "receiver.control");
        NODES.put(Action.LOCK, "receiver.lock");
        NODES.put(Action.LINK, "receiver.link");
    }

    private ReceiverPermissions() {
    }

    // At mod start, before any server gathers its permissions; the platform refuses a second declaration.
    public static synchronized void declare() {
        if (!DECLARED.isEmpty()) return;
        describe(Action.ADD, "Add music to a receiver's queue or play it");
        describe(Action.CONTROL, "Play, pause, skip, stop and change a receiver and its queue");
        describe(Action.LOCK, "Lock or unlock a receiver the player may lock");
        describe(Action.LINK, "Link, unlink and set up a receiver's speakers and screens");
    }

    private static void describe(Action action, String description) {
        DECLARED.put(action, Permissions.declare(MOD_ID, NODES.get(action), description, 0));
    }

    // The one seam for the nodes: a permission mod's answer, else the node's level. An action with no node (a share)
    // answers to none.
    public static boolean allows(ServerPlayer player, Action action) {
        Permission permission;
        synchronized (ReceiverPermissions.class) {
            permission = DECLARED.get(action);
        }
        return permission == null || Permissions.check(player, permission);
    }

    public static String node(Action action) {
        String node = NODES.get(action);
        return node == null ? null : MOD_ID + "." + node;
    }
}
