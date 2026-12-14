package com.nachtraben.soundstage.core.acoustics.model;

import com.nachtraben.soundstage.core.ChannelMode;

// What the sound engine does with a speaker: its measured pan per region with Directional Audio off and on, and for a
// channel mode heard from no particular place, a side channel reaching one ear whole and the rest both at the centre's.
public final class SoundEngine {
    // The pan without Directional Audio is the same in every region; the centre is read in the voices'.
    private static final int VOICES = 2;
    private final PanTable off;
    private final PanTable directional;
    private final double[] makeupDb;
    private final double centrePan;
    private final double centreEarDb;
    // The HRTF's power straight ahead against the flat pan at each region grid point.
    private final double[] aheadPower;

    // makeupDb: what each region is lifted by while the device renders HRTF; aheadHz and aheadDb its response straight
    // ahead against the flat pan, tone by tone.
    public SoundEngine(PanTable off, PanTable directional, double[] makeupDb, double[] aheadHz, double[] aheadDb,
                       Regions regions) {
        this.off = off;
        this.directional = directional;
        this.makeupDb = makeupDb.clone();
        this.aheadPower = new double[Bands.COUNT * Regions.GRID];
        for (int b = 0; b < Bands.COUNT; b++) {
            for (int i = 0; i < Regions.GRID; i++) {
                double db = logLinear(aheadHz, aheadDb, regions.gridHz(b, i));
                aheadPower[b * Regions.GRID + i] = Math.pow(10.0, db / 10.0);
            }
        }
        this.centrePan = off.centre(VOICES);
        this.centreEarDb = 20.0 * Math.log10(centrePan);
    }

    // The table the engine pans by: with Directional Audio the device renders HRTF, which changes every gain.
    public PanTable pan(boolean directionalAudio) {
        return directionalAudio ? directional : off;
    }

    // The lift a voice takes in a region with Directional Audio, which the map and the top see too; 0 without it.
    public double makeupDb(boolean directionalAudio, int band) {
        return directionalAudio ? makeupDb[band] : 0.0;
    }

    // The HRTF's power straight ahead at each region grid point, which a band shape is fitted under with Directional
    // Audio: the HRTF takes up to 7 dB more at the bottom of the bass region than at its top. Null without it.
    public double[] aheadPower(boolean directionalAudio) {
        return directionalAudio ? aheadPower : null;
    }

    // The lift a voice's band shape takes in a region with Directional Audio: the make-up, moved from the pink loss the
    // pan table holds to the loss under the voice's own chain (shares), so it renders straight ahead as without it.
    public double shapeLiftDb(boolean directionalAudio, double[] shares, int band) {
        if (!directionalAudio || makeupDb[band] == 0.0) return makeupDb(directionalAudio, band);
        double pink = 0.0;
        double own = 0.0;
        for (int i = 0; i < Regions.GRID; i++) {
            int at = band * Regions.GRID + i;
            pink += aheadPower[at];
            own += shares[at] * aheadPower[at];
        }
        return makeupDb[band] + 10.0 * Math.log10(pink / Regions.GRID) - 10.0 * Math.log10(own);
    }

    // Linear in log frequency between measured tones, held at the end tones.
    private static double logLinear(double[] hz, double[] db, double at) {
        if (at <= hz[0]) return db[0];
        for (int i = 1; i < hz.length; i++) {
            if (at <= hz[i]) {
                double t = Math.log(at / hz[i - 1]) / Math.log(hz[i] / hz[i - 1]);
                return db[i - 1] + t * (db[i] - db[i - 1]);
            }
        }
        return db[db.length - 1];
    }

    public double centrePan() {
        return centrePan;
    }

    // Ear amplitude weight for a channel mode, without heading-dependent pumping.
    public double leftWeight(ChannelMode channel) {
        if (channel == ChannelMode.LEFT || channel == ChannelMode.SURROUND_LEFT) return 1.0;
        if (channel == ChannelMode.RIGHT || channel == ChannelMode.SURROUND_RIGHT) return 0.0;
        return centrePan;
    }

    public double rightWeight(ChannelMode channel) {
        if (channel == ChannelMode.RIGHT || channel == ChannelMode.SURROUND_RIGHT) return 1.0;
        if (channel == ChannelMode.LEFT || channel == ChannelMode.SURROUND_LEFT) return 0.0;
        return centrePan;
    }

    // Per-ear offset in dB for a single speaker: 0 dB for a side channel, the centre pan's level for the rest.
    public double earOffsetDb(ChannelMode channel) {
        if (channel == ChannelMode.LEFT || channel == ChannelMode.RIGHT
                || channel == ChannelMode.SURROUND_LEFT || channel == ChannelMode.SURROUND_RIGHT) {
            return 0.0;
        }
        return centreEarDb;
    }
}
