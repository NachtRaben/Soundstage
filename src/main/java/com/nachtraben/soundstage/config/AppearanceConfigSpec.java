package com.nachtraben.soundstage.config;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.video.CaptionStyle;
import dev.armadeus.armalib.config.Configs;
import dev.armadeus.armalib.core.config.BooleanSetting;
import dev.armadeus.armalib.core.config.ConfigSpec;
import dev.armadeus.armalib.core.config.DoubleSetting;
import dev.armadeus.armalib.core.config.EnumSetting;
import dev.armadeus.armalib.core.config.IntSetting;
import dev.armadeus.armalib.core.config.Scope;
import dev.armadeus.armalib.core.config.StringSetting;

import java.util.Objects;
import java.util.Locale;

public final class AppearanceConfigSpec implements AppearanceSettings {

    public static final ConfigSpec SPEC;
    private static final Values VALUES;

    static {
        ConfigSpec.Builder b = ConfigSpec.builder("soundstage-client", Scope.CLIENT);
        VALUES = new Values(b);
        SPEC = Configs.register(SoundstageInit.MODID, b.build());
    }

    static final class Values {
        private static final AppearanceSettings D = new AppearanceSettings() {};

        final DoubleSetting driverExcursionGain;
        final BooleanSetting smoothUnshownMotion;
        final BooleanSetting stationPage;
        final StringSetting stationVoteName;
        final BooleanSetting stationMatchArtwork;
        final BooleanSetting trackChangeToast;
        final BooleanSetting trackChangeToastArtwork;
        final BooleanSetting levelMeter;
        final EnumSetting<MeterPlace> meterPlace;
        final IntSetting meterOffsetX;
        final IntSetting meterOffsetY;
        final BooleanSetting showSubtitles;
        final StringSetting captionFont;
        final IntSetting captionSize;
        final StringSetting captionTextColour;
        final IntSetting captionTextOpacity;
        final EnumSetting<CaptionStyle.Edge> captionEdge;
        final StringSetting captionBoxColour;
        final IntSetting captionBoxOpacity;
        final StringSetting captionWindowColour;
        final IntSetting captionWindowOpacity;
        final EnumSetting<CaptionStyle.Position> captionPosition;
        final IntSetting captionLines;
        final EnumSetting<CaptionStyle.SoundTags> captionSoundTags;
        final BooleanSetting captionFade;
        final StringSetting cardStyle;
        final StringSetting subtitleLanguage;

