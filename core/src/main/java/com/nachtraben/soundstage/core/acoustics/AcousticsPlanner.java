package com.nachtraben.soundstage.core.acoustics;

import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.SpeakerAcoustics;
import com.nachtraben.soundstage.core.acoustics.SourceProperties.Falloff;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.model.AirLoss;
import com.nachtraben.soundstage.core.acoustics.model.Ambient;
import com.nachtraben.soundstage.core.acoustics.model.Bands;
import com.nachtraben.soundstage.core.acoustics.model.Chain;
import com.nachtraben.soundstage.core.acoustics.model.ChainPairs;
import com.nachtraben.soundstage.core.acoustics.model.ChainTables;
import com.nachtraben.soundstage.core.acoustics.model.ChannelContent;
import com.nachtraben.soundstage.core.acoustics.model.Coupling;
import com.nachtraben.soundstage.core.acoustics.model.Directivity;
import com.nachtraben.soundstage.core.acoustics.model.Fades;
import com.nachtraben.soundstage.core.acoustics.model.Ground;
import com.nachtraben.soundstage.core.acoustics.model.KindSpec;
import com.nachtraben.soundstage.core.acoustics.model.PanTable;
import com.nachtraben.soundstage.core.acoustics.model.Part;
import com.nachtraben.soundstage.core.acoustics.model.Placement;
import com.nachtraben.soundstage.core.acoustics.model.Playback;
import com.nachtraben.soundstage.core.acoustics.model.Propagation;
import com.nachtraben.soundstage.core.acoustics.model.RenderingMap;
import com.nachtraben.soundstage.core.acoustics.model.ReachTaper;
import com.nachtraben.soundstage.core.acoustics.model.Regions;
import com.nachtraben.soundstage.core.acoustics.model.SpeakerLevel;
import com.nachtraben.soundstage.core.acoustics.model.SpeakerReach;
import com.nachtraben.soundstage.core.acoustics.model.SystemBound;
import com.nachtraben.soundstage.core.acoustics.model.SystemLevel;
import com.nachtraben.soundstage.core.acoustics.model.Volume;
import com.nachtraben.soundstage.core.dsp.SpeakerCrossovers;

import java.util.Arrays;

// Once a client tick, on the main thread: planReach() finds audibility for VoiceBudget, then planOutput() maps the
// voiced speakers of every active receiver and produces each voice's volume, excess gain, band shape and air.
public final class AcousticsPlanner {
    // One receiver heard here. The caller keeps these and sets the first five fields each tick.
    public static final class Receiver {
        // Linear master gain as the stream plays it (Volume.playedGain): 0 at 0%, ~0.4169 at 50%, 1 at 100%, and
        // above 100% what the stream's limiter leaves of the drive, up to 2 at 200%.
        public float master = 1.0f;
        public int limit;
        public boolean subwooferLinked;
        public int crossoverHz = SpeakerCrossovers.DEFAULT_HZ;
        // The effects channel's measured share of a 5.1 programme's low end, 0 for stereo.
        public double effectsShare;
        // False while its programme is stopped: it then takes no part in the scene's top.
        public boolean playing = true;
        // True while it plays a film's six channels, which its speakers play as SurroundDownmix routes them.
        public boolean film;
        // Written by planOutput(): the map's input per region this tick at 100% master, before smoothing: the played
        // sum less trimRefDb, the gain its players already take off it.
        public final double[] mapInputDb = new double[Bands.COUNT];
        // Per region: the power-weighted mean trim, in dB, of the voices that sound in it.
        public final double[] trimRefDb = new double[Bands.COUNT];
        private final double[] mapHeldDb = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
        private final double[] mapShiftDb = new double[Bands.COUNT];
        // Per region, what every voice is lifted by besides its coherence so the engine's sum of the band shapes it
        // plays, phase and all, is the real sum; written by planReach().
        private final double[] shapeLiftDb = new double[Bands.COUNT];
        // Written by planOutput(): the voiced speakers' transfer here at 100% master, trims included, on the louder
        // output channel, and the shift its rendering map and the scene's top give every voice.
        public final double[] demandDb = new double[Bands.COUNT];
        public final double[] shiftDb = new double[Bands.COUNT];
        // Written by planOutput(): each region on the louder output channel as the voices render it, after the map,
        // the top and the master, trims and audibility fades included.
        public final double[] renderedDb = new double[Bands.COUNT];
        // Written by planReach(): the master as the stream plays it, in dB.
        double masterDb = Double.NEGATIVE_INFINITY;
        double effectsDb;
        int programme = ChannelContent.STEREO;
        int first;
        int count;
        private int levelledCount = -1;
        private final SystemBound bound = new SystemBound();
        // Its members' distinct chains and their pairs' coherence tables, refreshed when its parts change.
        private final ChainPairs pairs = new ChainPairs();
        // Its coherence members in order along x (orderAlongX).
        private int[] alongX = new int[0];
        private final double[] bandDb = new double[Bands.COUNT];
        private final double[] earTerms = new double[Bands.COUNT * SystemLevel.EAR_TERMS];
        private final double[] fade = new double[Bands.COUNT];
        private final double[] voicedPowL = new double[Bands.COUNT];
        private final double[] voicedPowR = new double[Bands.COUNT];
        private final double[] renderedPowL = new double[Bands.COUNT];
        private final double[] renderedPowR = new double[Bands.COUNT];
        private ReachTaper taper = ReachTaper.NONE;
        private int taperLimit = -1;
        private Ambient taperAmbient;
        private boolean taperStale = true;
        // What its reach was last worked out from, by which planner, and how many times it has been: a tick that reads
        // the same reuses it (reachReading).
        private AcousticsPlanner reachBy;
        private int reachWorkings;
        private double reachX;
        private double reachY;
        private double reachEar;
        private double reachZ;
        private float reachYaw;
        private Ambient reachAmbient;
        private float reachMaster;
        private int reachLimit;
        private boolean reachLinked;
        private int reachCrossoverHz;
        private boolean reachFilm;
        private int reachCount;
        // The reach working and effects level its output was last worked out from (outputKept).
        private int outputWorking = -1;
        private double outputEffectsDb = Double.NaN;

        // The bend to the reach cap the planner last gave this receiver's sound.
        public ReachTaper bend() {
            return taper;
        }

        // The stream's master as last worked out, in dB: 0 at 100%, negative below.
        public double masterDb() {
            return masterDb;
        }

        // Its level in a region where the listener stood at the last planReach, every speaker summed, in dB SPL.
        public double bandDb(int band) {
            return bandDb[band];
        }

        // The same level with the music's left and right at these levels in the region, in dB against the programme's
        // own: right-only music from a left-only speaker is silent, though both channels' average is not.
        public double bandDb(int band, double leftDb, double rightDb) {
            return SystemLevel.earDb(earTerms, band * SystemLevel.EAR_TERMS, Math.pow(10.0, leftDb / 10.0),
                    Math.pow(10.0, rightDb / 10.0));
        }

        // Its natural fade in a region there, 0 silent to 1 full.
        public double fade(int band) {
            return fade[band];
        }
    }

    // One declared speaker, as the game knows it this tick. The caller keeps these and updates them in place.
    public static final class Speaker {
        public double x;
        public double y;
        public double z;
        public SpeakerAcoustics acoustics;
        // The speaker's own 0 to 1 trim and the receiver it follows, by index into receivers.
        public float gain = 1.0f;
        public int receiver;
        // What the level model reads: kind, trim, channel and delay, measured placement and external occlusion. The
        // planner sets spec from its own kind table.
        public KindSpec spec;
        public int trimPercent = 100;
        public ChannelMode channel = ChannelMode.MONO;
        public int delayFrames;
        public int placement = Placement.UNMEASURED;
        public boolean externalOcclusion;
        public float dirX;
        public float dirY;
        public float dirZ;
        public boolean pocket;
        // How many boxes its line-array hang has, as the server declares it: a stack's fifth box starts its own hang.
        public int hang = 1;
        // Written by planReach() and planOutput().
        public float volume = 1.0f;
        public float excessGain = 1.0f;
        public SourceProperties properties;
        public boolean inReach;
        public float heard = Float.NEGATIVE_INFINITY;
        public BandEq.Target eq = BandEq.Target.FLAT;
        // Its hold alone as a band shape, which the drawn cones take so they move as the played ones do.
        public BandEq.Target hold = BandEq.Target.FLAT;
        // The band shape its unfaded targets before the map would take, never played: what it misses of them is what
        // the voice misses before the map, which its level and the map's input count, and no fade moves.
        private BandEq.Target premapEq = BandEq.Target.FLAT;
        public int airStep = AirAbsorption.NO_STEP;
        public float airMetres;
        public double reachBlocks;
        // Kept by VoiceBudget across ticks.
        public boolean voiced;
        public int fadeTicks;
        public int challengeTicks;
        public boolean voicedBeforeIdle;

