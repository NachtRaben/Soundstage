package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.block.speaker.SpeakerDance;
import net.minecraft.core.BlockPos;

// How loud and how far this game last heard each receiver, for how far mobs dance to its speakers.
public final class ClientDance implements SpeakerDance.Readings {
    public static final ClientDance READINGS = new ClientDance();

    private ClientDance() {
    }

    @Override
    public double master(BlockPos receiver) {
        return AudioDecoder.masterGain(receiver);
    }

    @Override
    public int limit(BlockPos receiver) {
        return AudioDecoder.reachLimit(receiver);
    }
}
