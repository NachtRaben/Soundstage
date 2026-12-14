package com.nachtraben.soundstage.api.receiver;

import java.util.Objects;

/**
 * Where a receiver stands: its dimension's id (such as {@code "minecraft:overworld"}) and its block position. Equal
 * keys name the same receiver, so an add-on may keep its own state in a map keyed by them, as a mute list does.
 *
 * <p>A speaker a player carries has a key of its own instead, which stays with it wherever it is carried, while it is
 * put away and after a restart: its dimension is {@code "soundstage:carried/"} followed by the speaker's id, and its
 * position is 0, 0, 0. Placed down, it is a receiver in a block with that block's key, and picked up again it
 * carries its own key once more. {@link Receiver#where()} tells where a carried speaker's sound comes from.
 */
public record ReceiverKey(String dimension, int x, int y, int z) {
    public ReceiverKey {
        Objects.requireNonNull(dimension, "dimension");
    }

    @Override
    public String toString() {
        return dimension + " " + x + " " + y + " " + z;
    }
}