        // Cached model view of this speaker, rebuilt only when its inputs change.
        private Part part;
        private Chain chain;
        private int chainIndex;
        private KindSpec partSpec;
        // The planner its part and chain are from: another planner's chain belongs to another model and chain table.
        private AcousticsPlanner partBy;
        private Part.CrossoverType partSide;
        private double partSplitHz;
        private int partPlacement = Placement.UNMEASURED;
        private boolean partMuffled;
        private boolean partCharacterPeaks;
        private int partStack;
        // How many of its receiver's speakers stand in the column under a subwoofer, touching it.
        private int stackBelow;
        private Part levelPart;
        private double levelMasterDb = Double.NaN;
        private int levelTrimPercent = -1;
        private ChannelMode levelChannel;
        private Receiver levelledBy;
        private double levelDriveDb;
        // The subwoofer level for a subwoofer, else 0: a gain before the speaker's own trim.
        private double driveDb;
        // Per region at 1 m: p1Db in dB SPL carries master and trim for reach; demand1Db is the transfer at 100%
        // master with the trim, in dB under the anchor, its cones held as the real drive holds them (holdDb).
        private final double[] p1Db = new double[Bands.COUNT];
        private final double[] demand1Db = new double[Bands.COUNT];
        private final double[] holdDb = new double[Bands.COUNT];
        private final double[] holdWantDb = new double[Bands.COUNT];
        private double holdDriveDb;
        private double trimDb;
        private final double[] placeDb = new double[Bands.COUNT];
        // Each region's loss on the way here, weighed by its own chain; and what of it the voice's own gain and band
        // shape carry: the ground, and the air too where no air filter takes it.
        private final double[] lossDb = new double[Bands.COUNT];
        private final double[] carriedDb = new double[Bands.COUNT];
        private final double[] levelDb = new double[Bands.COUNT];
        private final double[] polarDb = new double[Bands.COUNT];
        private final double[] groundDb = new double[Bands.COUNT];
        // The receiver's partial coherence against the engine's sum, the same for every member.
        private final double[] coherenceDb = new double[Bands.COUNT];
        // Where an array element really stands for its phase: in a straight array of real elements along its hang,
        // whose top block is hangTop.
        private int hangTop;
        private double repX;
        private double repY;
        private double repZ;
        private double repDistance;
        // Its transfer per region here at 100% master before the map, trims included, while voiced.
        private final double[] voiceDb = new double[Bands.COUNT];
        // What its band shape plays a region at before the map against its own unfaded target there (missDb), and
        // after it against that played level shifted, with the voice's fades (shapeMissDb).
        private final double[] missDb = new double[Bands.COUNT];
        private final double[] shapeMissDb = new double[Bands.COUNT];
        // Each region's audibility fade against its loudest region's, in dB, 0 or less.
        private final double[] fadeDb = new double[Bands.COUNT];
        // Its target per region against the reference band before the map and the fades: polar, loss, coherence, place
        // and what its cones hold back.
        private final double[] relDb = new double[Bands.COUNT];
        // Directional Audio's lift for its band shape per region, on its own chain; 0 without it.
        private final double[] liftDb = new double[Bands.COUNT];
        // Its two output channels' gains per region at the listener's heading, by the engine's pan.
        private final double[] panL = new double[Bands.COUNT];
        private final double[] panR = new double[Bands.COUNT];
        private final SpeakerReach alone = new SpeakerReach();
        private double distance;
        private double spreadDb;
        private double taperDb;
        private double systemMarginDb;
        // What its receiver's reach last read of it, which receiver, in which of its workings and at which place
        // among its speakers (samePlace, sameSettings).
        private Receiver readBy;
        private int readWorking;
        private int readIndex;
        private double readX;
        private double readY;
        private double readZ;
        private float readDirX;
        private float readDirY;
        private float readDirZ;
        private boolean readPocket;
        private SpeakerAcoustics readKind;
        private int readTrimPercent;
        private ChannelMode readChannel;
        private int readDelayFrames;
        private int readHang;
        private int readPlacement;
        private boolean readOcclusion;
        private BandEq.Target readEq;
        private BandEq.Target readPremapEq;
        // Whether it was voiced when its receiver's output was last worked out.
        private boolean outputVoiced;

        // The receiver's partial coherence against the engine's sum, written by planReach().
        public double coherenceDb(int band) {
            return coherenceDb[band];
        }

        // Its loss on the way here in a region, spreading, air and ground, written by planReach().
        public double lossDb(int band) {
            return lossDb[band];
        }

        // Its level in a region here at 100% master before the map,
        // trims included, written by planOutput() while voiced.
        public double voiceDb(int band) {
            return voiceDb[band];
        }

        // Where an array element stands for its phase, written by planReach().
        double representedY() {
            return repY;
        }

        double representedZ() {
            return repZ;
        }

        // Sets the identity fields from what the settings packet declared; nothing is allocated.
        public void identify(SpeakerAcoustics kind, int trim, ChannelMode channelMode, int delay,
                int measuredPlacement) {
            acoustics = kind;
            trimPercent = trim;
            gain = trim / 100.0f;
            channel = channelMode;
            delayFrames = delay;
            placement = measuredPlacement;
        }
    }

    // What a receiver's reach reads this tick against its last working (reachReading).
    private static final int CHANGED = 0;
    private static final int PLACED = 1;
    private static final int KEPT = 2;
    // A speaker of no known kind keeps the game's own range and falloff.
    private static final float UNKNOWN_KIND_RANGE = 32.0f;
    private static final SourceProperties UNKNOWN_KIND = SourceProperties.vanilla(UNKNOWN_KIND_RANGE);
    // The map's shift before it acts, never written.
    private static final double[] NO_SHIFT = new double[Bands.COUNT];

    private final AcousticsData data;
    private final PanTable pan;
    private final double[] makeupDb = new double[Bands.COUNT];
    private final double[] makeupGain = new double[Bands.COUNT];
    // The engine's power straight ahead per region grid point with Directional Audio, which band shapes are fitted
    // under; null without it.
    private final double[] enginePower;
    private final boolean directionalAudio;
    private final Playback playback;
    private final Fades fades;
    private final Propagation propagation;
    private final SystemLevel system;
    private final EqShape eq;
    private final float maxMaster;
    private final double[] hearDb = new double[Bands.COUNT];
    private final double[] hearPower = new double[Bands.COUNT];
    private final double[] fadeOf = new double[Bands.COUNT];
    private final double[] targetDb = new double[Bands.COUNT];
    private final double[] powLR = new double[2];
    private final ChannelContent content;
    private final ChainTables chains;
    // Per region: the receiver's coherence against the engine's sum with every band shape flat.
    private final double[] pathDb = new double[Bands.COUNT];
    // A voice's band shape's shift per region: the map's and the shape lift.
    private final double[] playShiftDb = new double[Bands.COUNT];
    // Per region: the physical sum, the engine's with flat band shapes and with the shapes it plays, left and right.
    private final double[] coSums = new double[Bands.COUNT * 6];
    private static final double[] FLAT_TERMS = flatTerms();
    private final RenderingMap map;
    private double[] members = new double[16];
    private int[] groupOf = new int[16];
    private int[] groupChain = new int[16];
    private int[] groupDelays = new int[16];
    private double[] groupDelayM = new double[16];
    private int voicedGroups;
    private ChannelMode[] memberChannels = new ChannelMode[16];
    private Part[] memberParts = new Part[16];
    private Chain[] memberChains = new Chain[16];
    // One path's ground rows as power ratios, and the other partition's loss on it, for the gate.
    private final double[] rowPowers = new double[Ground.ROWS];
    private final double[] otherLossDb = new double[Bands.COUNT];
    private final double[] worldDb = new double[Bands.COUNT];
    // Per member: its amplitude on each output channel, and its band shape's terms (BandEq.Target.term), in one region.
    private double[] memberAmpL = new double[16];
    private double[] memberAmpR = new double[16];
    private double[] memberShape = new double[Regions.TERMS * 16];
    private double[] coAmpL = new double[Bands.COUNT * 16];
    private double[] coAmpR = new double[Bands.COUNT * 16];
    private double[] coDist = new double[16];
    private int[] coChain = new int[16];
    private double[] coDelay = new double[16];
    private ChannelMode[] coMode = new ChannelMode[16];
    private KindSpec[] coKind = new KindSpec[16];
    private double[] coAt = new double[3 * 16];
    private int[] coSpeaker = new int[16];
    private int[] coHang = new int[16];
    private int coGroups;
    private double[] memberAt = new double[3 * 16];
    private double[] channelScratch = new double[SystemLevel.GROUP * 16];

    public AcousticsPlanner(AcousticsData data) {
        this(data, false);
    }

    // With Directional Audio the engine renders HRTF, and voices are panned by its table.
    public AcousticsPlanner(AcousticsData data, boolean directionalAudio) {
        this.data = data;
        this.pan = data.engine().pan(directionalAudio);
        this.directionalAudio = directionalAudio;
        this.enginePower = data.engine().aheadPower(directionalAudio);
        for (int b = 0; b < Bands.COUNT; b++) {
            makeupDb[b] = data.engine().makeupDb(directionalAudio, b);
            makeupGain[b] = Math.pow(10.0, makeupDb[b] / 20.0);
        }
        this.playback = data.playback();
        this.fades = data.fades();
        this.propagation = data.propagation();
        this.system = data.system();
        this.content = system.content();
        this.chains = new ChainTables(data.coherence(), propagation);
        this.eq = data.eq();
        this.map = data.map();
        this.maxMaster = data.volume().maxMaster();
    }

