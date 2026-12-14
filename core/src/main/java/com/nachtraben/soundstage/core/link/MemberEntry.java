package com.nachtraben.soundstage.core.link;

import com.nachtraben.soundstage.core.ChannelMode;

import java.util.Locale;

// One member of a receiver as the receiver last read it: what it is, how it plays and where it points. Positions are
// the game's packed block positions; yaw, pitch, hang and dock are the settings packet's placement fields.
public record MemberEntry(long pos, Type type, String kind, int trim, ChannelMode channel, int delayFrames,
                          int yawStep, int pitchStep, int hang, boolean docked, int dockX, int dockY, int dockZ,
                          int placement, long events, boolean validated) {

    public enum Type {
        SPEAKER, DOCKED_BAR, SCREEN;

        public boolean screen() {
            return this == SCREEN;
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Type byId(String id) {
            for (Type type : values()) {
                if (type.id().equals(id)) return type;
            }
            return null;
        }
    }

    // A speaker and a docked bar are both on the receiver's speaker list; a screen on its screen list, at times at the
    // same position as the bar it holds.
    public record Key(long pos, boolean screen) {}

    public MemberEntry {
        if (type == null) throw new IllegalArgumentException("A member needs a type");
        if (kind == null) kind = "";
        if (channel == null) channel = ChannelMode.MONO;
    }

    // A listed member nothing has been read from: it keeps its place in the table and is never confirmed by it.
    public static MemberEntry unseen(long pos, boolean screen) {
        return new MemberEntry(pos, screen ? Type.SCREEN : Type.SPEAKER, "", 0, ChannelMode.MONO, 0, 0, 0, 1, false,
                0, 0, 0, 0, 0, false);
    }

    public static MemberEntry screen(long pos) {
        return new MemberEntry(pos, Type.SCREEN, "", 0, ChannelMode.MONO, 0, 0, 0, 1, false, 0, 0, 0, 0, 0, true);
    }

    public static MemberEntry speaker(long pos, boolean dockedBar, String kind, int trim, ChannelMode channel,
                                      int delayFrames, int yawStep, int pitchStep, int hang, boolean docked,
                                      int dockX, int dockY, int dockZ, int placement) {
        return new MemberEntry(pos, dockedBar ? Type.DOCKED_BAR : Type.SPEAKER, kind, trim, channel, delayFrames,
                yawStep, pitchStep, hang, docked, dockX, dockY, dockZ, placement, 0, true);
    }

    public Key key() {
        return new Key(pos, type.screen());
    }

    public boolean audio() {
        return !type.screen();
    }

    // Everything the member plays with; events and validation are the table's bookkeeping, not values.
    public boolean sameValues(MemberEntry other) {
        return pos == other.pos && type == other.type && kind.equals(other.kind) && trim == other.trim
                && channel == other.channel && delayFrames == other.delayFrames && yawStep == other.yawStep
                && pitchStep == other.pitchStep && hang == other.hang && docked == other.docked
                && dockX == other.dockX && dockY == other.dockY && dockZ == other.dockZ
                && placement == other.placement;
    }

    public MemberEntry withKind(Type type, String kind) {
        return new MemberEntry(pos, type, kind, trim, channel, delayFrames, yawStep, pitchStep, hang, docked,
                dockX, dockY, dockZ, placement, events, validated);
    }

    public MemberEntry withSettings(int trim, ChannelMode channel, int delayFrames) {
        return new MemberEntry(pos, type, kind, trim, channel, delayFrames, yawStep, pitchStep, hang, docked, dockX,
                dockY, dockZ, placement, events, validated);
    }

    public MemberEntry withPlacement(int placement) {
        return new MemberEntry(pos, type, kind, trim, channel, delayFrames, yawStep, pitchStep, hang, docked, dockX,
                dockY, dockZ, placement, events, validated);
    }

    public MemberEntry withBookkeeping(long events, boolean validated) {
        return new MemberEntry(pos, type, kind, trim, channel, delayFrames, yawStep, pitchStep, hang, docked, dockX,
                dockY, dockZ, placement, events, validated);
    }
}
