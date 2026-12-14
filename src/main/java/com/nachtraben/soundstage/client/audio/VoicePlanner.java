package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.core.PeakHold;
import com.nachtraben.soundstage.core.acoustics.AcousticsPlanner;
import com.nachtraben.soundstage.core.acoustics.LevelMix;
import com.nachtraben.soundstage.core.acoustics.VoiceBudget;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.model.Ambient;
import com.nachtraben.soundstage.core.acoustics.model.Bands;
import com.nachtraben.soundstage.core.acoustics.model.Hearing;
import com.nachtraben.soundstage.engine.EngineCaps;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

// Once a client tick, on the main thread: how loud each declared speaker's voice plays here, what its source is told,
// and which speakers of every heard receiver hold a voice. The audio packets only read what it publishes.
final class VoicePlanner {
    private AcousticsPlanner planner = new AcousticsPlanner(AcousticsData.current(), false);
    private boolean directionalAudio;
    private VoiceBudget budget = new VoiceBudget(AcousticsData.current().voices());
    private final ClientAmbient ambient = new ClientAmbient();
    private AcousticsPlanner.Speaker[] speakers = new AcousticsPlanner.Speaker[16];
    private ClientSpeaker[] owners = new ClientSpeaker[16];
    private AcousticsPlanner.Receiver[] plans = new AcousticsPlanner.Receiver[4];
    private boolean[] frozen = new boolean[4];
    private boolean[] whole = new boolean[4];
    private boolean[] idle = new boolean[4];
    private int planned;
    // While the tuning page or the level meter watches: the levels here against the floors, after each plan.
    private final AtomicInteger watchers = new AtomicInteger();
    private final LevelMix mix = new LevelMix();
    private final LevelMix liveMix = new LevelMix();
    private final LevelMix fastMix = new LevelMix();
    private final PeakHold peak = new PeakHold(Bands.COUNT);
    private final double[] scratch = new double[Bands.COUNT];
    private final double[] liveScratch = new double[Bands.COUNT];
    private final double[] fastScratch = new double[Bands.COUNT];
    private final double[] slowRead = new double[2 * Bands.COUNT];
    private final double[] fastRead = new double[2 * Bands.COUNT];
    private long peakAt;
    private volatile LevelsHere here;

    // The game hears at the camera, so the planner's ears are there, height included (a sneak or swim lowers them,
    // third person moves them behind); its ground stays at the player's feet.
    void tick(ClientAudioReceiver[] receivers, double x, double earY, double z, double feetY, float yaw, int slots) {
        int count = gather(receivers, x, earY, z, SoundPhysicsMods.occlusionRange());
        if (count > 0) {
            pannedAsTheDevice();
            AcousticsData model = AcousticsData.current();
            if (model != planner.data()) {
                planner = new AcousticsPlanner(model, directionalAudio);
                budget = new VoiceBudget(model.voices());
            }
            Ambient here = ambient.at(Minecraft.getInstance().level, x, earY, z);
            planner.planReach(here, x, feetY, earY, z, yaw, plans, receivers.length, speakers, count);
            budget.choose(speakers, count, frozen, whole, idle, receivers.length, slots);
            planner.planOutput(here, plans, receivers.length, speakers, count);
            if (watchers.get() > 0) this.here = heard(receivers, x, earY, z, here);
            for (int i = 0; i < count; i++) owners[i].takePlan(model);
            // An idle receiver keeps its last plan for the packets,
            // so the sound starts with its first packet on return.
            for (int r = 0; r < receivers.length; r++) {
                if (!idle[r]) publish(receivers[r]);
            }
        } else if (watchers.get() > 0) {
            peak.reset();
            here = floorsOnly(AcousticsData.current(), ambient.at(Minecraft.getInstance().level, x, earY, z));
        }
        // Speakers no longer planned are let go, so a forgotten receiver isn't kept alive here.
        if (count < planned) {
            Arrays.fill(owners, count, planned, null);
            Arrays.fill(speakers, count, planned, null);
        }
        if (receivers.length < plans.length) Arrays.fill(plans, receivers.length, plans.length, null);
        planned = count;
    }

    // Each watcher says so once when it starts and once when it stops; nothing is worked out with none.
    void watch(boolean on) {
        if (on) {
            watchers.incrementAndGet();
        } else if (watchers.updateAndGet(n -> Math.max(0, n - 1)) == 0) {
            here = null;
            peak.reset();
        }
    }

