package com.nachtraben.soundstage.audio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.nachtraben.soundstage.block.PortableSpeakerState;
import com.nachtraben.soundstage.core.carry.CarriedSessions;
import com.nachtraben.soundstage.core.carry.CarriedSessions.Saved;
import com.nachtraben.soundstage.core.carry.CarriedSessions.Where;
import com.nachtraben.soundstage.core.lifetime.LifetimeExecutor;
import com.nachtraben.soundstage.Lifetimes;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

final class CarriedSpeakerFile {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    // One writer, so a late periodic save can never land after the final one.
    private static final LifetimeExecutor<ExecutorService> WRITER = Lifetimes.SERVER_RUN.executor(
            "Soundstage-Carried-Speakers", name -> Executors.newSingleThreadExecutor(DaemonThreads.named(name)));

    private CarriedSpeakerFile() {}

    static Path path(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("soundstage").resolve("carried-speakers.json");
    }

    static void load(Path path, CarriedSessions<PortableSpeakerState> into) {
        if (!Files.isRegularFile(path)) return;
        try {
            JsonElement root = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8));
            JsonArray speakers = root.getAsJsonObject().getAsJsonArray("speakers");
            if (speakers == null) return;
            for (JsonElement element : speakers) {
                try {
                    Saved<PortableSpeakerState> saved = entry(element.getAsJsonObject());
                    if (saved != null) into.restore(saved);
                } catch (RuntimeException e) {
                    LOGGER.warn("Skipped one carried speaker in {} that could not be read: {}", path, e.toString());
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not read the carried speakers' saved state from {}: {}", path, e.toString());
            keepCopy(path);
        }
    }

    // A file that cannot be read at all is kept beside the new one, so the next save does not destroy it.
    private static void keepCopy(Path path) {
        try {
            Files.copy(path, path.resolveSibling(path.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not keep a copy of the unreadable file {}: {}", path, e.toString());
        }
    }

    private static Saved<PortableSpeakerState> entry(JsonObject speaker) {
        Where where = "placed".equals(speaker.get("where").getAsString()) ? Where.PLACED : Where.KEPT;
        PortableSpeakerState state = where == Where.PLACED || !speaker.has("state") ? null
                : PortableSpeakerState.CODEC.parse(JsonOps.INSTANCE, speaker.get("state")).result().orElse(null);
        if (where == Where.KEPT && state == null) return null;
        return new Saved<>(UUID.fromString(speaker.get("id").getAsString()), where,
                UUID.fromString(speaker.get("owner").getAsString()), speaker.get("used").getAsLong(), state);
    }

    static Future<?> save(Path path, List<Saved<PortableSpeakerState>> saved) {
        Runnable task = () -> write(path, saved);
        return WRITER.use(writer -> writer.submit(task));
    }

    static void saveAndWait(Path path, List<Saved<PortableSpeakerState>> saved) {
        try {
            save(path, saved).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            LOGGER.warn("Could not save the carried speakers' state to {}: {}", path, e.toString());
        }
    }

    private static void write(Path path, List<Saved<PortableSpeakerState>> saved) {
        JsonArray speakers = new JsonArray();
        for (Saved<PortableSpeakerState> each : saved) {
            JsonObject speaker = new JsonObject();
            speaker.addProperty("id", each.id().toString());
            speaker.addProperty("where", each.where() == Where.PLACED ? "placed" : "kept");
            speaker.addProperty("owner", each.owner().toString());
            speaker.addProperty("used", each.used());
            if (each.state() != null) {
                PortableSpeakerState.CODEC.encodeStart(JsonOps.INSTANCE, each.state()).result()
                        .ifPresent(state -> speaker.add("state", state));
            }
            speakers.add(speaker);
        }
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        root.add("speakers", speakers);
        try {
            Files.createDirectories(path.getParent());
            Path partial = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(partial, root.toString(), StandardCharsets.UTF_8);
            Files.move(partial, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not save the carried speakers' state to {}: {}", path, e.toString());
        }
    }
}
