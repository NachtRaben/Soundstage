package com.nachtraben.soundstage.core;

import java.util.UUID;

// Who may use a locked receiver and who may lock it: the same rule on the server and on the receiver's page.
public final class LockRule {
    private LockRule() {
    }

    public static boolean mayControl(boolean locked, UUID owner, UUID player, boolean operator) {
        if (!locked || operator) return true;
        return owner != null && owner.equals(player);
    }

    public static boolean mayToggle(UUID owner, UUID player, boolean operator) {
        return operator || (owner != null && owner.equals(player));
    }
}
