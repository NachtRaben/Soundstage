package com.nachtraben.soundstage.hive365.armaweave;

import com.nachtraben.soundstage.core.TrackTime;
import com.nachtraben.soundstage.core.hive365.HiveNames;
import com.nachtraben.soundstage.core.hive365.HivePictures;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;
import com.nachtraben.soundstage.core.hive365.StationPalette;
import com.nachtraben.soundstage.core.hive365.TextRequest;
import com.nachtraben.soundstage.core.hive365.VoteBook;
import dev.armadeus.armaweave.bind.Live;
import lombok.Getter;

import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

// What a station screen shows this player: the station's feed, its colours, the page they chose and their own drafts.
// It has no actions: a press on the page is found and handled by the game's touch code, never by the page.
@Getter
public final class StationTvModel {
    public record Tile(String title, String artist, String art) {}

    public record Row(String rank, String title, String artist, String art) {}

    public record Vote(String title, String artist, String art, String icon) {}

    public record Line(String kind, String text) {}

    public record News(String author, String initial, String avatar, String date, String title, String text,
                       String link, List<Line> lines) {}

    private String page = "listen";
    private final HiveListsModel lists = new HiveListsModel();
    private String station = "";
    private String onAir = "";
    private String djInitial = "";
    private String show = "";
    private boolean live;
    private String title = "";
    private String artist = "";
    private String art = "";
    private String cover = "";
    private String djArt = "";
    private String bee = "";
    private boolean timed;
    @Getter(lombok.AccessLevel.NONE)
    private volatile String elapsed = "";
    // Read when the picture is drawn, so the clock's second changes no page.
    private final Live<String> elapsedLive = () -> elapsed;
    private String total = "";
    private Tile played;
    private Tile next;
    private String justPlayed = "";
    private String upNext = "";
    private String colours = "";
    private String choon = "";
    private String poon = "";
    private String djftw = "";
    private boolean playing;
    private String notice = "";
    private boolean noticeRefused;

    private String voteName = "";
    private String initials = "";
    private boolean keyed;
    private boolean matchArtwork = true;
    private int choons;
    private int poons;
    private List<Vote> recent = List.of();

    private boolean requestsOpen;
    private String artistDraft = "";
    private String titleDraft = "";
    private String messageDraft = "";
    private String messageCount = "0 / 255";
    private String requestSend = "";
    private String shoutoutSend = "";
    private boolean requestBusy;
    private boolean shoutoutBusy;

    private List<News> news = List.of();
    private List<News> news2 = List.of();
    private News latest;
    private int newsIndex;
    private News newsShown;
    private List<Row> top40 = List.of();
    private List<Row> top3 = List.of();

    // Art is named only once its picture is held, so the page shows the bee until then. The labels are capitalised as
    // the player's language capitalises.
    public void set(StationNowPlaying np, String stationName, String justPlayedLabel, String upNextLabel, Locale locale,
                    Predicate<String> artReady) {
        station = stationName;
        onAir = np.onAirName();
        show = np.show();
        live = np.live();
        title = np.title();
        artist = np.artist();
        art = np.placeholderArt() ? "" : art(np.art(), artReady);
        // A song without its own cover shows whoever is on air, the Beekeeper's picture on AutoDJ, as the apps do.
        djArt = art(np.djArt(), artReady);
        cover = art.isEmpty() ? djArt : art;
        timed = np.durationMillis() > 0;
        total = timed ? TrackTime.format(np.durationMillis(), np.durationMillis()) : "";
        djInitial = initial(np.onAirName());
        StationNowPlaying.Played last = np.history().isEmpty() ? null : np.history().get(0);
        played = last == null ? null : new Tile(last.title(), last.artist(), tile(last.art(), artReady));
        // The app's footer: Up next while no DJ is live (a live
        // show freezes the queue), otherwise the last song played.
        boolean upNextShown = !np.live() && !np.nextTitle().isEmpty();
        next = upNextShown ? new Tile(np.nextTitle(), np.nextArtist(), tile(np.nextArt(), artReady)) : played;
        justPlayed = justPlayedLabel.toUpperCase(locale);
        upNext = (upNextShown ? upNextLabel : justPlayedLabel).toUpperCase(locale);
        requestsOpen = np.live();
    }

    // Whether the receiver plays, as its own Play button shows it; true when that changed.
    public boolean playing(boolean now) {
        if (now == playing) return false;
        playing = now;
        return true;
    }

    // The receiver's last notice, as its own screen shows it; an empty text clears it. True when that changed.
    public boolean notice(String text, boolean refused) {
        if (text.equals(notice) && refused == noticeRefused) return false;
        notice = text;
        noticeRefused = refused;
        return true;
    }

    public void bee(String name) {
        bee = name;
    }

    public void page(String page) {
        this.page = page;
    }

    // A cast vote takes the accent colour, a locked button dims, and DJFTW stays plain until it is cast.
    public void votes(VoteBook.State choonState, VoteBook.State poonState, VoteBook.State djftwState) {
        choon = look(choonState);
        poon = look(poonState);
        djftw = look(djftwState);
    }

