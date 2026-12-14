package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.api.receiver.Action;
import com.nachtraben.soundstage.network.SpeakerControlC2SPacket;

// Every control answers to the receiver's lock but asking what it
// shows. A viewer's own subtitles travel apart and change nobody else's.
public final class ControlLock {
    private ControlLock() {
    }

    public static boolean applies(SpeakerControlC2SPacket.Action action) {
        return action(action) != null;
    }

    // Which of a player's actions a control is, for the one gate; null for asking what the receiver shows.
    public static Action action(SpeakerControlC2SPacket.Action action) {
        return switch (action) {
            case REQUEST_SYNC, CLOSE_SYNC -> null;
            case QUEUE, QUEUE_FOUND -> Action.ADD;
            case TOGGLE_LOCK -> Action.LOCK;
            default -> Action.CONTROL;
        };
    }
}
