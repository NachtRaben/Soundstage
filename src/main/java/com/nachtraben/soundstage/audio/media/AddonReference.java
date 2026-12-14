package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.api.Requester;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;

public final class AddonReference extends AudioReference {

    private final Requester requester;

    public AddonReference(String identifier, Requester requester) {
        super(identifier, null);
        this.requester = requester;
    }

    public Requester requester() {
        return requester;
    }
}
