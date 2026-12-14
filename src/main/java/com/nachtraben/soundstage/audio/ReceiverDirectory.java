package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.util.ServerTasks;
import com.nachtraben.soundstage.util.WorldAccess;
import com.nachtraben.soundstage.addon.ReceiverHooks;
import com.nachtraben.soundstage.api.receiver.Broadcast;
import com.nachtraben.soundstage.api.receiver.Receiver;
import com.nachtraben.soundstage.api.receiver.ReceiverKey;
import com.nachtraben.soundstage.api.receiver.ReceiverListener;
import com.nachtraben.soundstage.api.receiver.Receivers;
import com.nachtraben.soundstage.api.receiver.Selection;
import com.nachtraben.soundstage.core.IdentityScopedKey;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

// The receivers and party boxes loaded on the server, as the add-on API lists them, and their comings and goings.
public final class ReceiverDirectory {
    private static final Map<IdentityScopedKey<ServerLevel, BlockPos>, ReceiverHandle> LOADED =
            new ConcurrentHashMap<>();
    private static final Map<ServerLevel, String> DIMENSIONS = new ConcurrentHashMap<>();
    private static volatile MinecraftServer server;
    static final String CARRIED = "soundstage:carried/";

    public static final Receivers API = new Api("soundstage");

    // Each add-on's own view, so a warning about its filter names it.
    public static Receivers api(String addonId) {
        return new Api(addonId);
    }

    private record Api(String addonId) implements Receivers {
        @Override
        public boolean available() {
            return server != null;
        }

        @Override
        public Selection all() {
            return new ReceiverSelection(addonId, receiver -> true);
        }

        @Override
        public Selection in(String dimension) {
            return new ReceiverSelection(addonId, receiver -> receiver.key().dimension().equals(dimension));
        }

        @Override
        public Selection near(String dimension, double x, double y, double z, double radius) {
            double reach = radius * radius;
            return new ReceiverSelection(addonId, receiver -> {
                ReceiverKey key = receiver.key();
                double dx = key.x() + 0.5 - x;
                double dy = key.y() + 0.5 - y;
                double dz = key.z() + 0.5 - z;
                return key.dimension().equals(dimension) && dx * dx + dy * dy + dz * dz <= reach;
            });
        }

        @Override
        public Selection of(Collection<ReceiverKey> keys) {
            Set<ReceiverKey> chosen = new HashSet<>(keys);
            return new ReceiverSelection(addonId, receiver -> chosen.contains(receiver.key()));
        }

        @Override
        public Receiver at(ReceiverKey key) {
            ReceiverDirectory.onServerThread();
            for (ReceiverHandle handle : LOADED.values()) {
                if (handle.key().equals(key)) return handle;
            }
            return null;
        }

        @Override
        public List<Broadcast> broadcasts() {
            ReceiverDirectory.onServerThread();
            return List.copyOf(ReceiverBroadcasts.active());
        }

        @Override
        public Path worldDir() {
            MinecraftServer running = server;
            return running == null ? null : running.getWorldPath(LevelResource.ROOT).resolve("soundstage-addons")
                    .resolve(addonId).normalize();
        }

        @Override
        public void onServerThread(Runnable task) {
            MinecraftServer running = server;
            if (running == null || task == null) return;
            ServerTasks.post(running, () -> {
                try {
                    task.run();
                } catch (Throwable t) {
                    LoggerFactory.getLogger("Soundstage").warn("An add-on's server task failed: {}", t.toString());
                }
            });
        }
    }

    private ReceiverDirectory() {
    }

    public static void serverStarting(MinecraftServer starting) {
        server = starting;
    }

    // Posted first, so add-ons hear it before any receiver loads.
    public static void serverStarted() {
        ReceiverHooks.post("serverStarted", ReceiverListener::serverStarted);
    }

    // Once the sound has stopped: each receiver still loaded goes, then the server's stop, and add-ons hear it all
    // in this tick, before the server is gone.
    public static void afterSoundStopped() {
        for (ReceiverHandle handle : new ArrayList<>(LOADED.values())) {
            ReceiverHooks.post("unloaded", listener -> listener.unloaded(handle));
        }
        LOADED.clear();
        AddonReport.serverStopping();
        ReceiverHooks.post("serverStopping", ReceiverListener::serverStopping);
        ReceiverHooks.drain();
    }

