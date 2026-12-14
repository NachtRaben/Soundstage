package com.nachtraben.soundstage.audio.link;

import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.block.SpeakerEndpoint;
import com.nachtraben.soundstage.block.speaker.LineArrayHang;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.block.speaker.SpeakerSettings;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.PcmRing;
import com.nachtraben.soundstage.core.acoustics.Aim;
import com.nachtraben.soundstage.core.acoustics.model.Placement;
import com.nachtraben.soundstage.core.link.MemberEntry;
import com.nachtraben.soundstage.core.link.MemberTable;
import com.nachtraben.soundstage.core.link.MemberValidation;
import com.nachtraben.soundstage.core.link.PeekQueue;
import com.nachtraben.soundstage.network.SpeakerSettingsS2CPacket;
import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.platform.block.SaveView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// A block receiver's members, filled from its lists and saved beside them, each judged by its own data where it stands
// or in its saved chunk. Members that data contradicts leave the table, and its sound follows the table.
public final class ReceiverMembers implements MemberSource {

    public static final String FORMAT_KEY = "memberTable";
    public static final String MEMBERS_KEY = "members";
    private static final String OUTSIDE = "it lies outside the world's height";
    private static final Logger LOG = LoggerFactory.getLogger("Soundstage");

    private final MemberTable table = new MemberTable();
    private final MemberCheck check = new MemberCheck();
    private final Map<MemberEntry.Key, String> leftOut = new HashMap<>();
    private final Set<MemberEntry.Key> unloadedAtLastLook = new HashSet<>();
    private final Map<Long, Long> peekedAt = new HashMap<>();

    @Override
    public MemberTable.Snapshot snapshot() {
        return table.snapshot();
    }

    public boolean contains(BlockPos pos, boolean screen) {
        return table.contains(pos.asLong(), screen);
    }

    public void linked(@Nullable Level level, BlockPos pos, boolean screen) {
        table.link(level == null ? MemberEntry.unseen(pos.asLong(), screen) : read(level, pos, screen));
        forgetLook(new MemberEntry.Key(pos.asLong(), screen));
    }

    public void unlinked(BlockPos pos, boolean screen) {
        table.remove(pos.asLong(), screen);
        forgetLook(new MemberEntry.Key(pos.asLong(), screen));
    }

    public void cleared(boolean screens) {
        table.removeAll(screens);
        leftOut.keySet().removeIf(key -> key.screen() == screens);
        unloadedAtLastLook.removeIf(key -> key.screen() == screens);
    }

    // A listed member found naming this receiver: an entry not yet confirmed reads it, and one the table left out on
    // older news comes back.
    public void kept(Level level, BlockPos pos, boolean screen) {
        MemberEntry held = table.get(pos.asLong(), screen);
        if (held == null) {
            MemberEntry seen = read(level, pos, screen);
            if (seen.validated() && table.link(seen)) forgetLook(seen.key());
        } else if (!held.validated()) {
            confirm(read(level, pos, screen));
        }
    }

    public void memberChanged(SpeakerEndpoint member) {
        table.refresh(entryOf(member));
    }

    public void screenChanged(ScreenBlockEntity screen) {
        table.refresh(MemberEntry.screen(screen.getBlockPos().asLong()));
    }

    // On the receiver's load: every member is judged where it stands, or read from its saved chunk when not loaded.
    public void validate(ServerLevel level, BlockPos receiver, @Nullable Long movedFrom, boolean oldPlaceFree) {
        sweep(level, receiver, movedFrom, oldPlaceFree, true);
    }

    public static boolean due(Level level, BlockPos receiver) {
        return MemberCheck.due(level, receiver);
    }

    // While the receiver plays: a member whose chunk loaded since the last look is judged, so one removed while it was
    // unloaded leaves; one still unloaded is read again from its saved chunk every ten minutes. Then the check runs.
    public void check(ServerLevel level, BlockPos receiver, @Nullable Long movedFrom, boolean oldPlaceFree,
                      List<BlockPos> speakers, List<BlockPos> screens) {
        sweep(level, receiver, movedFrom, oldPlaceFree, false);
        check.run(level, receiver, table, leftOut, speakers, screens);
    }

