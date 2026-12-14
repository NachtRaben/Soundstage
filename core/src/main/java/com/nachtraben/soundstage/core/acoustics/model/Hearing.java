package com.nachtraben.soundstage.core.acoustics.model;

// The floors in dB SPL for peaks at full scale: the floor model's maskers and the game's weather under open sky
// summed by power, never under the threshold heard through playback, raised by the programme's level in each region.
public final class Hearing {
    // ROOM: the player's room through their playback. WORLD: the outdoors the listener stands in. BOTH: their sum.
    public enum Floor { ROOM, WORLD, BOTH }

    private final double[] thresholdDb = new double[Bands.COUNT];
    private final double[] roomPower = new double[Bands.COUNT];
    private final double[] rainPower = new double[Bands.COUNT];
    private final double[] stormPower = new double[Bands.COUNT];
    private final double[] programmeLevelDb = new double[Bands.COUNT];
    private final double[] worldDayPower = new double[Bands.COUNT];
    private final double[] worldNightPower = new double[Bands.COUNT];
    private final double playbackDb;
    private final double measuredRaiseDb;
    private final Floor floor;

    public Hearing(double[] thresholdDb, double[] roomDb, double[] rainDbfs, double[] stormDbfs, double anchorDb,
                   double playbackDb, double[] programmeLevelDb) {
        this(Floor.ROOM, thresholdDb, roomDb, roomDb, roomDb, rainDbfs, stormDbfs, anchorDb, playbackDb,
                programmeLevelDb);
    }

    public Hearing(Floor floor, double[] thresholdDb, double[] roomDb, double[] worldDayDb, double[] worldNightDb,
                   double[] rainDbfs, double[] stormDbfs, double anchorDb, double playbackDb,
                   double[] programmeLevelDb) {
        this(floor, thresholdDb, roomDb, worldDayDb, worldNightDb, rainDbfs, stormDbfs, anchorDb, playbackDb,
                programmeLevelDb, 0.0);
    }

    public Hearing(Floor floor, double[] thresholdDb, double[] roomDb, double[] worldDayDb, double[] worldNightDb,
                   double[] rainDbfs, double[] stormDbfs, double anchorDb, double playbackDb, double[] programmeLevelDb,
                   double measuredRaiseDb) {
        this.floor = floor;
        this.measuredRaiseDb = measuredRaiseDb;
        this.playbackDb = playbackDb;
        double through = anchorDb - playbackDb;
        for (int b = 0; b < Bands.COUNT; b++) {
            this.programmeLevelDb[b] = programmeLevelDb[b];
            this.thresholdDb[b] = thresholdDb[b] + through;
            roomPower[b] = floor == Floor.WORLD ? 0.0 : Math.pow(10.0, (roomDb[b] + through) / 10.0);
            worldDayPower[b] = floor == Floor.ROOM ? 0.0 : Math.pow(10.0, worldDayDb[b] / 10.0);
            worldNightPower[b] = floor == Floor.ROOM ? 0.0 : Math.pow(10.0, worldNightDb[b] / 10.0);
            rainPower[b] = Math.pow(10.0, (rainDbfs[b] + anchorDb) / 10.0);
            // The storm's capture holds its rain too; the thunder is what it adds.
            stormPower[b] = Math.max(0.0, Math.pow(10.0, (stormDbfs[b] + anchorDb) / 10.0) - rainPower[b]);
        }
    }

    // What full scale plays at in the player's room.
    public double playbackDb() {
        return playbackDb;
    }

    // The programme's steady level in a region against the level a kind's rating credits it with, in dB.
    public double programmeLevelDb(int band) {
        return programmeLevelDb[band];
    }

    // How far the programme figure was raised above the music it was measured from, so a live reading agrees with it.
    public double measuredRaiseDb() {
        return measuredRaiseDb;
    }

    public Floor floor() {
        return floor;
    }

    public double levelDb(int band, Ambient a) {
        double weather = a.rain() * rainPower[band] + a.thunder() * stormPower[band];
        double outdoors = (1.0 - a.night()) * worldDayPower[band] + a.night() * worldNightPower[band];
        double masker = 10.0 * Math.log10(roomPower[band] + outdoors + a.exposure() * weather);
        return Math.max(thresholdDb[band], masker) - programmeLevelDb[band];
    }
}