        Values(ConfigSpec.Builder b) {
            b.push("appearance", "How this client draws Soundstage's speakers. Affects nothing else.");
            driverExcursionGain = b.defineInRange("driverExcursionGain", D.driverExcursionGain(), 0.25, 4.0,
                    "How readily a speaker cone reaches its full travel.",
                    "1.0 is the standard look: each cone moves as far for its drawn size as the real",
                    "driver moves for its own, by its cabinet and how hard it plays. Higher values make",
                    "quiet music easier to see; lower values calm the cones down. The mechanical limit does not",
                    "change: a cone still stops where the cabinet's recess and the driver's own",
                    "suspension say it does, so this cannot push one through its grille.");
            smoothUnshownMotion = b.define("smoothUnshownMotion", D.smoothUnshownMotion(),
                    "Smooth away cone motion faster than this screen's frame rate can show.",
                    "Off draws each cone exactly where it is at every frame.");
            stationPage = b.define("stationPage", D.stationPage(),
                    "Draw a featured station's look on displays as a live page that shows where you point,",
                    "instead of the painted card.");
            stationVoteName = b.define("stationVoteName", D.stationVoteName(),
                    "The name your votes on a featured station's screens carry, sent from this game with each vote.",
                    "Empty until your first vote asks for it. A server that votes for its players uses your account",
                    "name and its own name instead. Set from the station's settings on its screen, or with Change",
                    "under Notices & privacy in a receiver's Settings.");
            stationMatchArtwork = b.define("stationMatchArtwork", D.stationMatchArtwork(),
                    "Colour a featured station's look from the cover art, as its app does. Off keeps the station's",
                    "own colours. Also under Look in a receiver's Settings.");
            trackChangeToast = b.define("trackChangeToast", D.trackChangeToast(),
                    "Show a toast naming the track when playback changes on a receiver nearby.",
                    "Turning it off means no announcement of a track change. Also under Notices & privacy in a",
                    "receiver's Settings.");
            trackChangeToastArtwork = b.define("trackChangeToastArtwork", D.trackChangeToastArtwork(),
                    "Download cover art and station pictures from the sites that host them, for the track notice, a",
                    "display's now-playing card, a featured station's screen and the receiver page. Each download",
                    "means this client connects to whoever hosts the image. With this off none are fetched and those",
                    "places name the track without a picture; pictures from the server's libraries still show.",
                    "Also under Notices & privacy in a receiver's Settings.");
            levelMeter = b.define("levelMeter", D.levelMeter(),
                    "Show the sound level meter: the level at your ears in each part of the sound, against where it",
                    "falls silent. Toggled with the Sound level meter key, which has no key until you set one.");
            meterPlace = b.defineEnum("meterPlace", D.meterPlace(),
                    "Where the sound level meter stands: TOP_LEFT, TOP, TOP_RIGHT, LEFT, CENTRE, RIGHT, BOTTOM_LEFT,",
                    "BOTTOM or BOTTOM_RIGHT. LEFT, the middle of the left edge, is clear of the game's own interface.");
            meterOffsetX = b.defineInRange("meterOffsetX", D.meterOffsetX(), -400, 400,
                    "How far across the meter stands from that place, in the interface's units (the GUI scale's):",
                    "inward from a left or right edge, rightward from the middle. Moves it clear of another overlay.");
            meterOffsetY = b.defineInRange("meterOffsetY", D.meterOffsetY(), -400, 400,
                    "How far down or up: inward from a top or bottom edge, downward from the middle.");
            showSubtitles = b.define("showSubtitles", D.showSubtitles(),
                    "Show a screen's subtitle captions, when the video playing on it has any.",
                    "Off draws no captions; nothing else about the screen's picture changes.");
            CaptionStyle t = CaptionStyle.TODAY;
            captionFont = b.defineOneOf("captionFont", t.font(), CaptionStyle.FONTS,
                    "The face captions are drawn in: " + String.join(", ", CaptionStyle.FONTS) + ".",
                    "Every caption setting is set from the Caption style page;"
                            + " there is rarely a reason to edit them here.");
            captionSize = b.defineInRange("captionSize", t.size(), CaptionStyle.MIN_SIZE, CaptionStyle.MAX_SIZE,
                    "How large captions are, in percent: 100 is the size they have always had.");
            captionSize.alias("appearance.subtitleSize", Values::sizeFromName);
            captionTextColour = b.define("captionTextColour", CaptionStyle.hex(t.textRgb()),
                    "The colour of a caption's text, as #RRGGBB.");
            captionTextOpacity = b.defineInRange("captionTextOpacity", t.textOpacity(), CaptionStyle.MIN_TEXT_OPACITY,
                    100, "How solid a caption's text is, in percent.");
            captionEdge = b.defineEnum("captionEdge", t.edge(),
                    "What edges the letters: NONE, OUTLINE, SHADOW, RAISED or DEPRESSED.");
            captionBoxColour = b.define("captionBoxColour", CaptionStyle.hex(t.boxRgb()),
                    "The colour of the box behind each line, as #RRGGBB.");
            captionBoxOpacity = b.defineInRange("captionBoxOpacity", t.boxOpacity(), 0, 100,
                    "How solid the box behind each line is, in percent; 0 draws none.");
            captionWindowColour = b.define("captionWindowColour", CaptionStyle.hex(t.windowRgb()),
                    "The colour of the window behind the whole caption, as #RRGGBB.");
            captionWindowOpacity = b.defineInRange("captionWindowOpacity", t.windowOpacity(), 0, 100,
                    "How solid the window behind the whole caption is, in percent; 0 draws none.");
            captionPosition = b.defineEnum("captionPosition", t.position(),
                    "Where a caption stands: FOOT of the display, INSIDE the picture, or the TOP.");
            captionLines = b.defineInRange("captionLines", t.lines(), 1, 3,
                    "The most lines a caption shows; a longer one shows its last lines.");
            captionSoundTags = b.defineEnum("captionSoundTags", t.soundTags(),
                    "Sound descriptions such as [door creaks]: SHOW, DIM or HIDE them.");
            captionFade = b.define("captionFade", t.fade(), "Fade captions in and out rather than switching them.");
            cardStyle = b.define("cardStyle", D.cardStyle(),
                    "What a display shows while it plays without a picture: card, the plain now-playing card; random,",
                    "a new scene on each display every 3 minutes; random_track, a new scene on each track (every 3",
                    "minutes on a track with no end); or a scene an installed visualizer add-on offers, by its name",
                    "(such as visualizers:halo). Set from the display menu.");
            subtitleLanguage = b.define("subtitleLanguage", D.subtitleLanguage(),
                    "The language subtitles are chosen in when a track is on Auto: empty for the game's own language,",
                    "or a game language code such as es_es. Set from the display menu.");
            b.pop();
        }

