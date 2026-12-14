package com.nachtraben.soundstage.core.acoustics.data;

import com.nachtraben.soundstage.core.acoustics.AirAbsorption;
import com.nachtraben.soundstage.core.acoustics.EqShape;
import com.nachtraben.soundstage.core.acoustics.VoiceRules;
import com.nachtraben.soundstage.core.acoustics.model.Coupling;
import com.nachtraben.soundstage.core.acoustics.model.Chain;
import com.nachtraben.soundstage.core.acoustics.model.ChainTables;
import com.nachtraben.soundstage.core.acoustics.model.ChannelContent;
import com.nachtraben.soundstage.core.acoustics.model.Fades;
import com.nachtraben.soundstage.core.acoustics.model.GroupCoherence;
import com.nachtraben.soundstage.core.acoustics.model.Hearing;
import com.nachtraben.soundstage.core.acoustics.model.KindSpec;
import com.nachtraben.soundstage.core.acoustics.model.Kinds;
import com.nachtraben.soundstage.core.acoustics.model.Part;
import com.nachtraben.soundstage.core.acoustics.model.PlacementLevels;
import com.nachtraben.soundstage.core.acoustics.model.Playback;
import com.nachtraben.soundstage.core.acoustics.model.Propagation;
import com.nachtraben.soundstage.core.acoustics.model.Regions;
import com.nachtraben.soundstage.core.acoustics.model.RenderingMap;
import com.nachtraben.soundstage.core.acoustics.model.SoundEngine;
import com.nachtraben.soundstage.core.acoustics.model.SpeakerLevel;
import com.nachtraben.soundstage.core.acoustics.model.SystemLevel;
import com.nachtraben.soundstage.core.acoustics.model.SystemReach;
import com.nachtraben.soundstage.core.acoustics.model.Volume;

import java.nio.file.Path;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

