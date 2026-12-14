package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.audio.link.PortableMembers;
import com.nachtraben.soundstage.addon.ReceiverHooks;
import com.nachtraben.soundstage.api.receiver.Action;
import com.nachtraben.soundstage.api.receiver.ReceiverKey;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.block.PortableMiniBlockEntity;
import com.nachtraben.soundstage.block.PortableSpeakerState;
import com.nachtraben.soundstage.block.ReceiverState;
import com.nachtraben.soundstage.block.speaker.AbstractSpeakerBlock;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.carry.CarriedSessions;
import com.nachtraben.soundstage.core.carry.CarriedSessions.Outcome;
import com.nachtraben.soundstage.core.carry.CarriedSessions.Placement;
import com.nachtraben.soundstage.core.carry.CarriedSessions.Start;
import com.nachtraben.soundstage.network.PacketThrottle;
import com.nachtraben.soundstage.network.PortableCarrierS2CPacket;
import com.nachtraben.soundstage.network.RemoteOpenS2CPacket;
import com.nachtraben.soundstage.registry.ModItems;
import com.nachtraben.soundstage.util.ItemData;
import com.nachtraben.soundstage.util.PlayerMessage;
import dev.armadeus.armalib.platform.Players;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReferenceArray;

// Everything here runs on the server thread; the live table is read from the audio threads too.
public final class PortableAudioManager {
    private static final CarriedSessions<PortableSpeakerState> SESSIONS = new CarriedSessions<>();
    private static final AtomicReferenceArray<Live> LIVE = new AtomicReferenceArray<>(PortableAudio.SLOTS);
    private static final Map<UUID, Live> BY_HOLDER = new HashMap<>();
    // Each carried speaker's carrier's last block by its key, kept after it is put away until its events have run.
    private static final Map<ReceiverKey, BlockPos> CARRIER_AT = new HashMap<>();
    // A creative player's cursor is client-only, so a stack being moved looks gone to the server for a moment.
    private static final long CREATIVE_CURSOR_GRACE_TICKS = 60;
    private static final long SAVE_EVERY_NANOS = TimeUnit.MINUTES.toNanos(5);
    private static @Nullable Path file;
    private static boolean dirty;
    private static long savedNanos;

    private PortableAudioManager() {}

    private static final class Live {
        final UUID id;
        final UUID holder;
        final ServerLevel level;
        final int slot;
        final ReceiverKey key;
        final BlockPos pos;
        final CarriedReceiver receiver;
        final PortableMembers members;
        final Set<UUID> hearers = new HashSet<>();
        final Set<UUID> current = new HashSet<>();
        int entityId;
        boolean held;
        long missingSince = -1;
        int toldVersion = -1;

        Live(UUID id, ServerPlayer holder, int slot, PortableSpeakerState state) {
            this.id = id;
            this.holder = holder.getUUID();
            this.level = Players.level(holder);
            this.slot = slot;
            this.pos = PortableAudio.virtualPos(slot);
            this.receiver = new CarriedReceiver(pos);
            this.members = receiver.members();
            this.key = ReceiverDirectory.carried(id);
            CARRIER_AT.put(key, holder.blockPosition());
            this.entityId = holder.getId();
            state.applyTo(receiver.receiverState());
        }
    }

    public static final class CarriedReceiver implements IAudioReceiver {
        private final ReceiverState state = new ReceiverState();
        private final List<BlockPos> speakers;
        private final PortableMembers members;
        private final AtomicInteger version = new AtomicInteger();
        private volatile boolean playing;

        CarriedReceiver(BlockPos pos) {
            this.speakers = List.of(pos);
            this.members = new PortableMembers(pos);
        }

        @Override
        public PortableMembers members() {
            return members;
        }

        @Override
        public ReceiverState receiverState() {
            return state;
        }

        @Override
        public void receiverChanged(boolean sendToClients) {
            if (sendToClients) version.incrementAndGet();
        }

        @Override
        public boolean isPlaying() {
            return playing;
        }

        @Override
        public void setPlaying(boolean playing) {
            if (this.playing == playing) return;
            this.playing = playing;
            version.incrementAndGet();
        }

        @Override
        public List<BlockPos> getSpeakers() {
            return speakers;
        }

        int version() {
            return version.get();
        }
    }

    static @Nullable IAudioReceiver receiver(ServerLevel level, BlockPos pos) {
        int slot = PortableAudio.slot(pos);
        Live live = slot < 0 ? null : LIVE.get(slot);
        return live != null && live.level == level ? live.receiver : null;
    }