    public static void serverStopped() {
        server = null;
        LOADED.clear();
        DIMENSIONS.clear();
        ReceiverHooks.forgetEvents();
    }

    // Every read and control of the API is the server thread's, as the block entities are.
    static void onServerThread() {
        MinecraftServer running = server;
        if (running == null || !running.isSameThread()) {
            throw new IllegalStateException("Soundstage's receivers are read and controlled on the server thread");
        }
    }

    static @Nullable MinecraftServer server() {
        return server;
    }

    static List<ReceiverHandle> loaded() {
        return new ArrayList<>(LOADED.values());
    }

    static boolean isLoaded(ServerLevel level, BlockPos pos) {
        return LOADED.containsKey(IdentityScopedKey.of(level, pos));
    }

    public static ReceiverHandle handle(ServerLevel level, BlockPos pos) {
        return handle(level, pos, key(level, pos));
    }

    static ReceiverHandle handle(ServerLevel level, BlockPos pos, ReceiverKey key) {
        ReceiverHandle loaded = LOADED.get(IdentityScopedKey.of(level, pos));
        return loaded != null ? loaded : new ReceiverHandle(level, pos.immutable(), key);
    }

    public static ReceiverKey key(ServerLevel level, BlockPos pos) {
        return key(dimension(level), pos, PortableAudioManager.sessionAt(pos));
    }

    // A carried speaker's key is its session's, so it stays the same wherever it goes, as the API promises.
    static ReceiverKey key(String dimension, BlockPos pos, @Nullable UUID carried) {
        if (carried != null) return carried(carried);
        return new ReceiverKey(dimension, pos.getX(), pos.getY(), pos.getZ());
    }

    static ReceiverKey carried(UUID session) {
        return new ReceiverKey(CARRIED + session, 0, 0, 0);
    }

    static boolean carried(ReceiverKey key) {
        return key.dimension().startsWith(CARRIED);
    }

    // Where the sound comes from: a carried speaker's carrier's block, any other receiver's own.
    static ReceiverKey where(ServerLevel level, BlockPos pos, ReceiverKey key) {
        BlockPos at = PortableAudio.isVirtualPos(pos) ? PortableAudioManager.carrierBlock(key, pos) : pos;
        return key(dimension(level), at, null);
    }

    public static @Nullable IAudioReceiver receiver(@Nullable ServerLevel level, @Nullable BlockPos pos) {
        if (level == null || pos == null) return null;
        if (PortableAudio.isVirtualPos(pos)) return PortableAudioManager.receiver(level, pos);
        return WorldAccess.blockEntityIfLoaded(level, pos) instanceof IAudioReceiver receiver ? receiver : null;
    }

    static String dimension(ServerLevel level) {
        return DIMENSIONS.computeIfAbsent(level, found -> {
            //? if >=1.21.11 {
            /*return found.dimension().identifier().toString();
            *///?} else {
            return found.dimension().location().toString();
            //?}
        });
    }

    // On the receiver's first server tick, once its saved state is back.
    public static void loaded(ServerLevel level, BlockPos pos) {
        ReceiverHandle handle = new ReceiverHandle(level, pos.immutable(), key(level, pos));
        if (LOADED.putIfAbsent(IdentityScopedKey.of(level, handle.pos()), handle) != null) return;
        ReceiverHooks.post("loaded", listener -> listener.loaded(handle));
        ReceiverBroadcasts.loaded(handle);
    }

    public static void unloaded(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        ReceiverHandle handle = LOADED.remove(IdentityScopedKey.of(serverLevel, pos));
        if (handle != null) ReceiverHooks.post("unloaded", listener -> listener.unloaded(handle));
    }

    public static void placed(Level level, BlockPos pos, @Nullable UUID by) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        ReceiverHandle handle = handle(serverLevel, pos);
        ReceiverHooks.post("placed", listener -> listener.placed(handle, by));
    }

    public static void removed(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        ReceiverHandle handle = handle(serverLevel, pos);
        ReceiverHooks.post("removed", listener -> listener.removed(handle));
    }
}
