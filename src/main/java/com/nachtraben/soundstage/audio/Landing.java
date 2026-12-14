package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.core.QueueAdmission;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;

// Where a loaded track goes, decided from the track itself: a station plays over the queue at once, whatever link
// named it, and never takes the queue's room; anything else goes where the player asked, while there is room.
record Landing(boolean takesOver, int placement) {
    static Landing of(AudioTrack track, int asked) {
        boolean over = TrackScheduler.takesOver(track);
        return new Landing(over, over ? AudioManager.PLACE_NOW : asked);
    }

    boolean admitted(int queued, int maxQueue) {
        return takesOver || !QueueAdmission.of(queued, maxQueue, 1, 1).full();
    }
}
