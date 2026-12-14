package com.nachtraben.soundstage.audio.link;

import com.nachtraben.soundstage.core.link.MemberEntry;
import com.nachtraben.soundstage.core.link.MemberTable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.List;

// What a receiver plays through: its members, a revision that moves whenever one of them changes, and where they stand.
// A block receiver, a party box and a carried Portable Mini each keep one.
public interface MemberSource {

    MemberTable.Snapshot snapshot();

    default List<MemberEntry> members() {
        return snapshot().members();
    }

    default long revision() {
        return snapshot().revision();
    }

    // Films send their surround channels only to a receiver that plays a centre or both surrounds; read every frame.
    default boolean wantsSurround() {
        List<MemberEntry> members = members();
        boolean left = false, right = false;
        for (int i = 0; i < members.size(); i++) {
            MemberEntry entry = members.get(i);
            if (!entry.audio() || !entry.validated()) continue;
            switch (entry.channel()) {
                case CENTER -> { return true; }
                case SURROUND_LEFT -> left = true;
                case SURROUND_RIGHT -> right = true;
                default -> { }
            }
        }
        return left && right;
    }

    // Where a member sounds from, as a packed block position: its
    // own block, but for a carried Portable Mini its carrier's.
    default long soundsFrom(MemberEntry entry) {
        return entry.pos();
    }

    // Whether members sound from somewhere that moves without the revision changing, as a carried Portable Mini does.
    default boolean moves() {
        return false;
    }

    // The blocks the confirmed speakers stand in, or null when none is confirmed.
    @Nullable
    default AABB bounds() {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (MemberEntry entry : members()) {
            if (!entry.audio() || !entry.validated()) continue;
            BlockPos at = BlockPos.of(entry.pos());
            minX = Math.min(minX, at.getX());
            minY = Math.min(minY, at.getY());
            minZ = Math.min(minZ, at.getZ());
            maxX = Math.max(maxX, at.getX());
            maxY = Math.max(maxY, at.getY());
            maxZ = Math.max(maxZ, at.getZ());
        }
        return minX > maxX ? null : new AABB(minX, minY, minZ, maxX + 1, maxY + 1, maxZ + 1);
    }
}
