package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.client.ClientLifetimes;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.data.Presets;
import com.nachtraben.soundstage.core.acoustics.data.Tuning;
import com.nachtraben.soundstage.core.acoustics.data.TuningState;
import com.nachtraben.soundstage.core.acoustics.model.ForcedSky;
import com.nachtraben.soundstage.core.lifetime.LifetimeExecutor;
import com.nachtraben.soundstage.network.TuningS2CPacket;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

// The server's sound model as this game holds it, for the length of a connection. Its two sets are built off the main
// thread and swapped in on it; in the server's own game the server has already swapped the shared model.
public final class ClientTuning {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    private static final LifetimeExecutor<ExecutorService> BUILDER = ClientLifetimes.WORLD.executor(
            "Soundstage-Tuning-Client", name -> Executors.newSingleThreadExecutor(DaemonThreads.named(name)));
    private static Tuning[] slots = builtIn();
    private static AcousticsData[] models = {AcousticsData.defaults(), AcousticsData.defaults()};
    private static int active;
    private static ForcedSky sky = ForcedSky.AUTO;
    private static int serial = -1;
    private static int slotsSerial = -1;
    private static String notice = "";
    private static boolean saved = true;
    private static Consumer<Boolean> page;
    private static final ModelBuilds BUILDS = new ModelBuilds();

    private ClientTuning() {
    }

    // The tuning page registers to hear each change; open asks it to show itself.
    public static void page(Consumer<Boolean> listener) {
        page = listener;
    }

    public static void receive(TuningS2CPacket packet) {
        if (packet.serial() < serial) return;
        boolean local = Minecraft.getInstance().hasSingleplayerServer();
        notice = packet.notice();
        saved = packet.saved();
        serial = packet.serial();
        active = packet.active();
        sky = packet.sky();
        if (packet.hasSlots()) {
            Tuning[] next;
            try {
                next = new Tuning[] {Tuning.parse(packet.slotA()), Tuning.parse(packet.slotB())};
            } catch (RuntimeException e) {
                LOGGER.warn("Sound model from the server could not be read; keeping the one in use: {}",
                        e.getMessage());
                return;
            }
            slots = next;
            slotsSerial = packet.serial();
            if (!local) build(next, BUILDS.start());
        }
        if (!local) {
            ForcedSky.use(sky);
            // A packet with new sets swaps when their build lands, never to models built from the old ones.
            if (slotsSerial >= 0 && BUILDS.current()) swap();
        }
        if (page != null) page.accept(packet.open());
    }

    private static void build(Tuning[] sets, int build) {
        BUILDER.execute(() -> {
            AcousticsData[] built = new AcousticsData[2];
            try {
                for (int i = 0; i < 2; i++) built[i] = AcousticsData.build(sets[i]);
            } catch (RuntimeException e) {
                LOGGER.warn("Sound model from the server could not be built; keeping the one in use: {}",
                        e.getMessage());
                return;
            }
            Minecraft.getInstance().execute(() -> {
                if (!BUILDS.land(build)) return;
                models = built;
                swap();
            });
        });
    }

    private static void swap() {
        AcousticsData model = models[active];
        if (model == AcousticsData.current()) return;
        AcousticsData.use(model);
        LOGGER.info("Sound model from the server: {}", TuningState.describe(slots[active], model, sky));
    }

    // Leaving the server: the jar's model and the sky as it is.
    public static void left() {
        slots = builtIn();
        models = new AcousticsData[] {AcousticsData.defaults(), AcousticsData.defaults()};
        active = 0;
        sky = ForcedSky.AUTO;
        serial = -1;
        slotsSerial = -1;
        BUILDS.reset();
        notice = "";
        saved = true;
        if (!Minecraft.getInstance().hasSingleplayerServer()) {
            AcousticsData.reset();
            ForcedSky.use(ForcedSky.AUTO);
        }
    }

    public static Tuning slot(int i) {
        return slots[i];
    }

    public static int active() {
        return active;
    }

    public static ForcedSky sky() {
        return sky;
    }

    public static String notice() {
        return notice;
    }

    public static boolean saved() {
        return saved;
    }

    private static Tuning[] builtIn() {
        Tuning t = Tuning.NONE.named(Presets.BUILT_IN);
        return new Tuning[] {t, t};
    }
}