    // The player's own name and votes, as the You page and the Requests page show them.
    public void you(String name, boolean keyedServer, boolean match, int choonCount, int poonCount, List<Vote> votes) {
        voteName = name;
        initials = initials(name);
        keyed = keyedServer;
        matchArtwork = match;
        choons = choonCount;
        poons = poonCount;
        recent = List.copyOf(votes.subList(0, Math.min(20, votes.size())));
    }

    public void drafts(String artistText, String titleText, String messageText, int messageMax) {
        artistDraft = artistText;
        titleDraft = titleText;
        messageDraft = messageText;
        String cleaned = TextRequest.clean(messageText, messageMax);
        messageCount = cleaned.codePointCount(0, cleaned.length()) + " / " + messageMax;
    }

    // Each Send button's label and whether it waits: sending, or counting down to the next allowed send.
    public void sends(String requestLabel, boolean requestWaits, String shoutoutLabel, boolean shoutoutWaits) {
        requestSend = requestLabel;
        requestBusy = requestWaits;
        shoutoutSend = shoutoutLabel;
        shoutoutBusy = shoutoutWaits;
    }

    public void news(List<News> posts, int shown) {
        news = List.copyOf(posts);
        news2 = news.subList(0, Math.min(2, news.size()));
        latest = news.isEmpty() ? null : news.get(0);
        newsIndex = news.isEmpty() ? 0 : Math.max(0, Math.min(shown, news.size() - 1));
        newsShown = news.isEmpty() ? null : news.get(newsIndex);
    }

    public void top40(List<Row> rows) {
        top40 = List.copyOf(rows);
        top3 = top40.subList(0, Math.min(3, top40.size()));
    }

    public boolean isHasNews() {
        return !news.isEmpty();
    }

    public boolean isHasTop40() {
        return !top40.isEmpty();
    }

    public boolean isHasRecent() {
        return !recent.isEmpty();
    }

    public boolean isCanRequest() {
        return requestsOpen && !requestBusy && !TextRequest.clean(artistDraft, TextRequest.MAX_FIELD).isEmpty()
                && !TextRequest.clean(titleDraft, TextRequest.MAX_FIELD).isEmpty();
    }

    public boolean isCanShoutout() {
        return requestsOpen && !shoutoutBusy && !TextRequest.clean(messageDraft, TextRequest.MAX_MESSAGE).isEmpty();
    }

    public static String initial(String name) {
        String t = name.strip();
        return t.isEmpty() ? "" : new String(Character.toChars(Character.toUpperCase(t.codePointAt(0))));
    }

    static String initials(String name) {
        return HiveNames.initials(name);
    }

    private static String look(VoteBook.State state) {
        return switch (state) {
            case SENDING -> "sending";
            case VOTED -> "voted";
            case LOCKED -> "locked";
            default -> "";
        };
    }

    // Answers whether the clock's text changed.
    public boolean time(long positionMillis, long durationMillis) {
        String now = timed ? TrackTime.format(positionMillis, durationMillis) : "";
        if (now.equals(elapsed)) return false;
        elapsed = now;
        return true;
    }

    public Live<String> getElapsed() {
        return elapsedLive;
    }

    public void palette(StationPalette.Tokens t) {
        colours = colours(t);
    }

    // The palette as the pages' style variables, for the station page and its pop-ups alike.
    public static String colours(StationPalette.Tokens t) {
        return "--bg: " + hex(t.background()) + "; --text: " + hex(t.text()) + "; --text2: "
                + hex(t.textSecondary()) + "; --text3: " + hex(t.textTertiary()) + "; --card: " + hex(t.card())
                + "; --tonal: " + hex(t.tonal()) + "; --accent: " + hex(t.accent()) + "; --onAccent: "
                + hex(t.onAccent()) + "; --onAir: " + hex(t.onAirCard()) + "; --chip: " + hex(t.chip())
                + "; --nav: " + hex(t.nav()) + "; --navBorder: " + hex(t.navBorder()) + "; --outline: "
                + hex(t.outline()) + "; --outlineStrong: " + hex(t.outlineStrong()) + "; --accentBox: "
                + hex(t.accentContainer()) + "; --live: " + hex(t.live()) + "; --railTint: " + rgba(t.accent(), 0.14);
    }

    public static String artName(String url) {
        return "mc:art:" + url;
    }

    private static String tile(String url, Predicate<String> ready) {
        String shown = HivePictures.shown(url, ready);
        return shown.isEmpty() ? "" : "mc:art:" + shown;
    }

    private static String art(String url, Predicate<String> ready) {
        return url.isEmpty() || !ready.test(url) ? "" : artName(url);
    }

    static String rgba(int rgb, double alpha) {
        return String.format(Locale.ROOT, "rgba(%d, %d, %d, %.2f)", rgb >> 16 & 0xFF, rgb >> 8 & 0xFF, rgb & 0xFF,
                alpha);
    }

    static String hex(int rgb) {
        return String.format(Locale.ROOT, "#%06x", rgb & 0xFFFFFF);
    }
}