    static @Nullable UUID sessionAt(BlockPos pos) {
        int slot = PortableAudio.slot(pos);
        Live live = slot < 0 ? null : LIVE.get(slot);
        return live == null ? null : live.id;
    }

    static BlockPos carrierBlock(ReceiverKey key, BlockPos pos) {
        BlockPos at = CARRIER_AT.get(key);
        return at == null ? pos : at;
    }

    public static void onItemUse(ServerPlayer player, ItemStack stack, boolean toggleOnly) {
        if (!stack.is(ModItems.speaker(SpeakerKind.PORTABLE_MINI).get())) return;
        if (!PacketThrottle.tryAcquire(PacketThrottle.Kind.PORTABLE_USE, player.getUUID(), millis())) return;
        UUID id = ItemData.portableSession(stack);
        Live live = BY_HOLDER.get(player.getUUID());
        if (toggleOnly && live != null && live.id.equals(id)) {
            if (!ReceiverActions.allow(live.level, live.pos, live.receiver, player, Action.CONTROL)) return;
            if (playing(live)) {
                pause(live);
                PlayerMessage.actionBar(player, Component.translatable("message.soundstage.portable.paused"));
                return;
            }
        }
        Live started = goLive(player, stack, id);
        if (started == null) return;
        if (toggleOnly && hasMedia(started)) {
            if (!ReceiverActions.allow(started.level, started.pos, started.receiver, player, Action.CONTROL)) return;
            // The page's own Play: the cap, then a paused or reclaimed
            // track resumed; a refusal tells the player itself.
            if (AudioManager.get().pressPlay(started.pos, started.level, player)) {
                PlayerMessage.actionBar(player, Component.translatable("message.soundstage.portable.playing"));
            }
            return;
        }
        Network.sendToPlayer(player, new RemoteOpenS2CPacket(started.pos));
    }