    // Outside any world nothing is planned: the last levels no longer hold.
    void nothingHeard() {
        here = null;
    }

    boolean watching() {
        return watchers.get() > 0;
    }

    // No receiver in earshot: no levels, and the floors a sound would have to rise over here, in dB SPL of what plays.
    private static LevelsHere floorsOnly(AcousticsData model, Ambient ambient) {
        double[] level = new double[Bands.COUNT];
        double[] floor = new double[Bands.COUNT];
        Arrays.fill(level, Double.NEGATIVE_INFINITY);
        for (int b = 0; b < Bands.COUNT; b++) {
            floor[b] = model.hearing().levelDb(b, ambient) + model.hearing().programmeLevelDb(b);
        }
        return new LevelsHere(null, 0.0, 0, level, level.clone(), level.clone(), level.clone(),
                Double.NEGATIVE_INFINITY,
                Double.NEGATIVE_INFINITY, floor, new double[Bands.COUNT], ambient);
    }

    LevelsHere here() {
        return here;
    }

    // Every receiver heard, added by power in each region: the model's steady level, and the music's own as it plays at
    // the heard position. The loudest receiver's position and fades go with them.
    private LevelsHere heard(ClientAudioReceiver[] receivers, double x, double y, double z, Ambient ambient) {
        Hearing hearing = planner.data().hearing();
        mix.clear();
        liveMix.clear();
        fastMix.clear();
        for (int r = 0; r < receivers.length; r++) {
            if (plans[r] == null) continue;
            receivers[r].liveLevels(planner.data().regions(), receivers[r].audibleSequenceThisFrame(), slowRead,
                    fastRead);
            double master = plans[r].masterDb();
            for (int b = 0; b < Bands.COUNT; b++) {
                double band = plans[r].bandDb(b);
                scratch[b] = band + hearing.programmeLevelDb(b);
                int right = Bands.COUNT + b;
                liveScratch[b] = LevelMix.liveDb(plans[r].bandDb(b, slowRead[b], slowRead[right]), master,
                        hearing.measuredRaiseDb());
                fastScratch[b] = LevelMix.liveDb(plans[r].bandDb(b, fastRead[b], fastRead[right]), master,
                        hearing.measuredRaiseDb());
            }
            mix.add(r, scratch);
            liveMix.add(r, liveScratch);
            fastMix.add(r, fastScratch);
        }
        if (mix.receivers() == 0) {
            peak.reset();
            return floorsOnly(planner.data(), ambient);
        }
        long now = System.nanoTime();
        peak.update(fastMix.levelDb(), Math.min(0.5, (now - peakAt) / 1e9));
        peakAt = now;
        int best = mix.loudest();
        BlockPos pos = receivers[best].receiverPos;
        double dx = pos.getX() + 0.5 - x;
        double dy = pos.getY() + 0.5 - y;
        double dz = pos.getZ() + 0.5 - z;
        double[] floor = new double[Bands.COUNT];
        double[] fade = new double[Bands.COUNT];
        for (int b = 0; b < Bands.COUNT; b++) {
            floor[b] = planner.floorDb(b) + hearing.programmeLevelDb(b);
            fade[b] = plans[best].fade(b);
        }
        return new LevelsHere(pos, Math.sqrt(dx * dx + dy * dy + dz * dz), mix.receivers(), mix.levelDb().clone(),
                liveMix.levelDb().clone(), fastMix.levelDb().clone(), peak.peakDb().clone(), mix.totalDb(),
                liveMix.totalDb(), floor, fade, ambient);
    }

    // On leaving a world, with the client's other state: nothing of its receivers is held until the next one plays.
    void forget() {
        Arrays.fill(owners, null);
        Arrays.fill(plans, null);
        Arrays.fill(speakers, null);
        planned = 0;
        planner = new AcousticsPlanner(AcousticsData.current(), directionalAudio);
    }

    // The device renders HRTF or not for the life of a sound engine; the planner pans as it does.
    private void pannedAsTheDevice() {
        EngineCaps caps = SpeakerFormat.caps();
        boolean hrtf = caps != null && caps.hrtf();
        if (hrtf == directionalAudio) return;
        directionalAudio = hrtf;
        planner = new AcousticsPlanner(AcousticsData.current(), hrtf);
    }

