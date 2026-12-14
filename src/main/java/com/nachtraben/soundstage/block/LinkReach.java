package com.nachtraben.soundstage.block;

import net.minecraft.core.BlockPos;

import java.util.Collection;

// How far a member may be from its receiver, and how many a receiver lists: asked by every way a member joins.
public final class LinkReach {
    public static final int MAX_DISTANCE = 128;

    private LinkReach() {
    }

    // Near the receiver, or near any speaker already linked to it other than the candidate itself.
    public static boolean within(BlockPos candidate, BlockPos receiver, Iterable<BlockPos> speakers) {
        long maxSqr = (long) MAX_DISTANCE * MAX_DISTANCE;
        if (candidate.distSqr(receiver) <= maxSqr) return true;
        for (BlockPos linked : speakers) {
            if (!linked.equals(candidate) && candidate.distSqr(linked) <= maxSqr) return true;
        }
        return false;
    }

    // Whether the joining members fit beside those listed; one already listed takes no new place.
    public static boolean fits(Collection<BlockPos> listed, Collection<BlockPos> joining, int cap) {
        int adding = 0;
        for (BlockPos member : joining) {
            if (!listed.contains(member)) adding++;
        }
        return listed.size() + adding <= cap;
    }
}
