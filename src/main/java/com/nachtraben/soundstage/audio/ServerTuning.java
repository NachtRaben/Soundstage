package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.data.DataException;
import com.nachtraben.soundstage.core.acoustics.data.Presets;
import com.nachtraben.soundstage.core.acoustics.data.Tuning;
import com.nachtraben.soundstage.core.acoustics.data.TuningState;
import com.nachtraben.soundstage.core.acoustics.data.TuningState.Op;
import com.nachtraben.soundstage.core.acoustics.data.TuningState.Result;
import com.nachtraben.soundstage.core.acoustics.data.TuningState.Snapshot;
import com.nachtraben.soundstage.core.acoustics.model.ForcedSky;
import com.nachtraben.soundstage.core.lifetime.LifetimeExecutor;
import com.nachtraben.soundstage.Lifetimes;
import com.nachtraben.soundstage.network.ClientBudget;
import com.nachtraben.soundstage.network.TuningC2SPacket;
import com.nachtraben.soundstage.network.TuningS2CPacket;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.platform.Operators;
import dev.armadeus.armalib.platform.Platform;
import dev.armadeus.armalib.platform.Players;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// The server's sound model, loaded from its saved set at start. Its own thread builds each model (tens of milliseconds)
// and writes the file; the server thread swaps the model in, logs it and sends it to every player.
public final class ServerTuning {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    private static final String FILE = "soundstage-sound-model.txt";
    private static final LifetimeExecutor<ExecutorService> BUILDER = Lifetimes.SERVER_RUN.executor(
            "Soundstage-Tuning", name -> Executors.newSingleThreadExecutor(DaemonThreads.named(name)));
    private static volatile TuningState state = new TuningState(Presets.bundled());
    private static Snapshot published = state.snapshot();
    private static String sentA;
    private static String sentB;

    private ServerTuning() {
    }

    public static void serverStarting() {
        reset(loadSaved());
        AcousticsData.use(published.model());
        LOGGER.info("Sound model: {}", TuningState.describe(published.playing(), published.model(), published.force()));
    }

    public static void serverStopped() {
        reset(new TuningState(Presets.bundled()));
        AcousticsData.reset();
    }

    private static TuningState loadSaved() {
        Presets presets = Presets.bundled();
        Path file = file();
        if (!Files.isRegularFile(file)) return new TuningState(presets);
        try {
            if (Files.size(file) > Tuning.MAX_CHARS * 4L) throw new IOException("larger than a sound model can be");
            List<String> dropped = new ArrayList<>();
            Tuning saved = TuningState.fromSaved(Files.readString(file, StandardCharsets.UTF_8), dropped::add);
            if (!dropped.isEmpty()) {
                LOGGER.warn("The saved sound model's {} no longer apply and were left out", String.join(", ", dropped));
            }
            return new TuningState(presets, saved, AcousticsData.build(saved));
        } catch (IOException | DataException | IllegalArgumentException e) {
            LOGGER.warn("The saved sound model in {} can't be used ({}); the mod's own model plays", file,
                    e.getMessage());
            return new TuningState(presets);
        }
    }

    private static Path file() {
        return Platform.configDirectory().resolve(FILE);
    }

    private static void write(String text) throws IOException {
        Path file = file();
        Path temp = file.resolveSibling(FILE + ".tmp");
        Files.writeString(temp, text, StandardCharsets.UTF_8);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static Result save(TuningState owner) {
        try {
            write(owner.snapshot().playing().text());
        } catch (IOException e) {
            LOGGER.warn("Couldn't save the sound model: {}", e.getMessage());
            return owner.refused("couldn't save: " + e.getMessage());
        }
        return owner.apply(Op.SAVE, "", "");
    }

    private static void reset(TuningState fresh) {
        state = fresh;
        published = fresh.snapshot();
        sentA = null;
        sentB = null;
        ForcedSky.use(ForcedSky.AUTO);
    }

    // On the server thread, from the packet: an operator's change
    // goes to the builder in order; anyone else's is dropped.
    public static void request(ServerPlayer player, TuningC2SPacket packet) {
        if (!Operators.isOperator(player)) return;
        if (!ClientBudget.TUNING.take(player.getUUID(), System.nanoTime())) return;
        MinecraftServer server = Players.level(player).getServer();
        TuningState owner = state;
        UUID who = player.getUUID();
        String name = Players.name(player);
        BUILDER.execute(() -> {
            Result result = packet.op() == Op.SAVE ? save(owner) : owner.apply(packet.op(), packet.key(),
                    packet.value());
            server.execute(() -> publish(server, owner, result, who, name));
        });
    }

    public static void joined(ServerPlayer player) {
        Network.sendToPlayer(player, packet(published, false, true, ""));
    }

    // From `/soundstage tuning`: the operator's game opens the page on the current state.
    public static void open(ServerPlayer player) {
        Network.sendToPlayer(player, packet(published, true, true, ""));
    }

    private static void publish(MinecraftServer server, TuningState owner, Result result, UUID who, String name) {
        if (owner != state) return;
        ServerPlayer asker = server.getPlayerList().getPlayer(who);
        if (result.refusal() != null) {
            if (asker != null) Network.sendToPlayer(asker, packet(published, false, false, result.refusal()));
            return;
        }
        Snapshot now = result.snapshot();
        Snapshot before = published;
        boolean modelChanged = now.model() != published.model() || now.force() != published.force();
        published = now;
        AcousticsData.use(now.model());
        ForcedSky.use(now.force());
        if (modelChanged) LOGGER.info("Sound model changed by {}: {}", name, TuningState.describe(now.playing(),
                now.model(), now.force()));
        if (now.saved() != before.saved()) LOGGER.info("Sound model saved by {} to {}", name, FILE);
        String a = now.slots()[0].text();
        String b = now.slots()[1].text();
        boolean texts = !a.equals(sentA) || !b.equals(sentB);
        sentA = a;
        sentB = b;
        TuningS2CPacket packet = packet(now, false, texts, "");
        for (ServerPlayer player : server.getPlayerList().getPlayers()) Network.sendToPlayer(player, packet);
    }

    private static TuningS2CPacket packet(Snapshot s, boolean open, boolean texts, String notice) {
        return new TuningS2CPacket(s.serial(), s.active(), s.force(), open, texts ? s.slots()[0].text() : null,
                texts ? s.slots()[1].text() : null, s.playingSaved(), notice);
    }
}