    public static void onScoop(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state,
                               PortableMiniBlockEntity mini) {
        if (!PacketThrottle.tryAcquire(PacketThrottle.Kind.PORTABLE_HANDOFF, player.getUUID(), millis())) return;
        TrackScheduler scheduler = mini.isLinkedExternally() ? null : AudioManagerState.scheduler(pos, level);
        boolean wasPlaying = scheduler != null && scheduler.isActivelyPlaying();
        UUID id = release(mini, player.getUUID());
        ItemStack stack = new ItemStack(ModItems.speaker(SpeakerKind.PORTABLE_MINI).get());
        ItemData.setFinish(stack, mini.getFinish());
        ItemData.setSettings(stack, mini.settings());
        ItemData.setBlockState(stack, AbstractSpeakerBlock.GRILLE, state.getValue(AbstractSpeakerBlock.GRILLE));
        ItemData.setPortableSession(stack, id);

        if (!level.removeBlock(pos, false)) return;
        level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6f, 1.15f);
        if (player.getMainHandItem().isEmpty()) {
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        } else if (!player.getInventory().add(stack)) {
            Block.popResource(level, pos, stack);
            return;
        }
        if (!wasPlaying) return;
        Live live = goLive(player, stack, id);
        if (live != null) {
            play(live);
            PlayerMessage.actionBar(player, Component.translatable("message.soundstage.portable.playing"));
        }
    }

    public static void onPlaced(ServerPlayer player, ServerLevel level, BlockPos pos, ItemStack stack,
                                PortableMiniBlockEntity block) {
        UUID stackId = ItemData.portableSession(stack);
        Live live = BY_HOLDER.get(player.getUUID());
        boolean handoff = live != null && live.id.equals(stackId);
        boolean wasPlaying = handoff && playing(live);
        PortableSpeakerState snapshot = handoff ? snapshot(live) : null;
        Placement<PortableSpeakerState> placed = SESSIONS.place(stackId, player.getUUID(), snapshot, millis());
        if (handoff) end(live);
        dirty = true;
        block.setSessionId(placed.id());
        if (placed.state() == null) return;
        block.applyPortableState(placed.state());
        if (wasPlaying) {
            block.setPlaying(true);
            AudioManager.get().getOrCreatePlayer(pos, level);
        }
    }

    public static void onMined(ServerPlayer player, PortableMiniBlockEntity mini, boolean drops) {
        release(mini, CarriedSessions.hand(player.getUUID(), drops));
    }

    public static void onRemoved(PortableMiniBlockEntity mini) {
        if (mini.getLevel() instanceof ServerLevel) release(mini, null);
    }

    // remover is the player whose hand takes the block, or null when anything else removes it.
    private static UUID release(PortableMiniBlockEntity mini, @Nullable UUID remover) {
        UUID released = mini.releasedId();
        if (released != null) return released;
        UUID owner = mini.getOwnerUUID() != null ? mini.getOwnerUUID() : remover;
        PortableSpeakerState state = mini.capturePortableState(SoundstageConfig.get().maxQueueSize());
        UUID id = SESSIONS.unplace(mini.portableSessionId(), owner == null ? new UUID(0, 0) : owner, remover, state,
                millis());
        mini.released(id);
        dirty = true;
        return id;
    }

    public static void tick(MinecraftServer server) {
        if (server == null) return;
        long ticks = server.getTickCount();
        if (!BY_HOLDER.isEmpty()) {
            for (int slot = 0; slot < PortableAudio.SLOTS; slot++) {
                Live live = LIVE.get(slot);
                if (live != null) tickLive(server, live, ticks);
            }
        }
        long now = System.nanoTime();
        if (dirty && file != null && now - savedNanos >= SAVE_EVERY_NANOS) {
            savedNanos = now;
            dirty = false;
            CarriedSpeakerFile.save(file, SESSIONS.saved(PortableAudioManager::liveSnapshot));
        }
    }

    private static void tickLive(MinecraftServer server, Live live, long ticks) {
        ServerPlayer player = server.getPlayerList().getPlayer(live.holder);
        if (player == null || !player.isAlive() || Players.level(player) != live.level) {
            pause(live);
            return;
        }
        if (carries(player, live.id)) {
            live.missingSince = -1;
        } else if (!stillInHand(player, live, ticks)) {
            pause(live);
            return;
        }
        if (ticks % 4 == 0) publish(player, live);
        if (ticks % 20 == 0) {
            TrackScheduler scheduler = AudioManagerState.scheduler(live.pos, live.level);
            if (scheduler != null) {
                scheduler.syncMetadata();
                scheduler.expireUndo(System.nanoTime());
            }
        }
    }

    private static boolean stillInHand(ServerPlayer player, Live live, long ticks) {
        if (!player.isCreative()) return false;
        if (live.missingSince < 0) live.missingSince = ticks;
        return ticks - live.missingSince < CREATIVE_CURSOR_GRACE_TICKS;
    }

    public static void forgetPlayer(ServerPlayer player) {
        Live live = BY_HOLDER.get(player.getUUID());
        if (live != null) pause(live);
        long now = millis();
        int size = player.getInventory().getContainerSize();
        for (int i = 0; i < size; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(ModItems.speaker(SpeakerKind.PORTABLE_MINI).get())) {
                SESSIONS.touch(ItemData.portableSession(stack), now);
            }
        }
    }

    public static void serverStarting(MinecraftServer server) {
        clearLive();
        SESSIONS.clear();
        file = CarriedSpeakerFile.path(server);
        CarriedSpeakerFile.load(file, SESSIONS);
        SESSIONS.expire(millis());
        dirty = false;
        savedNanos = System.nanoTime();
    }

    public static void serverStopping() {
        for (int slot = 0; slot < PortableAudio.SLOTS; slot++) {
            Live live = LIVE.get(slot);
            if (live != null) pause(live);
        }
        if (file != null) CarriedSpeakerFile.saveAndWait(file, SESSIONS.saved(PortableAudioManager::liveSnapshot));
        clearLive();
        SESSIONS.clear();
        file = null;
        dirty = false;
    }

    private static @Nullable Live goLive(ServerPlayer player, ItemStack stack, @Nullable UUID id) {
        Live current = BY_HOLDER.get(player.getUUID());
        if (current != null && current.id.equals(id)) return current;
        if (current != null) pause(current);
        Start<PortableSpeakerState> start = SESSIONS.start(id, player.getUUID(),
                PortableSpeakerState.fresh(player.getUUID()), millis());
        if (start.outcome() == Outcome.ELSEWHERE) {
            PlayerMessage.actionBar(player, Component.translatable("message.soundstage.portable.elsewhere"));
            return null;
        }
        if (start.outcome() != Outcome.LIVE) return null;
        if (!start.id().equals(id)) ItemData.setPortableSession(stack, start.id());
        Live live = new Live(start.id(), player, start.slot(), start.state());
        LIVE.set(live.slot, live);
        BY_HOLDER.put(live.holder, live);
        PortableAudio.SERVER.set(live.slot, live.entityId);
        dirty = true;
        publish(player, live);
        return live;
    }

    private static void play(Live live) {
        live.receiver.setPlaying(true);
        AudioManager.get().getOrCreatePlayer(live.pos, live.level);
    }

    private static boolean playing(Live live) {
        TrackScheduler scheduler = AudioManagerState.scheduler(live.pos, live.level);
        return scheduler != null && scheduler.isActivelyPlaying();
    }

    private static boolean hasMedia(Live live) {
        ReceiverState state = live.receiver.receiverState();
        return !state.currentTrackData().isEmpty() || !state.queueData().isEmpty();
    }

    private static void pause(Live live) {
        SESSIONS.pause(live.id, snapshot(live), millis());
        end(live);
        dirty = true;
    }

    private static PortableSpeakerState snapshot(Live live) {
        TrackScheduler scheduler = AudioManagerState.scheduler(live.pos, live.level);
        if (scheduler != null) scheduler.persistNow();
        return PortableSpeakerState.capture(live.receiver.receiverState(), SoundstageConfig.get().maxQueueSize());
    }

    private static @Nullable PortableSpeakerState liveSnapshot(UUID id) {
        for (Live live : BY_HOLDER.values()) {
            if (live.id.equals(id)) return snapshot(live);
        }
        return null;
    }

    private static void end(Live live) {
        LIVE.compareAndSet(live.slot, live, null);
        BY_HOLDER.remove(live.holder, live);
        PortableAudio.SERVER.clear(live.slot);
        MinecraftServer server = live.level.getServer();
        if (server != null && !live.hearers.isEmpty()) {
            PortableCarrierS2CPacket ended = PortableCarrierS2CPacket.ended(live.pos);
            for (UUID hearer : live.hearers) {
                ServerPlayer viewer = server.getPlayerList().getPlayer(hearer);
                if (viewer != null) Network.sendToPlayer(viewer, ended);
            }
        }
        live.hearers.clear();
        if (AudioManagerState.created()) AudioManager.get().removePlayer(live.pos, live.level);
        // After the events already queued for it, which name this block as where it played.
        ReceiverHooks.later(() -> CARRIER_AT.remove(live.key));
    }

    private static void clearLive() {
        for (int slot = 0; slot < PortableAudio.SLOTS; slot++) {
            LIVE.set(slot, null);
        }
        CARRIER_AT.clear();
        BY_HOLDER.clear();
        PortableAudio.SERVER.clearAll();
    }

    private static void publish(ServerPlayer owner, Live live) {
        BlockPos at = owner.blockPosition();
        CARRIER_AT.put(live.key, at);
        live.members.carriedAt(at);
        Set<ServerPlayer> heard = ReceiverAudiences.hearers(live.level, live.pos);
        boolean held = ItemData.hasPortableSession(owner.getMainHandItem(), live.id)
                || ItemData.hasPortableSession(owner.getOffhandItem(), live.id);
        int version = live.receiver.version();
        boolean changed = held != live.held || version != live.toldVersion || owner.getId() != live.entityId;
        live.held = held;
        live.toldVersion = version;
        live.entityId = owner.getId();
        PortableAudio.SERVER.set(live.slot, live.entityId);

        live.current.clear();
        PortableCarrierS2CPacket told = null;
        // Whoever hears the Mini is told where its carrier is, and its holder always, for the item's own controls.
        for (ServerPlayer candidate : live.level.players()) {
            if (candidate != owner && !heard.contains(candidate)) continue;
            live.current.add(candidate.getUUID());
            if (changed || !live.hearers.contains(candidate.getUUID())) {
                if (told == null) told = carrierPacket(live, held);
                Network.sendToPlayer(candidate, told);
            }
        }
        MinecraftServer server = live.level.getServer();
        if (server != null) {
            for (UUID old : live.hearers) {
                if (live.current.contains(old)) continue;
                ServerPlayer gone = server.getPlayerList().getPlayer(old);
                if (gone != null) Network.sendToPlayer(gone, PortableCarrierS2CPacket.ended(live.pos));
            }
        }
        live.hearers.clear();
        live.hearers.addAll(live.current);
    }

    private static PortableCarrierS2CPacket carrierPacket(Live live, boolean held) {
        ReceiverState state = live.receiver.receiverState();
        return new PortableCarrierS2CPacket(live.pos, live.entityId, held, true, live.receiver.isPlaying(),
                state.volume(), state.loopMode(), state.shuffle(), state.levelling(), state.locked(),
                state.ownerUUID());
    }

    // Still in the inventory or on the survival cursor: moving it between slots keeps it playing.
    private static boolean carries(ServerPlayer player, UUID id) {
        if (ItemData.hasPortableSession(player.containerMenu.getCarried(), id)) return true;
        int size = player.getInventory().getContainerSize();
        for (int i = 0; i < size; i++) {
            if (ItemData.hasPortableSession(player.getInventory().getItem(i), id)) return true;
        }
        return false;
    }

    private static long millis() {
        return System.currentTimeMillis();
    }
}