// Every tunable value of the sound model, read once from the kinds, constants and engine files and checked, as the
// immutable objects the planner, the delivery bound and the voicing are given.
public final class AcousticsData {
    private static final AcousticsData DEFAULT = AcousticsLoader.load(null);
    private static volatile AcousticsData current = DEFAULT;
    private static final int KEPT = 4;
    private static final Map<String, AcousticsData> BUILT = new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, AcousticsData> eldest) {
            return size() > KEPT;
        }
    };

    final Kinds kinds;
    final Regions regions;
    final Volume volume;
    final Playback playback;
    final Fades fades;
    final AirAbsorption air;
    final Propagation propagation;
    final Hearing hearing;
    final PlacementLevels placement;
    final SystemReach reach;
    final SoundEngine engine;
    final SpeakerLevel levels;
    final SystemLevel system;
    final EqShape eq;
    final GroupCoherence coherence;
    final Map<KindSpec, Chain> alone;
    final RenderingMap map;
    final VoiceRules voices;
    final double deliveryMarginBlocks;
    final double fullRangeCrossoverMaxHz;
    final double anchorDb;
    final double truePeakDbfs;
    final double subLevelDb;
    private final double soundSpeed;
    final String hash;
    final boolean overridden;
    final Tuning tuning;
    private final Map<String, AcousticsLoader.Key> keys;

    AcousticsData(AcousticsLoader.Parts p) {
        this.kinds = p.kinds;
        this.regions = p.regions;
        this.volume = p.volume;
        this.playback = p.playback;
        this.fades = p.fades;
        this.air = p.air;
        this.propagation = p.propagation;
        this.hearing = p.hearing;
        this.placement = p.placement;
        this.reach = new SystemReach(p.propagation, p.hearing, p.reach);
        this.engine = p.engine;
        this.levels = new SpeakerLevel(p.programme, p.placement, p.truePeakDbfs);
        this.coherence = new GroupCoherence(p.programme, p.soundSpeed, p.coherenceMaxLiftDb);
        this.system = new SystemLevel(p.engine, levels, new ChannelContent(p.correlation, p.filmChannelDb),
                p.propagation, p.soundSpeed, new Coupling(p.regions, p.soundSpeed, p.hangBlocks, p.inStepWavelengths));
        ChainTables tables = new ChainTables(coherence, p.propagation);
        Map<KindSpec, Chain> alone = new IdentityHashMap<>();
        for (KindSpec kind : p.kinds.all()) alone.put(kind, tables.chain(Part.alone(kind)));
        this.alone = Collections.unmodifiableMap(alone);
        this.eq = p.eq;
        this.map = p.map;
        this.voices = p.voices;
        this.deliveryMarginBlocks = p.deliveryMarginBlocks;
        this.fullRangeCrossoverMaxHz = p.fullRangeCrossoverMaxHz;
        this.anchorDb = p.anchorDb;
        this.truePeakDbfs = p.truePeakDbfs;
        this.subLevelDb = p.subLevelDb;
        this.soundSpeed = p.soundSpeed;
        this.hash = p.hash;
        this.overridden = p.overridden;
        this.tuning = p.tuning;
        this.keys = Collections.unmodifiableMap(p.keys);
    }

    // The bundled data, loaded once.
    public static AcousticsData defaults() {
        return DEFAULT;
    }

    // The model in use: the bundled one unless a tuning is applied. Read it where it
    // is used; hold what is built from it only with the instance it was built from.
    public static AcousticsData current() {
        return current;
    }

    // The bundled files with a tuning's values, checked as the files are; a few recent models are kept, so switching
    // back and forth builds each once. Throws DataException for a value the files would refuse.
    public static AcousticsData build(Tuning tuning) {
        if (tuning.isEmpty()) return DEFAULT;
        String values = tuning.valuesText();
        synchronized (BUILT) {
            AcousticsData kept = BUILT.get(values);
            if (kept != null) return kept;
        }
        AcousticsData built;
        try {
            built = AcousticsLoader.load(null, tuning);
        } catch (DataException e) {
            throw e;
        } catch (RuntimeException e) {
            // A model part can refuse a combination no single row's range catches, such as region edges and centres.
            throw new DataException("tuning", 0, String.valueOf(e.getMessage()));
        }
        synchronized (BUILT) {
            BUILT.put(values, built);
        }
        return built;
    }

    // Makes data the model in use; readers see it on their next read.
    public static void use(AcousticsData data) {
        current = data;
    }

    public static void reset() {
        current = DEFAULT;
    }

    // The values this model was built with over the bundled files.
    public Tuning tuning() {
        return tuning;
    }

    // Every tunable key in file order: constants, engine, then kind.<id>.<column>.
    public Iterable<String> keys() {
        return keys.keySet();
    }

    // A key's value as this model read it, or null for a key that does not exist.
    public String text(String key) {
        AcousticsLoader.Key k = keys.get(key);
        return k == null ? null : k.text();
    }

    public String unit(String key) {
        AcousticsLoader.Key k = keys.get(key);
        return k == null ? null : k.unit();
    }

    // The bundled files, each replaced by its namesake in overrideDir when there is one there; null for none.
    public static AcousticsData load(Path overrideDir) {
        return AcousticsLoader.load(overrideDir);
    }

    // SHA-256 of the three files' bytes as loaded, in hex: equal on two sides means the same model.
    public String hash() {
        return hash;
    }

    public boolean overridden() {
        return overridden;
    }

    public Kinds kinds() {
        return kinds;
    }

    public Regions regions() {
        return regions;
    }

    public Volume volume() {
        return volume;
    }

    public Playback playback() {
        return playback;
    }

    public Fades fades() {
        return fades;
    }

    public AirAbsorption air() {
        return air;
    }

    public Propagation propagation() {
        return propagation;
    }

    public Hearing hearing() {
        return hearing;
    }

    public PlacementLevels placement() {
        return placement;
    }

    public SystemReach reach() {
        return reach;
    }

    public SoundEngine engine() {
        return engine;
    }

    public SpeakerLevel levels() {
        return levels;
    }

    public SystemLevel system() {
        return system;
    }

    public RenderingMap map() {
        return map;
    }

    public GroupCoherence coherence() {
        return coherence;
    }

    // Each kind's chain alone in its usual place (Part.alone), as the delivery bound and a speaker's own reach take it.
    public Chain chainAlone(KindSpec kind) {
        return alone.get(kind);
    }

    public EqShape eq() {
        return eq;
    }

    public VoiceRules voices() {
        return voices;
    }

    // A listener walks at most this far between two of the server's rechecks, so one admitted at the bound plus this
    // hears every step; the client keeps a receiver by the same rule.
    public double deliveryMarginBlocks() {
        return deliveryMarginBlocks;
    }

    // The SPL a 0 dBFS recording plays at with unity transfer: physics runs in dB SPL, rendering in dB under this.
    public double anchorDb() {
        return anchorDb;
    }

    // The programme's true peak, assumed until the server measures each track.
    public double truePeakDbfs() {
        return truePeakDbfs;
    }

    // How far above its rating a subwoofer plays, in dB; 0 plays at the rating.
    public double subLevelDb() {
        return subLevelDb;
    }

    // The speed of sound in air, metres per second.
    public double soundSpeed() {
        return soundSpeed;
    }

    // Full-range cabinets split from a subwoofer no higher than this.
    public double fullRangeCrossoverMaxHz() {
        return fullRangeCrossoverMaxHz;
    }
}
