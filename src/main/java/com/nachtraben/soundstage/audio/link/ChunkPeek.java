package com.nachtraben.soundstage.audio.link;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.block.ReceiverBlockEntity;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.core.link.MemberTable;
import com.nachtraben.soundstage.core.link.MemberValidation;
import com.nachtraben.soundstage.core.link.PeekQueue;
import com.nachtraben.soundstage.registry.ModBlockEntities;
import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.platform.block.SaveView;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
//? if <1.21.11 {
import net.minecraft.nbt.Tag;
//?}
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

// Reads the saved data of chunks that hold members, without loading them, through the server's own chunk storage, and
// hands each result to the receivers that asked for it on the server thread.
public final class ChunkPeek {

    private static final String BLOCK_ENTITIES = "block_entities";
    private static final String OWN_IDS = SoundstageInit.MODID + ":";
    private static final String SCREEN_ID = OWN_IDS + "screen";
    private static final int NO_COORD = Integer.MIN_VALUE;

    // A block entity of this mod as its chunk saved it: its type's id, speaker kind if any, and its own data.
    public record Saved(String id, @Nullable SpeakerKind kind, SaveView.Reader data) {
        public boolean dockedBar() {
            return id.equals(SCREEN_ID) && kind == SpeakerKind.SOUNDBAR;
        }
    }

    private record Chunk(ResourceKey<Level> dimension, int x, int z) {}

    private record Waiter(ResourceKey<Level> dimension, BlockPos receiver) {}

    private record Returned(int generation, Chunk chunk, @Nullable CompoundTag tag, boolean ok) {}

    private static final PeekQueue<Chunk, Waiter> QUEUE = new PeekQueue<>();
    private static final Queue<Returned> RETURNED = new ConcurrentLinkedQueue<>();
    // A read that returns after its server stopped belongs to no queue.
    private static volatile int generation;

    private ChunkPeek() {}

    public static long now() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
    }

    public static void want(ServerLevel level, BlockPos receiver, int chunkX, int chunkZ) {
        QUEUE.want(new Chunk(level.dimension(), chunkX, chunkZ), new Waiter(level.dimension(), receiver.immutable()));
    }

    public static void forget(Level level, BlockPos receiver) {
        QUEUE.forget(new Waiter(level.dimension(), receiver));
    }

    public static void tick(MinecraftServer server) {
        long now = now();
        for (int i = 0; i < PeekQueue.APPLY_PER_TICK; i++) {
            Returned returned = RETURNED.poll();
            if (returned == null) break;
            if (returned.generation() == generation) apply(server, returned, now);
        }
        for (Chunk chunk : QUEUE.begin(now, MemberTable.stamp())) start(server, chunk);
    }

    public static void forgetAll() {
        generation++;
        QUEUE.clear();
        RETURNED.clear();
    }

    private static void start(MinecraftServer server, Chunk chunk) {
        int started = generation;
        ServerLevel level = server.getLevel(chunk.dimension());
        CompletableFuture<Optional<CompoundTag>> read;
        try {
            read = level == null ? CompletableFuture.failedFuture(new IllegalStateException("no such dimension"))
                    : level.getChunkSource().chunkMap.read(new ChunkPos(chunk.x(), chunk.z()));
        } catch (RuntimeException failure) {
            read = CompletableFuture.failedFuture(failure);
        }
        read.whenComplete((tag, failure) -> RETURNED.add(new Returned(started, chunk,
                failure == null ? tag.orElse(null) : null, failure == null)));
    }

    // A chunk with no saved data yet shows nothing either way, so it decides nothing.
    private static void apply(MinecraftServer server, Returned returned, long now) {
        PeekQueue.Done<Waiter> done = QUEUE.finished(returned.chunk(), returned.ok(), now);
        if (done.waiters().isEmpty()) return;
        Map<Long, Saved> found = returned.tag() == null ? null : members(returned.tag(), ModBlockEntities::speakerKind);
        for (Waiter waiter : done.waiters()) {
            ServerLevel level = server.getLevel(waiter.dimension());
            if (level != null && WorldAccess.blockEntityIfLoaded(level, waiter.receiver())
                    instanceof ReceiverBlockEntity receiver) {
                receiver.peeked(returned.chunk().x(), returned.chunk().z(), found, done.stamp());
            }
        }
    }

    // Every block entity of this mod in a saved chunk, by position.
    public static Map<Long, Saved> members(CompoundTag chunk, Function<String, SpeakerKind> speakerKind) {
        Map<Long, Saved> out = new HashMap<>();
        //? if >=1.21.11 {
        /*ListTag entities = chunk.getListOrEmpty(BLOCK_ENTITIES);
        for (int i = 0; i < entities.size(); i++) add(out, entities.getCompoundOrEmpty(i), speakerKind);
        *///?} else {
        ListTag entities = chunk.getList(BLOCK_ENTITIES, Tag.TAG_COMPOUND);
        for (int i = 0; i < entities.size(); i++) add(out, entities.getCompound(i), speakerKind);
        //?}
        return out;
    }

    private static void add(Map<Long, Saved> out, CompoundTag entity, Function<String, SpeakerKind> speakerKind) {
        SaveView.Reader data = SaveView.reader(entity);
        String id = data.getString("id", "");
        int x = data.getInt("x", NO_COORD), y = data.getInt("y", NO_COORD), z = data.getInt("z", NO_COORD);
        if (!id.startsWith(OWN_IDS) || x == NO_COORD || y == NO_COORD || z == NO_COORD) return;
        SpeakerKind kind = id.equals(SCREEN_ID)
                ? (data.getBoolean("soundbar", false) ? SpeakerKind.SOUNDBAR : null)
                : speakerKind.apply(id);
        out.put(BlockPos.asLong(x, y, z), new Saved(id, kind, data));
    }

    // What a saved chunk shows at a listed place, as a loaded member would: a screen listing needs a screen, a speaker
    // listing a speaker or a screen holding a docked bar, and either names the receiver it saved.
    public static MemberValidation.Seen seen(@Nullable Saved found, boolean screen) {
        if (found == null) return MemberValidation.Seen.GONE;
        boolean fits = screen ? found.id().equals(SCREEN_ID) : found.kind() != null;
        return fits ? MemberValidation.Seen.naming(found.data().getLongOrNull("receiverPos"))
                : MemberValidation.Seen.GONE;
    }
}
