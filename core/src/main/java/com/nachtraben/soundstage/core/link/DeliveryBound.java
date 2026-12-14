package com.nachtraben.soundstage.core.link;

import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.SpeakerAcoustics;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.model.Ambient;
import com.nachtraben.soundstage.core.acoustics.model.Bands;
import com.nachtraben.soundstage.core.acoustics.model.Chain;
import com.nachtraben.soundstage.core.acoustics.model.ChainTables;
import com.nachtraben.soundstage.core.acoustics.model.Part;
import com.nachtraben.soundstage.core.acoustics.model.Placement;
import com.nachtraben.soundstage.core.acoustics.model.ReachTaper;
import com.nachtraben.soundstage.core.acoustics.model.SystemBound;
import com.nachtraben.soundstage.core.acoustics.model.Volume;
import com.nachtraben.soundstage.core.dsp.SpeakerCrossovers;

import java.util.Arrays;

// How far a receiver's sound is sent: its members as their voices play them, summed as if together at the listener's
// distance, each losing its own way, on axis, unmuffled, with no weather, within the limit; the client gates by it too.
public final class DeliveryBound {
    // The server does not know a track's left/right correlation, so it sends as far as a mono track, the loudest sum.
    private static final double MONO = 1.0;

    private final AcousticsData data;
    private final ChainTables tables;
    private SpeakerAcoustics[] kinds = new SpeakerAcoustics[8];
    private int[] placements = new int[8];
    private Part[] parts = new Part[8];
    private Chain[] chains = new Chain[8];
    private double[] trimDb = new double[8];
    private ChannelMode[] channels = new ChannelMode[8];
    private double[] levels = new double[8];
    private double[] at = new double[3 * 8];
    private double[] amps = new double[8];
    private final SystemBound system = new SystemBound();
    private final double[] fullLossDb = new double[Bands.COUNT];
    private final double[] subLossDb = new double[Bands.COUNT];
    private final double[] quietPower = new double[Bands.COUNT];
    private Ambient quiet = Ambient.QUIET_NIGHT;
    private int limit;
    private int count;
    private int crossoverHz = SpeakerCrossovers.DEFAULT_HZ;

    public DeliveryBound(AcousticsData data) {
        this.data = data;
        this.tables = new ChainTables(data.coherence(), data.propagation());
        floors();
    }

    // An outdoor floor follows the night; the room's alone does not.
    private void floors() {
        for (int b = 0; b < Bands.COUNT; b++) {
            quietPower[b] = Math.pow(10.0, data.hearing().levelDb(b, quiet) / 10.0);
        }
    }

    // How far past the bound a listener is still sent the sound; AcousticsData.deliveryMarginBlocks says why.
    public double marginBlocks() {
        return data.deliveryMarginBlocks();
    }

    public void clear() {
        count = 0;
    }

    // The receiver's crossover, which blocks() next takes.
    public void crossover(int hz) {
        crossoverHz = SpeakerCrossovers.orDefault(hz);
    }

    // A member with no known kind adds nothing; one trimmed to silence still counts in its subwoofers' match, as on the
    // client. Members add in step only as Coupling allows, from their blocks' centres at x, y and z.
    public void add(SpeakerAcoustics kind, int trimPercent, ChannelMode channel, int delayFrames, double x, double y,
                    double z) {
        add(kind, trimPercent, channel, delayFrames, Placement.UNMEASURED, x, y, z);
    }

    // Measured boundary planes and port choke, assuming no front muffling because only the client knows if another mod
    // already occludes the speaker; an unmeasured value keeps the kind's usual place.
    public void add(SpeakerAcoustics kind, int trimPercent, ChannelMode channel, int delayFrames, int placement,
                    double x, double y, double z) {
        if (kind == null) return;
        if (count == parts.length) grow();
        kinds[count] = kind;
        placements[count] = placement;
        trimDb[count] = Volume.trimDb(trimPercent / 100.0);
        channels[count] = channel != null ? channel : ChannelMode.MONO;
        at[3 * count] = x;
        at[3 * count + 1] = y;
        at[3 * count + 2] = z;
        count++;
    }

    public int count() {
        return count;
    }

    // In blocks from the nearest member at a time of day (Ambient.nightAt), the stream lifted liftDb above 100%
    // (Volume.playedDb): 0 when nothing would be heard beside it.
    public double blocks(int volumePercent, double liftDb, int limit, double night) {
        Ambient now = Ambient.quiet(night);
        if (now != quiet) {
            quiet = now;
            floors();
        }
        this.limit = limit;
        double masterDb = data.volume().playedDb(volumePercent, liftDb);
        if (masterDb == Double.NEGATIVE_INFINITY || count == 0) return 0.0;
        parts();
        double subDb = data.subLevelDb();
        for (int b = 0; b < Bands.COUNT; b++) {
            for (int i = 0; i < count; i++) {
                double drive = parts[i].kind().refBand() == 0 ? subDb : 0.0;
                levels[i] = data.levels().programmeDb(parts[i], b, masterDb, trimDb[i] + drive, 0.0);
            }
            data.system().bound(system, b, levels, parts, chains, channels, at, count, amps, MONO);
        }
        return data.reach().faintBlocks(system, quiet, limit);
    }

    // Each member's part as its receiver plays it, subwoofers linked when any member is one, as the client links them.
    private void parts() {
        boolean linked = false;
        for (int i = 0; i < count; i++) linked |= kinds[i].isSubwoofer();
        for (int i = 0; i < count; i++) {
            parts[i] = SpeakerCrossovers.part(data, kinds[i], linked, crossoverHz).at(placements[i], 0.0);
            chains[i] = tables.chain(parts[i]);
        }
    }

    // The bend to the cap the bound gave at the volume, limit and time of day blocks() last took.
    public ReachTaper bend() {
        return count == 0 ? ReachTaper.NONE : data.reach().taper(system, quiet, limit);
    }

    // How far over the floors with no weather a listener this many blocks from the nearest member hears the bound, in
    // its best region, at the volume and time of day blocks() last took; -infinity when nothing plays.
    public double heardDb(double blocks) {
        if (count == 0) return Double.NEGATIVE_INFINITY;
        double r = Math.max(1.0, blocks);
        double night = quiet.night();
        for (int b = 0; b < Bands.COUNT; b++) {
            fullLossDb[b] = data.propagation().lossDb(b, r, night, system.shares(false), system.airDb(false),
                    system.sourceHeight(false, b));
            subLossDb[b] = data.propagation().lossDb(b, r, night, system.shares(true), system.airDb(true),
                    system.sourceHeight(true, b));
        }
        return system.marginDb(fullLossDb, subLossDb, quietPower);
    }

    private void grow() {
        int size = parts.length * 2;
        kinds = Arrays.copyOf(kinds, size);
        placements = Arrays.copyOf(placements, size);
        parts = Arrays.copyOf(parts, size);
        chains = Arrays.copyOf(chains, size);
        trimDb = Arrays.copyOf(trimDb, size);
        channels = Arrays.copyOf(channels, size);
        levels = Arrays.copyOf(levels, size);
        at = Arrays.copyOf(at, 3 * size);
        amps = Arrays.copyOf(amps, size);
    }
}
