package com.nachtraben.soundstage.audio.link;

import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.link.MemberEntry;
import com.nachtraben.soundstage.core.link.MemberTable;
import com.nachtraben.soundstage.network.SpeakerSettingsS2CPacket.Placement;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

// A carried Portable Mini: one member at full trim, named by its session's position and sounding from its carrier.
public final class PortableMembers implements MemberSource {

    public static final int TRIM = 100;
    public static final ChannelMode CHANNEL = ChannelMode.MONO;
    public static final int DELAY_FRAMES = 0;
    public static final Placement PLACEMENT = Placement.NORTH;

    private final MemberTable table = new MemberTable();
    private volatile BlockPos carriedAt;

    public PortableMembers(BlockPos session) {
        table.link(MemberEntry.speaker(session.asLong(), false, SpeakerKind.PORTABLE_MINI.name(), TRIM, CHANNEL,
                DELAY_FRAMES, PLACEMENT.yawStep(), PLACEMENT.pitchStep(), PLACEMENT.hang(), PLACEMENT.docked(),
                PLACEMENT.dockX(), PLACEMENT.dockY(), PLACEMENT.dockZ(), 0));
    }

    public void carriedAt(BlockPos at) {
        carriedAt = at;
    }

    @Override
    public MemberTable.Snapshot snapshot() {
        return table.snapshot();
    }

    @Override
    public long soundsFrom(MemberEntry entry) {
        BlockPos at = carriedAt;
        return at == null ? entry.pos() : at.asLong();
    }

    @Override
    public boolean moves() {
        return true;
    }

    @Nullable
    @Override
    public AABB bounds() {
        BlockPos at = carriedAt;
        return at == null ? null : new AABB(at.getX(), at.getY(), at.getZ(), at.getX() + 1, at.getY() + 1,
                at.getZ() + 1);
    }
}
