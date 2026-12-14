package com.nachtraben.soundstage.block;

import java.util.function.BooleanSupplier;

// A right-click edit of a receiver, speaker or screen. The loader's interaction event already guards the click, so it
// asks the receiver's lock and what the edit does, and fires a break event only for an edit that takes a block.
public enum ClickEdit {
    // Settings, a finish (a receiver's too), a link, a docked bar: the game's build rules where it is clicked.
    BUILDS,
    // Taking a block back as an item, as breaking it would: the break rules, the loader's event included.
    BREAKS,
    // A docked bar's new finish: nothing beyond the lock.
    LOCK_ONLY;

    // Each rule is asked at most once, and none after the lock refuses, so a break event fires once or not at all.
    public boolean allowed(boolean lockRefuses, BooleanSupplier mayBuild, BooleanSupplier mayBreak) {
        if (lockRefuses) return false;
        return switch (this) {
            case BUILDS -> mayBuild.getAsBoolean();
            case BREAKS -> mayBreak.getAsBoolean();
            case LOCK_ONLY -> true;
        };
    }
}