    // The model this planner was built from: a holder rebuilds it when AcousticsData.current() is another.
    public AcousticsData data() {
        return data;
    }

    // The hearing floor in a region at the last planReach, in dB SPL: a receiver's bandDb over it is its margin.
    public double floorDb(int band) {
        return hearDb[band];
    }

    // Phase 1 (before VoiceBudget.choose): reach, fades and heard margins over all declared speakers. The listener
    // stands at their feet, ears one model ear height up; yaw is the game's, 0 facing +z and 90 facing -x.
    public void planReach(Ambient ambient, double listenerX, double listenerY, double listenerZ, float listenerYaw,
                          Receiver[] receivers, int receiverCount, Speaker[] speakers, int count) {
        planReach(ambient, listenerX, listenerY, listenerY + propagation.ground().earHeight(), listenerZ, listenerYaw,
                receivers, receiverCount, speakers, count);
    }

    // The same with the ears where the game hears, its camera: lower than standing when the player sneaks or swims,
    // and behind and above them in third person; the ground stays at the feet.
    public void planReach(Ambient ambient, double listenerX, double listenerY, double earY, double listenerZ,
                          float listenerYaw, Receiver[] receivers, int receiverCount, Speaker[] speakers, int count) {
        check(ambient, listenerX, listenerY, listenerZ, receivers, receiverCount, speakers, count);
        if (!Double.isFinite(earY)) throw new IllegalArgumentException("ear height is not finite");
        for (int b = 0; b < Bands.COUNT; b++) {
            hearDb[b] = data.hearing().levelDb(b, ambient);
            hearPower[b] = Math.pow(10.0, hearDb[b] / 10.0);
        }
        for (int r = 0; r < receiverCount; r++) {
            Receiver receiver = receivers[r];
            if (receiver.count == 0) continue;
            ensure(receiver.count);
            int reading = reachReading(ambient, receiver, speakers, listenerX, listenerY, earY, listenerZ,
                    listenerYaw);
            if (reading != KEPT) {
                levels(ambient, receiver, speakers, listenerX, listenerY, earY, listenerZ, listenerYaw,
                        reading == PLACED);
                receiverFades(receiver, speakers);
                for (int i = receiver.first; i < receiver.first + receiver.count; i++) relative(speakers[i]);
            }
            for (int i = receiver.first; i < receiver.first + receiver.count; i++) reachOf(receiver, speakers[i]);
        }
    }

    // Phase 2 (after VoiceBudget.choose): regulates voiced speakers across all receivers and writes voice output.
    public void planOutput(Ambient ambient, Receiver[] receivers, int receiverCount, Speaker[] speakers, int count) {
        if (ambient == null) throw new IllegalArgumentException("ambient is null");
        for (int r = 0; r < receiverCount; r++) {
            Receiver receiver = receivers[r];
            if (receiver.count == 0) {
                clearReceiverOutput(receiver);
                Arrays.fill(receiver.mapInputDb, Double.NEGATIVE_INFINITY);
                continue;
            }
            ensure(receiver.count);
            receiver.effectsDb = playback.effectsDb(receiver.effectsShare);
            boolean kept = outputKept(receiver, speakers);
            if (!kept) demand(receiver, speakers);
            render(receiver, speakers, kept);
        }
        renderScene(receivers, receiverCount, speakers);
        for (int r = 0; r < receiverCount; r++) {
            Receiver receiver = receivers[r];
            for (int i = receiver.first; i < receiver.first + receiver.count; i++) {
                finish(ambient, receiver, speakers[i]);
            }
        }
    }

    // KEPT when this planner last worked the reach out from all it reads now; PLACED when only its speakers stand as
    // they did, the same ones in the same order. If not KEPT, records what it reads for the new working.
    private int reachReading(Ambient a, Receiver receiver, Speaker[] speakers, double lx, double ly, double ear,
                             double lz, float yaw) {
        boolean placed = receiver.reachBy == this && receiver.reachCount == receiver.count;
        for (int i = 0; placed && i < receiver.count; i++) {
            placed = samePlace(receiver, speakers[receiver.first + i], i);
        }
        boolean kept = placed && receiver.reachX == lx && receiver.reachY == ly && receiver.reachEar == ear
                && receiver.reachZ == lz
                && receiver.reachYaw == yaw && receiver.reachAmbient == a && receiver.reachMaster == receiver.master
                && receiver.reachLimit == receiver.limit && receiver.reachLinked == receiver.subwooferLinked
                && receiver.reachCrossoverHz == receiver.crossoverHz && receiver.reachFilm == receiver.film;
        for (int i = 0; kept && i < receiver.count; i++) kept = sameSettings(speakers[receiver.first + i]);
        if (kept) return KEPT;
        receiver.reachBy = this;
        receiver.reachWorkings++;
        receiver.reachX = lx;
        receiver.reachY = ly;
        receiver.reachEar = ear;
        receiver.reachZ = lz;
        receiver.reachYaw = yaw;
        receiver.reachAmbient = a;
        receiver.reachMaster = receiver.master;
        receiver.reachLimit = receiver.limit;
        receiver.reachLinked = receiver.subwooferLinked;
        receiver.reachCrossoverHz = receiver.crossoverHz;
        receiver.reachFilm = receiver.film;
        receiver.reachCount = receiver.count;
        for (int i = 0; i < receiver.count; i++) read(receiver, speakers[receiver.first + i], i);
        return placed ? PLACED : CHANGED;
    }

    // What its stack and column are worked out from: where it stands and aims, its kind, channel, delay and hang, as
    // read in its receiver's last working at the same place among its speakers.
    private static boolean samePlace(Receiver receiver, Speaker s, int index) {
        return s.readBy == receiver && s.readWorking == receiver.reachWorkings && s.readIndex == index
                && s.readX == s.x && s.readY == s.y && s.readZ == s.z && s.readDirX == s.dirX && s.readDirY == s.dirY
                && s.readDirZ == s.dirZ && s.readKind == s.acoustics && s.readChannel == s.channel
                && s.readDelayFrames == s.delayFrames && s.readHang == s.hang;
    }

    private static boolean sameSettings(Speaker s) {
        return s.readPocket == s.pocket && s.readTrimPercent == s.trimPercent && s.readPlacement == s.placement
                && s.readOcclusion == s.externalOcclusion && s.readEq == s.eq && s.readPremapEq == s.premapEq;
    }

    private static void read(Receiver receiver, Speaker s, int index) {
        s.readBy = receiver;
        s.readWorking = receiver.reachWorkings;
        s.readIndex = index;
        s.readX = s.x;
        s.readY = s.y;
        s.readZ = s.z;
        s.readDirX = s.dirX;
        s.readDirY = s.dirY;
        s.readDirZ = s.dirZ;
        s.readPocket = s.pocket;
        s.readKind = s.acoustics;
        s.readTrimPercent = s.trimPercent;
        s.readChannel = s.channel;
        s.readDelayFrames = s.delayFrames;
        s.readHang = s.hang;
        s.readPlacement = s.placement;
        s.readOcclusion = s.externalOcclusion;
        s.readEq = s.eq;
        s.readPremapEq = s.premapEq;
    }

    // Whether the output was worked out last from this reach working, effects level and voices (the reach reads the
    // band shapes, so a new shape works both out again). If not, records them for the new working.
    private boolean outputKept(Receiver receiver, Speaker[] speakers) {
        boolean kept = receiver.reachBy == this && receiver.outputWorking == receiver.reachWorkings
                && receiver.outputEffectsDb == receiver.effectsDb;
        for (int i = receiver.first; kept && i < receiver.first + receiver.count; i++) {
            kept = speakers[i].outputVoiced == speakers[i].voiced;
        }
        if (kept) return true;
        receiver.outputWorking = receiver.reachWorkings;
        receiver.outputEffectsDb = receiver.effectsDb;
        for (int i = receiver.first; i < receiver.first + receiver.count; i++) {
            speakers[i].outputVoiced = speakers[i].voiced;
        }
        return false;
    }

    private static void clearReceiverOutput(Receiver receiver) {
        Arrays.fill(receiver.demandDb, Double.NEGATIVE_INFINITY);
        Arrays.fill(receiver.shiftDb, 0.0);
        Arrays.fill(receiver.voicedPowL, 0.0);
        Arrays.fill(receiver.voicedPowR, 0.0);
        Arrays.fill(receiver.renderedPowL, 0.0);
        Arrays.fill(receiver.renderedPowR, 0.0);
        Arrays.fill(receiver.renderedDb, Double.NEGATIVE_INFINITY);
    }