        // Kept on this class: the outer one registers its spec as it loads, which a unit test cannot.
        static Object sizeFromName(Object raw) {
            if (!(raw instanceof String name)) return null;
            try {
                return SubtitleSize.valueOf(name.strip().toUpperCase(Locale.ROOT)).percent;
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        // The style last made and the colour texts it was parsed
        // from: captions draw every frame, settings rarely change.
        private CaptionStyle made;
        private String madeText;
        private String madeBox;
        private String madeWindow;

        CaptionStyle style() {
            String text = captionTextColour.get();
            String box = captionBoxColour.get();
            String window = captionWindowColour.get();
            CaptionStyle last = made;
            if (last != null && Objects.equals(text, madeText) && Objects.equals(box, madeBox)
                    && Objects.equals(window, madeWindow) && last.font().equals(captionFont.get())
                    && last.size() == captionSize.get() && last.textOpacity() == captionTextOpacity.get()
                    && last.edge() == captionEdge.get() && last.boxOpacity() == captionBoxOpacity.get()
                    && last.windowOpacity() == captionWindowOpacity.get() && last.position() == captionPosition.get()
                    && last.lines() == captionLines.get() && last.soundTags() == captionSoundTags.get()
                    && last.fade() == captionFade.get()) {
                return last;
            }
            CaptionStyle t = CaptionStyle.TODAY;
            CaptionStyle style = new CaptionStyle(captionFont.get(), captionSize.get(),
                    CaptionStyle.parseHex(text, t.textRgb()), captionTextOpacity.get(),
                    captionEdge.get(), CaptionStyle.parseHex(box, t.boxRgb()),
                    captionBoxOpacity.get(), CaptionStyle.parseHex(window, t.windowRgb()),
                    captionWindowOpacity.get(), captionPosition.get(), captionLines.get(), captionSoundTags.get(),
                    captionFade.get());
            madeText = text;
            madeBox = box;
            madeWindow = window;
            made = style;
            return style;
        }

        void store(CaptionStyle style) {
            captionFont.set(style.font());
            captionSize.set(style.size());
            captionTextColour.set(CaptionStyle.hex(style.textRgb()));
            captionTextOpacity.set(style.textOpacity());
            captionEdge.set(style.edge());
            captionBoxColour.set(CaptionStyle.hex(style.boxRgb()));
            captionBoxOpacity.set(style.boxOpacity());
            captionWindowColour.set(CaptionStyle.hex(style.windowRgb()));
            captionWindowOpacity.set(style.windowOpacity());
            captionPosition.set(style.position());
            captionLines.set(style.lines());
            captionSoundTags.set(style.soundTags());
            captionFade.set(style.fade());
        }
    }

    @Override
    public float driverExcursionGain() {
        return (float) (double) VALUES.driverExcursionGain.get();
    }

    @Override
    public void setDriverExcursionGain(float gain) {
        double clamped = Math.max(0.25, Math.min(4.0, gain));
        VALUES.driverExcursionGain.set(clamped);
        save();
    }

    @Override
    public boolean smoothUnshownMotion() {
        return VALUES.smoothUnshownMotion.get();
    }

    @Override
    public void setSmoothUnshownMotion(boolean smooth) {
        VALUES.smoothUnshownMotion.set(smooth);
        save();
    }

    @Override
    public boolean stationPage() {
        return VALUES.stationPage.get();
    }

    @Override
    public void setStationPage(boolean page) {
        VALUES.stationPage.set(page);
        save();
    }

    @Override
    public String stationVoteName() {
        return VALUES.stationVoteName.get();
    }

    @Override
    public void setStationVoteName(String name) {
        VALUES.stationVoteName.set(name);
        save();
    }

    @Override
    public boolean stationMatchArtwork() {
        return VALUES.stationMatchArtwork.get();
    }

    @Override
    public void setStationMatchArtwork(boolean match) {
        VALUES.stationMatchArtwork.set(match);
        save();
    }

    @Override
    public boolean trackChangeToast() {
        return VALUES.trackChangeToast.get();
    }

    @Override
    public void setTrackChangeToast(boolean on) {
        VALUES.trackChangeToast.set(on);
        save();
    }

    @Override
    public boolean trackChangeToastArtwork() {
        return VALUES.trackChangeToastArtwork.get();
    }

    @Override
    public void setTrackChangeToastArtwork(boolean on) {
        VALUES.trackChangeToastArtwork.set(on);
        save();
    }

    @Override
    public boolean levelMeter() {
        return VALUES.levelMeter.get();
    }

    @Override
    public void setLevelMeter(boolean on) {
        VALUES.levelMeter.set(on);
        save();
    }

    @Override
    public MeterPlace meterPlace() {
        return VALUES.meterPlace.get();
    }

    @Override
    public int meterOffsetX() {
        return VALUES.meterOffsetX.get();
    }

    @Override
    public int meterOffsetY() {
        return VALUES.meterOffsetY.get();
    }

    @Override
    public void setMeterPlace(MeterPlace place) {
        VALUES.meterPlace.set(Objects.requireNonNull(place, "place"));
        save();
    }

    @Override
    public void setMeterOffsetX(int units) {
        VALUES.meterOffsetX.set(units);
        save();
    }

    @Override
    public void setMeterOffsetY(int units) {
        VALUES.meterOffsetY.set(units);
        save();
    }

    @Override
    public boolean showSubtitles() {
        return VALUES.showSubtitles.get();
    }

    @Override
    public void setShowSubtitles(boolean showSubtitles) {
        VALUES.showSubtitles.set(showSubtitles);
        save();
    }

    @Override
    public String cardStyle() {
        return VALUES.cardStyle.get();
    }

    @Override
    public void setCardStyle(String style) {
        VALUES.cardStyle.set(style == null ? "card" : style);
        save();
    }

    @Override
    public String subtitleLanguage() {
        return VALUES.subtitleLanguage.get();
    }

    @Override
    public void setSubtitleLanguage(String language) {
        VALUES.subtitleLanguage.set(language == null ? "" : language);
        save();
    }

    @Override
    public CaptionStyle captionStyle() {
        return VALUES.style();
    }

    @Override
    public void setCaptionStyle(CaptionStyle style) {
        VALUES.store(style == null ? CaptionStyle.TODAY : style);
        save();
    }

    static void save() {
        SettingsFiles.save(SPEC);
    }
}