    // A member that left, or whose block went while its chunk stayed, is judged again at once.
    public void revalidate(Level level, BlockPos receiver, BlockPos member, boolean screen, @Nullable Long movedFrom,
                           boolean oldPlaceFree) {
        MemberEntry held = table.get(member.asLong(), screen);
        if (held != null) judgeLoaded(level, receiver, held, movedFrom, oldPlaceFree);
    }

    // A saved chunk returned: each member in it is judged by its saved data, unless it changed or loaded meanwhile.
    public void peeked(Level level, BlockPos receiver, int chunkX, int chunkZ,
                       @Nullable Map<Long, ChunkPeek.Saved> found, long stamp, @Nullable Long movedFrom,
                       boolean oldPlaceFree) {
        peekedAt.put(chunkKey(chunkX, chunkZ), ChunkPeek.now());
        if (found == null) return;
        for (MemberEntry entry : table.members()) {
            BlockPos pos = BlockPos.of(entry.pos());
            if (SectionPos.blockToSectionCoord(pos.getX()) != chunkX
                    || SectionPos.blockToSectionCoord(pos.getZ()) != chunkZ) continue;
            ChunkPeek.Saved saved = found.get(entry.pos());
            MemberValidation.Seen seen = ChunkPeek.seen(saved, entry.type().screen());
            switch (MemberValidation.judgeSaved(receiver.asLong(), seen, entry.events(), stamp, loaded(level, pos),
                    movedFrom, oldPlaceFree)) {
                case KEEP -> {
                    MemberEntry confirmed = fromSaved(entry, saved);
                    if (confirmed != null) table.refresh(confirmed);
                }
                case DROP -> leave(entry.key(), MemberValidation.why(seen, true));
                default -> { }
            }
        }
    }

    private void sweep(ServerLevel level, BlockPos receiver, @Nullable Long movedFrom, boolean oldPlaceFree,
                       boolean everyLoaded) {
        long now = ChunkPeek.now();
        peekedAt.values().removeIf(at -> now - at >= PeekQueue.REPEEK_MILLIS);
        int outside = 0;
        for (MemberEntry entry : table.members()) {
            BlockPos pos = BlockPos.of(entry.pos());
            MemberEntry.Key key = entry.key();
            if (level.isOutsideBuildHeight(pos)) {
                leave(key, OUTSIDE);
                outside++;
            } else if (!loaded(level, pos)) {
                unloadedAtLastLook.add(key);
                int chunkX = SectionPos.blockToSectionCoord(pos.getX());
                int chunkZ = SectionPos.blockToSectionCoord(pos.getZ());
                if (!peekedAt.containsKey(chunkKey(chunkX, chunkZ))) {
                    ChunkPeek.want(level, receiver, chunkX, chunkZ);
                }
            } else {
                boolean cameIntoView = unloadedAtLastLook.remove(key);
                if (everyLoaded || cameIntoView || !entry.validated()) {
                    judgeLoaded(level, receiver, entry, movedFrom, oldPlaceFree);
                }
            }
        }
        if (outside > 0) {
            LOG.warn("Receiver at {}: {} linked places lie outside the world's height and are left out of its member "
                    + "table", receiver.toShortString(), outside);
        }
    }

    private void judgeLoaded(Level level, BlockPos receiver, MemberEntry entry, @Nullable Long movedFrom,
                             boolean oldPlaceFree) {
        BlockPos pos = BlockPos.of(entry.pos());
        boolean screen = entry.type().screen();
        MemberValidation.Seen seen = seen(level, pos, screen);
        switch (MemberValidation.judge(receiver.asLong(), seen, movedFrom, oldPlaceFree)) {
            case KEEP -> confirm(read(level, pos, screen));
            case DROP -> leave(entry.key(), MemberValidation.why(seen, false));
            default -> { }
        }
    }