    // Each speaker's levels here, the receiver's system level as if together, and the taper that level gives; its
    // stacks and columns only when its speakers are not placed as they were.
    private void levels(Ambient a, Receiver receiver, Speaker[] speakers, double lx, double ly, double ear,
                        double lz, float yaw, boolean placed) {
        float clampedMaster = Math.min(receiver.master, maxMaster);
        receiver.masterDb = clampedMaster <= 0.0f ? Double.NEGATIVE_INFINITY : 20.0 * Math.log10(clampedMaster);
        boolean reshaped = receiver.count != receiver.levelledCount;
        receiver.programme = programme(receiver, speakers);
        for (int i = 0; i < receiver.count; i++) {
            Speaker s = speakers[receiver.first + i];
            if (!placed) s.stackBelow = subwoofer(s) ? stackBelow(receiver, speakers, s) : 0;
            reshaped |= refreshPart(s, receiver) | (s.part != null && s.channel != s.levelChannel);
            memberChannels[i] = modeOf(s);
            memberParts[i] = s.part;
            memberChains[i] = s.chain;
        }
        if (reshaped) pairChains(receiver, speakers);
        boolean moved = reshaped;
        for (int i = 0; i < receiver.count; i++) moved |= refreshLevel(speakers[receiver.first + i], receiver);
        if (moved) systemLevel(receiver, speakers);
        if (moved || receiver.taperStale || receiver.taperLimit != receiver.limit || receiver.taperAmbient != a) {
            receiver.taper = data.reach().taper(receiver.bound, a, receiver.limit);
            receiver.taperLimit = receiver.limit;
            receiver.taperAmbient = a;
            receiver.taperStale = false;
        }
        for (int i = 0; i < receiver.count; i++) {
            Speaker s = speakers[receiver.first + i];
            if (!placed) represent(receiver, speakers, s);
            here(a, receiver, s, lx, ly, ear, lz, yaw);
        }
        coherence(receiver, speakers, placed);
        for (int i = 0; i < receiver.count; i++) subwooferShapeHere(speakers[receiver.first + i]);
    }

    // Each member's chain by its index among the receiver's, and every pair's coherence table: only when parts change.
    private void pairChains(Receiver receiver, Speaker[] speakers) {
        receiver.pairs.clear();
        for (int i = receiver.first; i < receiver.first + receiver.count; i++) {
            Speaker s = speakers[i];
            if (s.part != null) s.chainIndex = receiver.pairs.add(s.chain);
        }
        receiver.pairs.pair(chains);
    }

    // An array element of a hang stands where the real element it represents would: the hang's boxes become real
    // elements on their splay arc, each element's face square to the aim its box draws, centred on the hang.
    private static void represent(Receiver receiver, Speaker[] speakers, Speaker s) {
        s.repX = s.x;
        s.repY = s.y;
        s.repZ = s.z;
        s.hangTop = (int) Math.floor(s.y);
        if (s.spec == null || !(s.spec.elementM > 0.0)) return;
        int n = hang(receiver, speakers, s);
        int top = s.hangTop;
        int above = top - (int) Math.floor(s.y);
        if (n < 2) return;
        int x = (int) Math.floor(s.x);
        int z = (int) Math.floor(s.z);
        double px = 0.0;
        double py = 0.0;
        double pz = 0.0;
        double sumX = 0.0;
        double sumY = 0.0;
        double sumZ = 0.0;
        double selfX = 0.0;
        double selfY = 0.0;
        double selfZ = 0.0;
        double lastX = 0.0;
        double lastY = 0.0;
        double lastZ = 0.0;
        for (int k = 0; k < n; k++) {
            Speaker e = elementAt(receiver, speakers, s, x, top - k, z);
            double ex = e == null ? 0.0 : e.dirY * e.dirX;
            double ey = e == null ? -1.0 : -(1.0 - e.dirY * e.dirY);
            double ez = e == null ? 0.0 : e.dirY * e.dirZ;
            double length = Math.sqrt(ex * ex + ey * ey + ez * ez);
            if (length < 1.0e-6) {
                ex = 0.0;
                ey = -1.0;
                ez = 0.0;
                length = 1.0;
            }
            ex /= length;
            ey /= length;
            ez /= length;
            if (k > 0) {
                double half = s.spec.elementM / 2.0;
                px += half * (lastX + ex);
                py += half * (lastY + ey);
                pz += half * (lastZ + ez);
            }
            lastX = ex;
            lastY = ey;
            lastZ = ez;
            sumX += px;
            sumY += py;
            sumZ += pz;
            if (k == above) {
                selfX = px;
                selfY = py;
                selfZ = pz;
            }
        }
        double centreY = top - (n - 1) / 2.0 + (s.y - Math.floor(s.y));
        s.repX = s.x + selfX - sumX / n;
        s.repY = centreY + selfY - sumY / n;
        s.repZ = s.z + selfZ - sumZ / n;
    }

    // The game cuts a column's unbroken run of boxes into hangs from its top, each as long as its top box declares:
    // s's hang's top block goes to hangTop, and how many of the hang's boxes are here comes back.
    private static int hang(Receiver receiver, Speaker[] speakers, Speaker s) {
        int x = (int) Math.floor(s.x);
        int y = (int) Math.floor(s.y);
        int z = (int) Math.floor(s.z);
        int top = y + run(receiver, speakers, s, 1);
        int bottom = y - run(receiver, speakers, s, -1);
        int start = top;
        int length = Math.max(1, elementAt(receiver, speakers, s, x, start, z).hang);
        while (start - length >= y) {
            start -= length;
            length = Math.max(1, elementAt(receiver, speakers, s, x, start, z).hang);
        }
        s.hangTop = start;
        return Math.min(length, start - bottom + 1);
    }

    // The unbroken run of boxes of s's kind, channel and delay in the column above (step 1) or below (step -1) it.
    private static int run(Receiver receiver, Speaker[] speakers, Speaker s, int step) {
        int x = (int) Math.floor(s.x);
        int z = (int) Math.floor(s.z);
        int y = (int) Math.floor(s.y);
        int n = 0;
        while (n < receiver.count && elementAt(receiver, speakers, s, x, y + step * (n + 1), z) != null) n++;
        return n;
    }

    private static Speaker elementAt(Receiver receiver, Speaker[] speakers, Speaker s, int x, int y, int z) {
        for (int i = receiver.first; i < receiver.first + receiver.count; i++) {
            Speaker o = speakers[i];
            if (o.spec == s.spec && o.channel == s.channel && o.delayFrames == s.delayFrames
                    && (int) Math.floor(o.x) == x && (int) Math.floor(o.y) == y && (int) Math.floor(o.z) == z) {
                return o;
            }
        }
        return null;
    }

    // Per region, the real sum over the engine's at the set delays with flat band shapes, which every level takes, and
    // over it with the shapes last played, whose difference the voices take besides (shapeLiftDb); louder channel.
    private void coherence(Receiver receiver, Speaker[] speakers, boolean placed) {
        int n = coherenceMembers(receiver, speakers);
        if (!placed) orderAlongX(receiver, n);
        Arrays.fill(coSums, 0.0);
        coherencePairs(receiver, n);
        for (int b = 0; b < Bands.COUNT; b++) {
            engineSum(receiver, speakers, n, b, false);
            engineSum(receiver, speakers, n, b, true);
        }
        for (int b = 0; b < Bands.COUNT; b++) {
            int side = coSums[b * 6] >= coSums[b * 6 + 1] ? 0 : 1;
            pathDb[b] = liftDb(n, coSums[b * 6 + side], coSums[b * 6 + 2 + side]);
            receiver.shapeLiftDb[b] = liftDb(n, coSums[b * 6 + side], coSums[b * 6 + 4 + side]) - pathDb[b];
        }
        for (int i = 0; i < receiver.count; i++) {
            Speaker s = speakers[receiver.first + i];
            for (int b = 0; b < Bands.COUNT; b++) {
                s.coherenceDb[b] = pathDb[b];
                s.levelDb[b] += pathDb[b];
            }
        }
    }

    // The real sum over the engine's, at most the most the voices are lifted.
    private double liftDb(int n, double real, double engine) {
        return n > 1 && real > 0.0 && engine > 0.0 ? Math.min(data.coherence().maxLiftDb(),
                10.0 * Math.log10(real / engine)) : 0.0;
    }

    // The members the correction is taken over, each at the amplitude the engine plays it, trim included, on each
    // output channel per region; its distance is already in the amplitude, so no member enters or leaves the sum.
    private int coherenceMembers(Receiver receiver, Speaker[] speakers) {
        int stride = coDist.length;
        int n = 0;
        coGroups = 0;
        for (int i = 0; i < receiver.count; i++) {
            Speaker s = speakers[receiver.first + i];
            if (s.part == null) continue;
            coSpeaker[n] = receiver.first + i;
            coGroups = group(s, n, coGroups);
            coDist[n] = s.repDistance;
            coChain[n] = s.chainIndex;
            coDelay[n] = system.delayMetres(s.delayFrames);
            coMode[n] = modeOf(s);
            coKind[n] = s.spec;
            coAt[3 * n] = s.x;
            coAt[3 * n + 1] = s.y;
            coAt[3 * n + 2] = s.z;
            coHang[n] = s.hangTop;
            for (int b = 0; b < Bands.COUNT; b++) {
                double l = s.demand1Db[b] - s.lossDb[b] - s.taperDb + s.polarDb[b];
                double amp = Double.isNaN(l) ? 0.0 : Math.pow(10.0, l / 20.0);
                coAmpL[b * stride + n] = amp * s.panL[b];
                coAmpR[b * stride + n] = amp * s.panR[b];
            }
            n++;
        }
        return n;
    }

