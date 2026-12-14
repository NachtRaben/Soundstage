package com.nachtraben.soundstage.api;

/**
 * What a display hears and shows, handed to each {@link Visualizer#step}. Soundstage makes these; an add-on reads them,
 * and makes one only in its own tests. The arrays are Soundstage's own and are refilled for the next step: read them
 * during the step and copy what you keep. Levels from 0 to 1 are relative to the track's own recent loudness, so a
 * quiet track moves a scene as much as a loud one.
 *
 * @param bands      {@link #BANDS} heights from 0 to 1, spaced evenly in pitch from {@link #LOW_HZ} to
 *                   {@link #HIGH_HZ}, lowest first
 * @param level      a glow from 0 to 1 that rises with the bass and falls back over about half a second, as it does
 *                   when the sound stops; every other level is 0 and {@code beat} is 0 while nothing is heard
 * @param onset      from 0 to 1 on the step a bass hit was heard, else 0
 * @param treble     the treble's level, from 0 to 1
 * @param beat       the seconds between beats while the bass keeps a steady beat, else 0
 * @param beatAt     the {@code seconds} of the last bass hit
 * @param seconds    a clock in seconds that only moves forward, for animation; its zero means nothing
 * @param playing    false while the receiver is paused
 * @param bass       the bass's level, from 0 to 1
 * @param left       the last {@link #WAVE} samples heard on the left, from -1 to 1, oldest first, at
 *                   {@link #SAMPLE_RATE}; silence when nothing is heard, paused included
 * @param right      the same for the right
 * @param hue        the hue of the track's artwork, in degrees from 0 to 360; 30 when it has none
 * @param volumeGain the linear gain the receiver's volume put on the samples heard, so a scene can undo it: 1 at 100%,
 *                   0 at 0%, and above 100% what the receiver's limiter leaves of the volume's boost. Levelling's own
 *                   gain is not in it, so undoing it leaves a levelled track as loud as Levelling made it
 * @param cardWidth  the card's width in pixels
 * @param cardHeight the card's height in pixels, from 360 to 1080
 * @param artwork    whether the track has artwork, which a vector scene's shader reads as {@code Background}
 * @param spectrum   as many heights as the scene's {@link Visualizer#spectrumBands()} asks for, measured from the same
 *                   sound as {@code bands} and scaled the same way: from 0 to 1, spaced evenly in pitch from
 *                   {@link #LOW_HZ} to {@link #HIGH_HZ}, lowest first, and all 0 while nothing is heard; empty when the
 *                   scene asks for none
 */
public record VisualizerInput(double[] bands, double level, double onset, double treble, double beat, double beatAt,
                              double seconds, boolean playing, double bass, float[] left, float[] right, double hue,
                              double volumeGain, int cardWidth, int cardHeight, boolean artwork, double[] spectrum) {

    public static final int BANDS = 48;
    public static final int WAVE = 6144;
    public static final int SAMPLE_RATE = 48_000;
    /** The lowest pitch {@code bands} and {@code spectrum} cover, in hertz. */
    public static final double LOW_HZ = 20;
    /** The highest pitch {@code bands} and {@code spectrum} cover, in hertz. */
    public static final double HIGH_HZ = 20_000;
    /** The most bands {@link Visualizer#spectrumBands()} may ask for. */
    public static final int MAX_SPECTRUM = 1024;

    private static final double[] NO_SPECTRUM = new double[0];

    /** The input with an empty {@code spectrum}, as Soundstage made it before a scene could ask for one. */
    public VisualizerInput(double[] bands, double level, double onset, double treble, double beat, double beatAt,
                           double seconds, boolean playing, double bass, float[] left, float[] right, double hue,
                           double volumeGain, int cardWidth, int cardHeight, boolean artwork) {
        this(bands, level, onset, treble, beat, beatAt, seconds, playing, bass, left, right, hue, volumeGain, cardWidth,
                cardHeight, artwork, NO_SPECTRUM);
    }
}
