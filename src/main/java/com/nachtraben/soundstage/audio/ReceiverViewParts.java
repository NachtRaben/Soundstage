package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.block.ReceiverBlockEntity;
import com.nachtraben.soundstage.block.ScreenBlock;
import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.core.link.MemberEntry;
import com.nachtraben.soundstage.core.video.DisplayLayout;
import com.nachtraben.soundstage.core.view.ReceiverView;
import com.nachtraben.soundstage.util.WorldAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// The parts of a receiver's page the server reads from the receiver itself: its settings, members and displays.
final class ReceiverViewParts {
    private ReceiverViewParts() {
    }

    static ReceiverView.Controls controls(IAudioReceiver receiver) {
        return new ReceiverView.Controls(receiver.getVolume(), receiver.getLoopMode(), receiver.isShuffle(),
                receiver.isLocked(), receiver.getOwnerUUID(), receiver.isPictureEnabled(), receiver.isLevelling(),
                receiver.getCrossoverHz(), true, receiver.isPlaying());
    }

    // Every listed speaker, read or not; only a placed receiver lists speakers of its own.
    static List<ReceiverView.Member> members(IAudioReceiver receiver) {
        if (!(receiver instanceof ReceiverBlockEntity)) return List.of();
        List<ReceiverView.Member> out = new ArrayList<>();
        for (MemberEntry entry : receiver.members().members()) {
            if (!entry.audio()) continue;
            out.add(new ReceiverView.Member(entry.pos(), entry.validated() ? entry.kind() : "", entry.channel()));
        }
        return out;
    }

    // Each display once, by its anchor; a screen whose chunk is not loaded is counted, never loaded to look.
    static ReceiverView.Displays displays(ServerLevel level, IAudioReceiver receiver) {
        if (!(receiver instanceof ReceiverBlockEntity block)) return ReceiverView.Displays.NONE;
        Map<BlockPos, ReceiverView.Wall> byAnchor = new LinkedHashMap<>();
        Set<BlockPos> covered = new HashSet<>();
        int unloaded = 0;
        for (BlockPos member : block.getScreens()) {
            if (covered.contains(member)) continue;
            if (!(WorldAccess.blockEntityIfLoaded(level, member) instanceof ScreenBlockEntity screen)) {
                unloaded++;
                continue;
            }
            Direction facing = screen.getBlockState().getValue(ScreenBlock.FACING);
            DisplayLayout layout = ScreenBlockEntity.findDisplay(level, member, facing);
            covered.addAll(ScreenBlockEntity.memberPositions(member, facing, layout));
            BlockPos anchor = ScreenBlockEntity.anchorPosition(member, facing, layout);
            byAnchor.computeIfAbsent(anchor, key -> new ReceiverView.Wall(key.asLong(), layout.widthCells(),
                    layout.heightCells(), facing.get3DDataValue(),
                    WorldAccess.blockEntityIfLoaded(level, key) instanceof ScreenBlockEntity anchorBlock
                            && anchorBlock.getFitMode() == ScreenBlockEntity.FitMode.FILL));
        }
        return new ReceiverView.Displays(new ArrayList<>(byAnchor.values()), unloaded);
    }
}