    // The members in order along x, so the pairs that may add in step are found by a sweep: only on a change of place.
    private void orderAlongX(Receiver receiver, int n) {
        if (receiver.alongX.length < n) receiver.alongX = new int[Math.max(n, 2 * receiver.alongX.length)];
        int[] order = receiver.alongX;
        for (int k = 0; k < n; k++) {
            int j = k;
            while (j > 0 && coAt[3 * order[j - 1]] > coAt[3 * k]) {
                order[j] = order[j - 1];
                j--;
            }
            order[j] = k;
        }
    }

    // Every member with itself and each other near enough along x to add in step anywhere, once a pair.
    private void coherencePairs(Receiver receiver, int n) {
        Coupling coupling = system.coupling();
        double reach = coupling.reachBlocks();
        int[] order = receiver.alongX;
        for (int a = 0; a < n; a++) {
            int i = order[a];
            for (int c = a; c < n && coAt[3 * order[c]] - coAt[3 * i] < reach; c++) {
                int j = order[c];
                if (j == i || inStepAnywhere(coupling, i, j)) {
                    coherencePair(receiver.programme, receiver.pairs, Math.min(i, j), Math.max(i, j));
                }
            }
        }
    }

    // A member with itself or another, into the real sums per region and channel: a pair that Coupling lets add in
    // step by its chains' cross-spectrum at its real arrival difference; any other adds nothing to power.
    private void coherencePair(int programme, ChainPairs pairs, int i, int j) {
        Coupling coupling = system.coupling();
        int stride = coDist.length;
        double arrival = coDist[i] - coDist[j] + coDelay[i] - coDelay[j];
        double real = Double.NaN;
        for (int b = 0; b < Bands.COUNT; b++) {
            if (j != i && !inStep(coupling, b, i, j)) continue;
            double shared = (j == i ? 1.0 : 2.0) * content.cross(programme, b, coMode[i], coMode[j]);
            double l = shared * coAmpL[b * stride + i] * coAmpL[b * stride + j];
            double r = shared * coAmpR[b * stride + i] * coAmpR[b * stride + j];
            if (l == 0.0 && r == 0.0) continue;
            if (j != i && Double.isNaN(real)) real = data.coherence().position(arrival);
            double kr = j == i ? 1.0 : pairs.at(coChain[i], coChain[j], b, real, arrival);
            coSums[b * 6] += kr * l;
            coSums[b * 6 + 1] += kr * r;
        }
    }

    // The engine's sum of the members in a region at their set delays, each with the band shape it last played or flat.
    private void engineSum(Receiver receiver, Speaker[] speakers, int n, int band, boolean played) {
        for (int k = 0; k < n; k++) {
            if (played) shapeTerms(speakers[coSpeaker[k]].eq, band, k);
            else System.arraycopy(FLAT_TERMS, 0, memberShape, Regions.TERMS * k, Regions.TERMS);
        }
        system.sumPannedPowers(coAmpL, coAmpR, band * coDist.length, coMode, memberShape, groupOf, groupChain,
                groupDelayM, coGroups, receiver.pairs, n, band, receiver.programme, channelScratch, powLR);
        int at = band * 6 + (played ? 4 : 2);
        coSums[at] = powLR[0];
        coSums[at + 1] = powLR[1];
    }

    private void shapeTerms(BandEq.Target shape, int band, int k) {
        shape.terms(band, memberShape, Regions.TERMS * k);
    }

    private static double[] flatTerms() {
        double[] terms = new double[Regions.TERMS];
        BandEq.Target.FLAT.terms(0, terms, 0);
        return terms;
    }

    private boolean inStepAnywhere(Coupling coupling, int i, int j) {
        return coupling.inStepAnywhere(coKind[i], coAt[3 * i], coAt[3 * i + 1], coAt[3 * i + 2], coKind[j], coAt[3 * j],
                coAt[3 * j + 1], coAt[3 * j + 2], coHang[i] == coHang[j]);
    }

    private boolean inStep(Coupling coupling, int band, int i, int j) {
        return coupling.inStep(band, coKind[i], coAt[3 * i], coAt[3 * i + 1], coAt[3 * i + 2], coKind[j], coAt[3 * j],
                coAt[3 * j + 1], coAt[3 * j + 2], coHang[i] == coHang[j]);
    }

    // The voiced speakers' channel modes and groups of one chain and delay in order; how many there are.
    private int voicedModes(Receiver receiver, Speaker[] speakers) {
        int n = 0;
        voicedGroups = 0;
        for (int i = 0; i < receiver.count; i++) {
            Speaker s = speakers[receiver.first + i];
            if (!s.voiced || s.part == null) continue;
            memberChannels[n] = modeOf(s);
            voicedGroups = group(s, n++, voicedGroups);
        }
        return n;
    }

    // Member k's group of one chain and delay, numbered in groupOf; how many groups there are then.
    private int group(Speaker s, int k, int groups) {
        int g = 0;
        while (g < groups && (groupDelays[g] != s.delayFrames || groupChain[g] != s.chainIndex)) g++;
        if (g == groups) {
            groupDelays[g] = s.delayFrames;
            groupChain[g] = s.chainIndex;
            groupDelayM[g] = system.delayMetres(s.delayFrames);
            groups++;
        }
        groupOf[k] = g;
        return groups;
    }

    // A film plays through the downmix's layout for the modes linked; anything else is a stereo source.
    private static int programme(Receiver receiver, Speaker[] speakers) {
        if (!receiver.film) return ChannelContent.STEREO;
        boolean centre = false;
        boolean left = false;
        boolean right = false;
        for (int i = receiver.first; i < receiver.first + receiver.count; i++) {
            ChannelMode mode = speakers[i].channel;
            centre |= mode == ChannelMode.CENTER;
            left |= mode == ChannelMode.SURROUND_LEFT;
            right |= mode == ChannelMode.SURROUND_RIGHT;
        }
        return ChannelContent.film(centre, left, right);
    }

    private static ChannelMode modeOf(Speaker s) {
        return s.channel != null ? s.channel : ChannelMode.MONO;
    }

    // The part follows the kind, the receiver's crossover on it, its voicing peaks and its measured placement.
    private boolean refreshPart(Speaker s, Receiver receiver) {
        KindSpec spec = s.acoustics == null ? null : data.kinds().of(s.acoustics);
        s.spec = spec;
        if (spec == null) {
            boolean had = s.part != null;
            s.part = null;
            s.chain = null;
            s.partSpec = null;
            return had;
        }
        Part.CrossoverType side = SpeakerCrossovers.side(s.acoustics, receiver.subwooferLinked);
        double split = side == Part.CrossoverType.NONE ? 0.0 : SpeakerCrossovers.splitHz(data, s.acoustics,
                receiver.crossoverHz);
        boolean characterPeaks = spec.characterPeaks(receiver.subwooferLinked);
        boolean measured = Placement.measured(s.placement);
        double frontWeight = measured && !s.externalOcclusion ? Placement.frontWeight(s.placement) : 0.0;
        boolean muffle = frontWeight > 0.0;
        if (s.part != null && s.partBy == this && spec == s.partSpec && side == s.partSide && split == s.partSplitHz
                && s.placement == s.partPlacement && muffle == s.partMuffled
                && characterPeaks == s.partCharacterPeaks && s.stackBelow == s.partStack) {
            return false;
        }
        Part part = SpeakerCrossovers.part(data, s.acoustics, receiver.subwooferLinked, receiver.crossoverHz)
                .at(s.placement, frontWeight);
        if (s.stackBelow > 0) part = part.stackedOn(s.stackBelow);
        s.part = part;
        s.chain = chains.chain(part);
        for (int b = 0; b < Bands.COUNT; b++) {
            s.liftDb[b] = data.engine().shapeLiftDb(directionalAudio, s.chain.shares(), b);
        }
        s.partSpec = spec;
        s.partBy = this;
        s.partSide = side;
        s.partSplitHz = split;
        s.partPlacement = s.placement;
        s.partMuffled = muffle;
        s.partCharacterPeaks = characterPeaks;
        s.partStack = s.stackBelow;
        return true;
    }

    private static boolean subwoofer(Speaker s) {
        return s.acoustics != null && s.acoustics.isSubwoofer();
    }

    // The receiver's speakers in the unbroken column of blocks under s.
    private static int stackBelow(Receiver receiver, Speaker[] speakers, Speaker s) {
        int x = (int) Math.floor(s.x);
        int z = (int) Math.floor(s.z);
        int y = (int) Math.floor(s.y);
        int below = 0;
        while (below < receiver.count && occupied(receiver, speakers, x, y - below - 1, z)) below++;
        return below;
    }

    private static boolean occupied(Receiver receiver, Speaker[] speakers, int x, int y, int z) {
        for (int i = receiver.first; i < receiver.first + receiver.count; i++) {
            Speaker o = speakers[i];
            if ((int) Math.floor(o.x) == x && (int) Math.floor(o.y) == y && (int) Math.floor(o.z) == z) return true;
        }
        return false;
    }

