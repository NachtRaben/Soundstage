package com.nachtraben.soundstage.audio.link;

import com.nachtraben.soundstage.block.PartyBoxBlockEntity;
import com.nachtraben.soundstage.core.link.MemberTable;

// A party box is its own receiver and its only member.
public final class PartyBoxMembers implements MemberSource {

    private final MemberTable table = new MemberTable();

    @Override
    public MemberTable.Snapshot snapshot() {
        return table.snapshot();
    }

    public void changed(PartyBoxBlockEntity box) {
        table.link(ReceiverMembers.entryOf(box));
    }
}