    private void leave(MemberEntry.Key key, String why) {
        if (table.remove(key.pos(), key.screen())) leftOut.put(key, why);
        unloadedAtLastLook.remove(key);
    }

    private void forgetLook(MemberEntry.Key key) {
        leftOut.remove(key);
        unloadedAtLastLook.remove(key);
    }

    private static long chunkKey(int chunkX, int chunkZ) {
        return (chunkX & 0xFFFFFFFFL) | (chunkZ & 0xFFFFFFFFL) << 32;
    }

    private static boolean loaded(Level level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()),
                SectionPos.blockToSectionCoord(pos.getZ())) != null;
    }

    // A member confirmed from its saved chunk takes the kind and settings saved with it; where it points, how it hangs
    // and its dock stay as last read, since they come from the blocks around it.
    @Nullable
    static MemberEntry fromSaved(MemberEntry held, @Nullable ChunkPeek.Saved saved) {
        if (held.type().screen()) return MemberEntry.screen(held.pos());
        if (saved == null) return null;
        SpeakerKind kind = saved.kind() != null ? saved.kind() : kindNamed(held.kind());
        if (kind == null) return null;
        boolean dockedBar = saved.dockedBar();
        SpeakerSettings settings = dockedBar
                ? SpeakerSettings.readSoundbar(saved.data()) : SpeakerSettings.read(saved.data(), "", kind);
        MemberEntry updated = held.withKind(dockedBar ? MemberEntry.Type.DOCKED_BAR : MemberEntry.Type.SPEAKER,
                        kind.name())
                .withSettings(settings.volumePercent(), settings.channelMode(),
                        SpeakerEndpoint.delayFrames(settings.delayMs()));
        if (!dockedBar) {
            updated = updated.withPlacement(Placement.sanitize(saved.data().getInt("placement", held.placement())));
        }
        return updated.withBookkeeping(held.events(), true);
    }

    @Nullable
    private static SpeakerKind kindNamed(String name) {
        for (SpeakerKind kind : SpeakerKind.values()) {
            if (kind.name().equals(name)) return kind;
        }
        return null;
    }

    private void confirm(MemberEntry seen) {
        if (seen.validated()) table.refresh(seen);
    }

    public static MemberValidation.Seen seen(Level level, BlockPos pos, boolean screen) {
        if (level.isOutsideBuildHeight(pos)) return MemberValidation.Seen.GONE;
        if (!level.isLoaded(pos)) return MemberValidation.Seen.UNLOADED;
        if (screen) {
            return WorldAccess.blockEntityIfLoaded(level, pos) instanceof ScreenBlockEntity found
                    ? MemberValidation.Seen.naming(packed(found.getReceiverPos())) : MemberValidation.Seen.GONE;
        }
        SpeakerEndpoint found = SpeakerEndpoint.at(level, pos);
        return found == null ? MemberValidation.Seen.GONE : MemberValidation.Seen.naming(packed(found.playsFor()));
    }

    // What the block at a listed position says of itself; unseen when it is not loaded or holds no member.
    static MemberEntry read(Level level, BlockPos pos, boolean screen) {
        if (screen) {
            return WorldAccess.blockEntityIfLoaded(level, pos) instanceof ScreenBlockEntity
                    ? MemberEntry.screen(pos.asLong()) : MemberEntry.unseen(pos.asLong(), true);
        }
        SpeakerEndpoint found = SpeakerEndpoint.at(level, pos);
        return found == null ? MemberEntry.unseen(pos.asLong(), false) : entryOf(found);
    }

    public static MemberEntry entryOf(SpeakerEndpoint member) {
        SpeakerSettingsS2CPacket.Placement at = member.placement();
        return MemberEntry.speaker(member.getBlockPos().asLong(), member instanceof ScreenBlockEntity,
                member.kind().name(), member.getVolumePercent(), member.getChannelMode(), member.getDelayFrames(),
                at.yawStep(), at.pitchStep(), at.hang(), at.docked(), at.dockX(), at.dockY(), at.dockZ(),
                Placement.sanitize(member.acousticPlacement()));
    }

    private static Long packed(@Nullable BlockPos pos) {
        return pos == null ? null : pos.asLong();
    }

    public void save(SaveView.Writer out) {
        out.putInt(FORMAT_KEY, MemberTable.FORMAT);
        SaveView.Writer list = out.child(MEMBERS_KEY);
        List<MemberEntry> members = table.members();
        list.putInt("count", members.size());
        for (int i = 0; i < members.size(); i++) write(list.child(Integer.toString(i)), members.get(i));
    }

    // A table from a newer format, or none at all, is rebuilt from the lists and filled as members are read.
    public void load(SaveView.Reader in, List<BlockPos> speakers, List<BlockPos> screens) {
        long[] listedSpeakers = packed(speakers);
        long[] listedScreens = packed(screens);
        List<MemberEntry> saved = new ArrayList<>();
        if (in.getInt(FORMAT_KEY, 0) == MemberTable.FORMAT) {
            SaveView.Reader list = in.child(MEMBERS_KEY);
            int count = Math.min(list.getInt("count", 0), listedSpeakers.length + listedScreens.length);
            for (int i = 0; i < count; i++) {
                MemberEntry entry = read(list.child(Integer.toString(i)));
                if (entry != null) saved.add(entry);
            }
        }
        table.load(MemberValidation.reconcile(listedSpeakers, listedScreens, saved));
    }

    public static long[] packed(List<BlockPos> positions) {
        long[] out = new long[positions.size()];
        for (int i = 0; i < out.length; i++) out[i] = positions.get(i).asLong();
        return out;
    }

    static void write(SaveView.Writer out, MemberEntry entry) {
        out.putLong("pos", entry.pos());
        out.putString("type", entry.type().id());
        out.putLong("events", entry.events());
        if (entry.type().screen()) return;
        out.putString("kind", entry.kind());
        out.putInt("trim", entry.trim());
        out.putString("channel", entry.channel().name());
        out.putInt("delay", entry.delayFrames());
        out.putInt("yaw", entry.yawStep());
        out.putInt("pitch", entry.pitchStep());
        out.putInt("hang", entry.hang());
        out.putInt("placement", entry.placement());
        if (!entry.docked()) return;
        out.putBoolean("docked", true);
        out.putInt("dockX", entry.dockX());
        out.putInt("dockY", entry.dockY());
        out.putInt("dockZ", entry.dockZ());
    }

    @Nullable
    private static MemberEntry read(SaveView.Reader in) {
        Long pos = in.getLongOrNull("pos");
        MemberEntry.Type type = MemberEntry.Type.byId(in.getString("type", ""));
        ChannelMode channel = channel(in.getString("channel", ChannelMode.MONO.name()));
        if (pos == null || type == null || channel == null) return null;
        long events = in.getLong("events", 0);
        if (type.screen()) return MemberEntry.screen(pos).withBookkeeping(events, false);
        return new MemberEntry(pos, type, in.getString("kind", ""), bounded(in.getInt("trim", 100), 0, 100), channel,
                bounded(in.getInt("delay", 0), 0, PcmRing.MAX_DELAY_FRAMES), bounded(in.getInt("yaw", 0), 0, 255),
                bounded(in.getInt("pitch", 0), Aim.MIN_PITCH_STEP, Aim.MAX_PITCH_STEP),
                bounded(in.getInt("hang", 1), 1, LineArrayHang.MAX_HANG), in.getBoolean("docked", false),
                dock(in, "dockX"), dock(in, "dockY"), dock(in, "dockZ"),
                Placement.sanitize(in.getInt("placement", Placement.UNMEASURED)), events, false);
    }

    private static int dock(SaveView.Reader in, String key) {
        return bounded(in.getInt(key, 0), Byte.MIN_VALUE, Byte.MAX_VALUE);
    }

    private static int bounded(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    @Nullable
    private static ChannelMode channel(String name) {
        for (ChannelMode mode : ChannelMode.values()) {
            if (mode.name().equals(name)) return mode;
        }
        return null;
    }
}