    // Recomputes the 1 m level for reach (master and trim) and the 1 m transfer for the map (at 100% master, trim
    // excluded).
    private boolean refreshLevel(Speaker s, Receiver receiver) {
        if (s.part == null) return false;
        double drive = s.part.kind().refBand() == 0 ? data.subLevelDb() : 0.0;
        if (s.part == s.levelPart && receiver.masterDb == s.levelMasterDb && s.trimPercent == s.levelTrimPercent
                && s.channel == s.levelChannel
                && receiver == s.levelledBy && drive == s.levelDriveDb) {
            return false;
        }
        s.levelDriveDb = drive;
        s.driveDb = drive;
        s.levelledBy = receiver;
        s.levelPart = s.part;
        s.levelMasterDb = receiver.masterDb;
        s.levelTrimPercent = s.trimPercent;
        s.levelChannel = s.channel;
        double trimDb = Volume.trimDb(s.trimPercent / 100.0);
        s.trimDb = trimDb;
        KindSpec kind = s.part.kind();
        SpeakerLevel levels = data.levels();
        double full = levels.driveDb(0.0, trimDb + drive, 0.0);
        s.holdDriveDb = levels.driveDb(receiver.masterDb, trimDb + drive, 0.0);
        for (int b = 0; b < Bands.COUNT; b++) {
            s.p1Db[b] = levels.programmeDb(s.part, b, receiver.masterDb, trimDb + drive, 0.0);
            s.demand1Db[b] = levels.levelDb(s.part, b, full, s.holdDriveDb) - data.anchorDb();
            s.holdDb[b] = levels.holdDb(s.part, b, s.holdDriveDb);
            s.holdWantDb[b] = -s.holdDb[b];
            s.placeDb[b] = kind.plays(b) ? data.levels().placeDb(s.part, ownRegion(s, b)) : 0.0;
        }
        s.hold = eq.toward(s.hold, s.holdWantDb, false, s.part, s.chain, null);
        return true;
    }

    // A subwoofer's one shelf carries only its upper region's own loss (here()) and Directional Audio's lift there, so
    // its polar and coherence are its own region's in every region.
    private static void subwooferShapeHere(Speaker s) {
        if (s.part == null || s.spec.refBand() != 0) return;
        for (int b = 1; b < Bands.COUNT; b++) {
            if (!s.spec.plays(b)) continue;
            s.polarDb[b] = s.polarDb[0];
            s.coherenceDb[b] = s.coherenceDb[0];
            s.levelDb[b] = s.p1Db[b] - s.lossDb[b] - s.taperDb + s.polarDb[b] + s.coherenceDb[b];
        }
    }

    // Every member as if together, each to take its own loss at a distance: the bound the server sends by.
    private void systemLevel(Receiver receiver, Speaker[] speakers) {
        receiver.levelledCount = receiver.count;
        receiver.taperStale = true;
        for (int i = 0; i < receiver.count; i++) {
            Speaker s = speakers[receiver.first + i];
            memberAt[3 * i] = s.x;
            memberAt[3 * i + 1] = s.y;
            memberAt[3 * i + 2] = s.z;
        }
        for (int b = 0; b < Bands.COUNT; b++) {
            for (int i = 0; i < receiver.count; i++) {
                Speaker s = speakers[receiver.first + i];
                members[i] = s.part == null ? Double.NaN : s.p1Db[b];
            }
            system.bound(receiver.bound, b, members, memberParts, memberChains, memberChannels, memberAt,
                    receiver.count, channelScratch);
        }
    }

    // Its distance from the listener's ears, software cone, loss and level per band here, and the system's margin at
    // its distance, each member losing its own way there as the delivery bound has it.
    private void here(Ambient a, Receiver receiver, Speaker s, double lx, double ly, double ear, double lz,
                      float yaw) {
        double dx = s.x - lx;
        double dy = s.y - ear;
        double dz = s.z - lz;
        s.distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (s.part == null) return;
        double radians = Math.toRadians(yaw);
        double ahead = -dx * Math.sin(radians) + dz * Math.cos(radians);
        double toRight = -dx * Math.cos(radians) - dz * Math.sin(radians);
        double azimuth = Math.toDegrees(Math.atan2(toRight, ahead));
        double elevation = Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        pan.gains(azimuth, elevation, s.panL, s.panR);
        for (int b = 0; b < Bands.COUNT; b++) {
            s.panL[b] *= makeupGain[b];
            s.panR[b] *= makeupGain[b];
        }
        s.taperDb = receiver.taper.cutDb(s.distance);
        double shape = !s.pocket && !s.spec.omni()
                ? Directivity.shape(s.spec, s.dirX, s.dirY, s.dirZ, -dx, -dy, -dz) : 0.0;
        // Flat ground at the listener's feet until the client reports the ground under the path.
        double overGround = Math.sqrt(dx * dx + dz * dz);
        double height = Math.max(0.0, s.y - ly);
        s.spreadDb = propagation.spreadDb(s.distance, s.spec.halfSize);
        double rx = s.repX - lx;
        double ry = s.repY - ear;
        double rz = s.repZ - lz;
        s.repDistance = Math.sqrt(rx * rx + ry * ry + rz * rz);
        double airAt = AirLoss.position(propagation.airMetres(s.distance));
        Ground ground = propagation.ground();
        ground.rowPowers(overGround, height, rowPowers);
        ground.regionsDb(rowPowers, s.chain.rowShares(), s.groundDb);
        boolean filtered = airFiltered(s);
        for (int b = 0; b < Bands.COUNT; b++) {
            worldDb[b] = propagation.worldDb(b, s.distance, a.night());
            s.groundDb[b] += worldDb[b];
            double airDb = AirLoss.db(s.chain.airDb(), b, airAt);
            s.lossDb[b] = s.spreadDb + airDb + s.groundDb[b];
            s.carriedDb[b] = s.groundDb[b] + (filtered ? 0.0 : airDb);
            s.polarDb[b] = shape * s.spec.rearDb[b];
            s.levelDb[b] = s.p1Db[b] - s.lossDb[b] - s.taperDb + s.polarDb[b] + s.missDb[b];
        }
        gate(receiver, s, ground, airAt);
    }

    // The system's margin at its distance, its own partition losing its way here and the other by the bound's chains.
    private void gate(Receiver receiver, Speaker s, Ground ground, double airAt) {
        boolean subwoofer = s.spec.refBand() == 0;
        ground.regionsDb(rowPowers, receiver.bound.shares(!subwoofer), otherLossDb);
        for (int b = 0; b < Bands.COUNT; b++) {
            otherLossDb[b] += worldDb[b] + s.spreadDb + AirLoss.db(receiver.bound.airDb(!subwoofer), b, airAt);
        }
        s.systemMarginDb = subwoofer ? receiver.bound.marginDb(otherLossDb, s.lossDb, hearPower)
                : receiver.bound.marginDb(s.lossDb, otherLossDb, hearPower);
    }

    // Receiver band levels and audibility fades over all declared speakers (stable before voice choice).
    private void receiverFades(Receiver receiver, Speaker[] speakers) {
        for (int b = 0; b < Bands.COUNT; b++) {
            for (int i = 0; i < receiver.count; i++) {
                Speaker s = speakers[receiver.first + i];
                members[i] = s.part == null ? Double.NaN : s.levelDb[b];
            }
            double sum = system.sumEarDb(members, memberChannels, receiver.count, b, channelScratch,
                    receiver.earTerms, b * SystemLevel.EAR_TERMS);
            receiver.bandDb[b] = sum;
            receiver.fade[b] = fades.bandFade(sum - hearDb[b]);
        }
    }

    private void reachOf(Receiver receiver, Speaker s) {
        if (s.part == null) {
            unknown(s);
            return;
        }
        double gate = fades.gate(s.systemMarginDb, s.taperDb);
        double earDb = data.engine().earOffsetDb(s.channel);
        double natural = Double.NEGATIVE_INFINITY;
        double heard = Double.NEGATIVE_INFINITY;
        for (int b = 0; b < Bands.COUNT; b++) {
            if (!s.spec.plays(b)) continue;
            natural = Math.max(natural, receiver.bandDb[b] - hearDb[b]);
            double share = content.selfDb(receiver.programme, b, modeOf(s));
            heard = Math.max(heard, s.levelDb[b] + earDb + share - hearDb[b]);
        }
        s.inReach = s.voiced ? fades.keepsVoice(natural, s.systemMarginDb - s.taperDb)
                : Fades.candidate(fades.bandFade(natural), gate);
        s.heard = (float) heard;
    }