    private int gather(ClientAudioReceiver[] receivers, double x, double y, double z, double occlusionRange) {
        if (plans.length < receivers.length) {
            plans = new AcousticsPlanner.Receiver[receivers.length * 2];
            frozen = new boolean[receivers.length * 2];
            whole = new boolean[receivers.length * 2];
            idle = new boolean[receivers.length * 2];
        }
        int count = 0;
        for (int r = 0; r < receivers.length; r++) {
            ClientAudioReceiver receiver = receivers[r];
            plans[r] = prepare(receiver);
            frozen[r] = frozen(receiver);
            whole[r] = !JitterAudioStream.startsByDeviceClock();
            idle[r] = AudioDecoder.idle(receiver);
            for (ClientSpeaker speaker : receiver.declaredSpeakers()) {
                if (count == speakers.length) grow();
                owners[count] = speaker;
                AcousticsPlanner.Speaker plannedSpeaker = speaker.preparePlan(r);
                plannedSpeaker.externalOcclusion = externallyOccluded(plannedSpeaker, x, y, z,
                        SoundPhysicsMods.occlusionRange(occlusionRange, speaker));
                speakers[count++] = plannedSpeaker;
            }
        }
        return count;
    }

    private static boolean externallyOccluded(AcousticsPlanner.Speaker sp, double lx, double ly, double lz,
                                              double range) {
        if (range < 0.0) return false;
        if (Double.isInfinite(range)) return true;
        double dx = sp.x - lx;
        double dy = sp.y - ly;
        double dz = sp.z - lz;
        return dx * dx + dy * dy + dz * dz <= range * range;
    }

    // This tick's master, limit, crossover, effects share and programme; the planner keeps the rest across ticks.
    private static AcousticsPlanner.Receiver prepare(ClientAudioReceiver receiver) {
        AcousticsPlanner.Receiver plan = receiver.plan;
        plan.master = receiver.masterGain();
        plan.limit = AudioDecoder.reachLimit(receiver.receiverPos);
        plan.subwooferLinked = receiver.subwooferLinked;
        plan.crossoverHz = receiver.crossoverHz;
        plan.effectsShare = receiver.effects.share();
        plan.film = receiver.film;
        plan.playing = !receiver.streams.isEmpty();
        return plan;
    }

    private void grow() {
        speakers = Arrays.copyOf(speakers, speakers.length * 2);
        owners = Arrays.copyOf(owners, owners.length * 2);
    }

    // Without the device clock a voice can't join a playing group in step, so its speakers are chosen as the group
    // starts (reach aside, see `whole`), or when the server changes which speakers it has.
    private static boolean frozen(ClientAudioReceiver receiver) {
        int edits = receiver.declaredEdits();
        boolean changed = edits != receiver.plannedEdits;
        receiver.plannedEdits = edits;
        return !JitterAudioStream.startsByDeviceClock() && !receiver.streams.isEmpty() && !changed;
    }

    // A new plan for the packets only when which speakers hold a voice has changed.
    private static void publish(ClientAudioReceiver receiver) {
        Set<BlockPos> held = receiver.voices.targets();
        int voiced = 0;
        boolean changed = false;
        for (ClientSpeaker speaker : receiver.declaredSpeakers()) {
            if (!speaker.plan.voiced) continue;
            voiced++;
            changed |= !held.contains(speaker.pos());
        }
        if (!changed && voiced == held.size()) return;
        List<ClientSpeaker> chosen = new ArrayList<>(voiced);
        for (ClientSpeaker speaker : receiver.declaredSpeakers()) {
            if (speaker.plan.voiced) chosen.add(speaker);
        }
        chosen.sort((a, b) -> Float.compare(b.plan.heard, a.plan.heard));
        List<BlockPos> ordered = new ArrayList<>(chosen.size());
        Set<BlockPos> targets = new HashSet<>();
        for (ClientSpeaker speaker : chosen) {
            BlockPos pos = speaker.pos();
            ordered.add(pos);
            targets.add(pos);
        }
        receiver.voices = new ClientAudioReceiver.VoicePlan(List.copyOf(ordered), Set.copyOf(targets));
    }
}
