package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.api.receiver.StartCause;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

// Why a track starts on a receiver, who asked, and who added it.
record Start(StartCause cause, @Nullable UUID asker, @Nullable UUID addedBy) {
    static final Start NEXT = new Start(StartCause.NEXT, null, null);

    static Start by(StartCause cause, @Nullable UUID asker) {
        return new Start(cause, asker, asker);
    }
}