    // Each receiver's voiced speakers here at 100% master, trims included, per output channel and region.
    private void demand(Receiver receiver, Speaker[] speakers) {
        int voicedCount = voicedModes(receiver, speakers);
        if (voicedCount == 0) {
            clearReceiverOutput(receiver);
            return;
        }
        for (int b = 0; b < Bands.COUNT; b++) {
            int k = 0;
            double weight = 0.0;
            double weighted = 0.0;
            for (int i = 0; i < receiver.count; i++) {
                Speaker s = speakers[receiver.first + i];
                if (!s.voiced || s.part == null) continue;
                double d1 = b == 0 && s.channel == ChannelMode.LFE && receiver.effectsDb > 0.0
                        ? effectsDemandDb(receiver, s) : s.demand1Db[b];
                s.voiceDb[b] = Double.isNaN(d1) ? Double.NaN : d1 - s.lossDb[b] - s.taperDb + s.polarDb[b]
                        + s.coherenceDb[b] + receiver.shapeLiftDb[b] + s.missDb[b];
                shapeTerms(s.eq, b, k);
                member(k++, s, b, s.voiceDb[b]);
                if (Double.isFinite(s.voiceDb[b]) && Double.isFinite(s.trimDb)) {
                    double power = Math.pow(10.0, s.voiceDb[b] / 10.0);
                    weight += power;
                    weighted += power * s.trimDb;
                }
            }
            receiver.trimRefDb[b] = weight > 0.0 ? weighted / weight : 0.0;
            system.sumPannedPowers(memberAmpL, memberAmpR, 0, memberChannels, memberShape, groupOf, groupChain,
                    groupDelayM, voicedGroups, receiver.pairs, voicedCount, b, receiver.programme, channelScratch,
                    powLR);
            receiver.voicedPowL[b] = powLR[0];
            receiver.voicedPowR[b] = powLR[1];
            double power = Math.max(powLR[0], powLR[1]);
            receiver.demandDb[b] = power > 0.0 ? 10.0 * Math.log10(power) : Double.NEGATIVE_INFINITY;
        }
    }

    // A film's effects channel lifts the deep bass of a speaker on the LFE channel, up to its capability. The share
    // moves every frame, so only these speakers are worked out again here.
    private double effectsDemandDb(Receiver receiver, Speaker s) {
        double trimDb = Volume.trimDb(s.trimPercent / 100.0);
        SpeakerLevel levels = data.levels();
        return levels.levelDb(s.part, 0, levels.driveDb(0.0, trimDb + s.driveDb, receiver.effectsDb), s.holdDriveDb)
                - data.anchorDb();
    }

    // A receiver's map at 100% master: a region's sum goes in less its voices' mean trim, every voice in it takes the
    // one reduction, and its shapes and rendered sums stay while its output and the map's shift do.
    private void render(Receiver receiver, Speaker[] speakers, boolean kept) {
        Arrays.fill(receiver.mapInputDb, Double.NEGATIVE_INFINITY);
        boolean heard = receiver.master > 0.0f;
        boolean shifted = false;
        for (int b = 0; heard && b < Bands.COUNT; b++) {
            receiver.mapInputDb[b] = receiver.demandDb[b] - receiver.trimRefDb[b];
            receiver.mapHeldDb[b] = map.smooth(receiver.mapHeldDb[b], receiver.mapInputDb[b]);
            double shift = map.shiftDb(b, receiver.mapHeldDb[b]);
            shifted |= shift != receiver.mapShiftDb[b];
            receiver.mapShiftDb[b] = shift;
        }
        if (kept && !shifted) return;
        shapes(receiver, speakers);
        if (heard) renderedPowers(receiver, speakers);
    }

    // The top, over the scene at the actual masters, caps every region.
    private void renderScene(Receiver[] receivers, int receiverCount, Speaker[] speakers) {
        double loudest = Double.NEGATIVE_INFINITY;
        for (int b = 0; b < Bands.COUNT; b++) {
            double sceneL = 0.0;
            double sceneR = 0.0;
            for (int r = 0; r < receiverCount; r++) {
                Receiver receiver = receivers[r];
                if (receiver.count == 0 || receiver.master <= 0.0f || !receiver.playing) continue;
                double scale = Math.pow(10.0, Math.min(0.0, receiver.masterDb) / 10.0);
                sceneL += receiver.renderedPowL[b] * scale;
                sceneR += receiver.renderedPowR[b] * scale;
            }
            double power = Math.max(sceneL, sceneR);
            if (power > 0.0) loudest = Math.max(loudest, 10.0 * Math.log10(power));
        }
        double top = Math.min(loudest > map.topDb() ? map.topDb() - loudest : 0.0,
                -Math.max(0.0, loudestVoiceDb(receivers, receiverCount, speakers)));
        // The top judges peaks, which the limiter holds at full scale above 100%; what renders carries the lift.
        for (int r = 0; r < receiverCount; r++) {
            Receiver receiver = receivers[r];
            double after = top + receiver.masterDb;
            for (int b = 0; b < Bands.COUNT; b++) {
                receiver.shiftDb[b] = receiver.mapShiftDb[b] + top;
                double power = Math.max(receiver.renderedPowL[b], receiver.renderedPowR[b]);
                receiver.renderedDb[b] = power > 0.0 ? 10.0 * Math.log10(power) + after : Double.NEGATIVE_INFINITY;
            }
        }
    }

    // The loudest any voice plays a region against full scale, its trim and master included, before the top: the top
    // takes the excess off every voice alike, so no voice is asked above unity and their balance stays.
    private double loudestVoiceDb(Receiver[] receivers, int receiverCount, Speaker[] speakers) {
        double loudest = Double.NEGATIVE_INFINITY;
        for (int r = 0; r < receiverCount; r++) {
            Receiver receiver = receivers[r];
            if (receiver.count == 0 || receiver.master <= 0.0f || !receiver.playing) continue;
            double master = Math.min(0.0, receiver.masterDb);
            for (int i = receiver.first; i < receiver.first + receiver.count; i++) {
                Speaker s = speakers[i];
                if (!s.voiced || s.part == null) continue;
                for (int b = 0; b < Bands.COUNT; b++) {
                    double level = playedDb(receiver, s, b) + master;
                    if (level > loudest) loudest = level;
                }
            }
        }
        return loudest;
    }

    // Each region as the voices render it: every voice in it takes the region's reduction and plays what its band
    // shape gives it there.
    private void renderedPowers(Receiver receiver, Speaker[] speakers) {
        int voicedCount = voicedModes(receiver, speakers);
        for (int b = 0; b < Bands.COUNT; b++) {
            int k = 0;
            for (int i = 0; i < receiver.count; i++) {
                Speaker s = speakers[receiver.first + i];
                if (!s.voiced || s.part == null) continue;
                shapeTerms(s.eq, b, k);
                member(k++, s, b, playedDb(receiver, s, b));
            }
            system.sumPannedPowers(memberAmpL, memberAmpR, 0, memberChannels, memberShape, groupOf, groupChain,
                    groupDelayM, voicedGroups, receiver.pairs, voicedCount, b, receiver.programme, channelScratch,
                    powLR);
            receiver.renderedPowL[b] = powLR[0];
            receiver.renderedPowR[b] = powLR[1];
        }
    }

    // Member k at a level in a region, on each output channel by the speaker's pan there; silent where the level is.
    private void member(int k, Speaker s, int band, double levelDb) {
        double amp = Double.isNaN(levelDb) ? 0.0 : Math.pow(10.0, levelDb / 20.0);
        memberAmpL[k] = amp * s.panL[band];
        memberAmpR[k] = amp * s.panR[band];
    }

    // Each speaker's final volume, excess gain, band shape, solo reach, properties and air filter distance.
    private void finish(Ambient a, Receiver receiver, Speaker s) {
        if (s.part == null) {
            unknown(s);
            return;
        }
        double loudest = loudestFade(receiver, s);
        double raw = volume(a, receiver, s, loudest);
        if (raw > 1.0) {
            s.volume = 1.0f;
            s.excessGain = (float) Math.min(raw, playback.maxExcessGain());
        } else {
            s.volume = (float) raw;
            s.excessGain = 1.0f;
        }
        // Only a voice reads it; the search runs again only when master, trim, kind or limit change.
        if (s.inReach || s.voiced) {
            double trimDb = Volume.trimDb(s.trimPercent / 100.0);
            s.reachBlocks = Math.ceil(s.alone.blocks(data, s.part, s.chain, receiver.masterDb, trimDb + s.driveDb,
                    Ambient.CLEAR_DAY, receiver.limit, data.reach().rules().faintDb()));
        }
        refreshProperties(s);
        refreshAir(s);
    }

    // Broadband gain at the speaker's reference band and the loudest band's fade, on the stream, which carries the
    // master. The voice's trim is counted here, with a subwoofer's level, together at most its capability.
    private double volume(Ambient a, Receiver receiver, Speaker s, double loudest) {
        if (loudest <= 0.0 || receiver.master <= 0.0f) return 0.0;
        int ref = s.spec.refBand();
        double drive = Math.min(s.trimDb + s.driveDb, data.levels().headroomDb());
        double gainDb = s.spec.a1mDb[ref] - data.anchorDb() + drive - s.spreadDb - s.carriedDb[ref] - s.taperDb
                + s.polarDb[ref] + s.coherenceDb[ref] + receiver.shapeLiftDb[ref] + receiver.shiftDb[ref];
        return Math.pow(10.0, gainDb / 20.0) * loudest;
    }

    // Each played region's audibility fade in fadeOf, and the loudest of them.
    private double loudestFade(Receiver receiver, Speaker s) {
        double gate = fades.gate(s.systemMarginDb, s.taperDb);
        double loudest = 0.0;
        for (int b = 0; b < Bands.COUNT; b++) {
            if (!s.spec.plays(b)) continue;
            double f = Fades.combined(receiver.fade[b], gate);
            fadeOf[b] = f;
            loudest = Math.max(loudest, f);
        }
        return loudest;
    }

    // Each region's target against the reference band before the map and the fades, and what its shape misses of it:
    // neither reads a fade, as the level they give feeds the fades, and a miss counted only while heard flipped them.
    private void relative(Speaker s) {
        Arrays.fill(s.missDb, 0.0);
        if (s.part == null) return;
        int ref = s.spec.refBand();
        for (int b = 0; b < Bands.COUNT; b++) {
            if (!s.spec.plays(b)) {
                s.relDb[b] = Double.NaN;
                continue;
            }
            s.relDb[b] = s.polarDb[b] - s.polarDb[ref] + s.carriedDb[ref] - s.carriedDb[b]
                    + s.coherenceDb[b] - s.coherenceDb[ref] + s.placeDb[b] + s.liftDb[b] - s.holdDb[b];
        }
        targets(s, NO_SHIFT, false);
        s.premapEq = eq.toward(s.premapEq, targetDb, false, s.part, s.chain, null, enginePower);
        for (int b = 0; b < Bands.COUNT; b++) {
            if (s.spec.plays(b)) s.missDb[b] = s.premapEq.missDb(b);
        }
    }

    // Each band shape after the map, aimed at what its voice played before it with the map's shift, and what it plays
    // against that, fades and all; a held shape's half-decibel drift isn't counted, so the top holds still.
    private void shapes(Receiver receiver, Speaker[] speakers) {
        for (int i = receiver.first; i < receiver.first + receiver.count; i++) {
            Speaker s = speakers[i];
            Arrays.fill(s.shapeMissDb, Double.NEGATIVE_INFINITY);
            if (s.part == null) continue;
            double loudest = loudestFade(receiver, s);
            if (loudest <= 0.0 || receiver.master <= 0.0f) {
                s.eq = eq.silent();
                continue;
            }
            for (int b = 0; b < Bands.COUNT; b++) {
                s.fadeDb[b] = fadeOf[b] > 0.0 ? 20.0 * Math.log10(fadeOf[b] / loudest) : eq.floorDb();
            }
            for (int b = 0; b < Bands.COUNT; b++) playShiftDb[b] = receiver.mapShiftDb[b] + receiver.shapeLiftDb[b];
            targets(s, playShiftDb, true);
            s.eq = eq.toward(s.eq, targetDb, false, s.part, s.chain, fadeOf, enginePower);
            double fadeDb = 20.0 * Math.log10(loudest);
            for (int b = 0; b < Bands.COUNT; b++) {
                if (!s.spec.plays(b)) continue;
                double asked = Math.max(eq.floorDb(), Math.min(eq.ceilingDb(), targetDb[b]));
                s.shapeMissDb[b] = s.eq.missDb(b) + asked - targetDb[b] + s.fadeDb[b] + fadeDb;
            }
        }
    }

    // The band shape's target per region in targetDb: the relative target, after the map less what the shape missed
    // of it before and its fade, and the shift against the reference band's; an unplayed region takes its neighbour's.
    private void targets(Speaker s, double[] shiftDb, boolean afterMap) {
        int ref = s.spec.refBand();
        int firstPlayed = -1;
        for (int b = 0; b < Bands.COUNT; b++) {
            if (!s.spec.plays(b)) {
                targetDb[b] = Double.NaN;
                continue;
            }
            if (firstPlayed < 0) firstPlayed = b;
            targetDb[b] = s.relDb[b] + (afterMap ? s.missDb[b] + s.fadeDb[b] : 0.0) + shiftDb[b] - shiftDb[ref];
        }
        for (int b = 0; b < Bands.COUNT; b++) {
            if (Double.isNaN(targetDb[b])) targetDb[b] = b < firstPlayed ? targetDb[firstPlayed] : targetDb[b - 1];
        }
    }

    // What a voice plays a region at after the map and before the top, at 100% master, its trim included.
    private static double playedDb(Receiver receiver, Speaker s, int band) {
        return s.voiceDb[band] + receiver.mapShiftDb[band] + s.shapeMissDb[band];
    }

    // A speaker of no known kind plays as the game's own sound would, and holds no voice.
    private static void unknown(Speaker s) {
        s.inReach = false;
        s.heard = Float.NEGATIVE_INFINITY;
        s.volume = 1.0f;
        s.excessGain = 1.0f;
        s.eq = BandEq.Target.FLAT;
        s.reachBlocks = UNKNOWN_KIND_RANGE;
        s.airStep = AirAbsorption.NO_STEP;
        s.airMetres = 0.0f;
        s.properties = UNKNOWN_KIND;
    }

    // The engine passes the volume on unchanged at any distance with a neutral omni cone; Soundstage shapes cones
    // in software on every version. A new record only when one of its values differs.
    private static void refreshProperties(Speaker s) {
        boolean placed = !s.pocket;
        float range = (float) Math.max(1.0, s.reachBlocks);
        // The engine widens a source over its radius: the kind's own half-size, as spreading takes it.
        float radius = placed ? (float) s.spec.halfSize : 0.0f;
        SpeakerCone cone = SpeakerCone.OMNI;
        float dirX = placed ? s.dirX : 0.0f;
        float dirY = placed ? s.dirY : 0.0f;
        float dirZ = placed ? s.dirZ : 0.0f;
        SourceProperties old = s.properties;
        if (old != null && old.matches(Falloff.EXPONENT, range, 1.0f, 0.0f, radius, dirX, dirY, dirZ, cone.inner(),
                cone.outer(), cone.outerGain(), cone.outerGainHf())) {
            return;
        }
        s.properties = new SourceProperties(Falloff.EXPONENT, range, 1.0f, 0.0f, radius, dirX, dirY, dirZ,
                cone.inner(), cone.outer(), cone.outerGain(), cone.outerGainHf());
    }

    // The planner's own air path, so AirFilter agrees with its loss 1:1.
    private void refreshAir(Speaker s) {
        if (!airFiltered(s)) {
            s.airStep = AirAbsorption.NO_STEP;
            s.airMetres = 0.0f;
            return;
        }
        int step = data.air().stepAt(s.airStep, propagation.airMetres(s.distance));
        if (step != s.airStep) {
            s.airStep = step;
            s.airMetres = data.air().metresOfStep(step);
        }
    }

    // A subwoofer's voice has no air filter: its own gain and shelf carry its air.
    private static boolean airFiltered(Speaker s) {
        return !s.acoustics.isSubwoofer();
    }

    // The region whose radiation a region of the voice plays at: a subwoofer's is its own region's, its shelf
    // carrying only its upper region's own loss and Directional Audio's lift.
    private static int ownRegion(Speaker s, int band) {
        return s.spec.refBand() == 0 ? 0 : band;
    }

    private void ensure(int n) {
        if (members.length >= n) return;
        int size = Math.max(n, members.length * 2);
        members = new double[size];
        groupOf = new int[size];
        groupChain = new int[size];
        groupDelays = new int[size];
        groupDelayM = new double[size];
        memberChannels = new ChannelMode[size];
        memberParts = new Part[size];
        memberChains = new Chain[size];
        memberAmpL = new double[size];
        memberAmpR = new double[size];
        memberShape = new double[Regions.TERMS * size];
        coAmpL = new double[Bands.COUNT * size];
        coAmpR = new double[Bands.COUNT * size];
        coDist = new double[size];
        coChain = new int[size];
        coDelay = new double[size];
        coMode = new ChannelMode[size];
        coKind = new KindSpec[size];
        coAt = new double[3 * size];
        coSpeaker = new int[size];
        coHang = new int[size];
        memberAt = new double[3 * size];
        channelScratch = new double[Math.max(SystemLevel.GROUP, 2 * ChannelContent.CHANNELS) * size];
    }

    private static void check(Ambient ambient, double listenerX, double listenerY, double listenerZ,
                              Receiver[] receivers, int receiverCount, Speaker[] speakers, int count) {
        if (ambient == null) throw new IllegalArgumentException("ambient is null");
        if (!finite(listenerX, listenerY, listenerZ)) {
            throw new IllegalArgumentException("the listener's position is not finite");
        }
        if (receivers == null || receiverCount < 0 || receivers.length < receiverCount) {
            throw new IllegalArgumentException("receiverCount " + receiverCount + " does not fit the receivers array");
        }
        if (speakers == null || count < 0 || speakers.length < count) {
            throw new IllegalArgumentException("count " + count + " does not fit the speakers array");
        }
        for (int r = 0; r < receiverCount; r++) {
            Receiver receiver = receivers[r];
            if (receiver == null || !Float.isFinite(receiver.master)) {
                throw new IllegalArgumentException("receivers[" + r + "] is null, or its master is not finite");
            }
            receiver.count = 0;
        }
        int last = -1;
        for (int i = 0; i < count; i++) {
            Speaker s = speakers[i];
            if (s == null || !finite(s.x, s.y, s.z) || !Float.isFinite(s.gain)) {
                throw new IllegalArgumentException("speakers[" + i
                        + "] is null, or its position or gain is not finite");
            }
            if (s.receiver < last || s.receiver >= receiverCount || s.receiver < 0) {
                throw new IllegalArgumentException("speakers[" + i + "] is out of receiver order");
            }
            Receiver receiver = receivers[s.receiver];
            if (s.receiver != last) receiver.first = i;
            receiver.count++;
            last = s.receiver;
        }
    }

    private static boolean finite(double x, double y, double z) {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
    }
}
