package com.nachtraben.soundstage.hive365.client;

import com.nachtraben.soundstage.client.armaweave.ArmaWeaveScreens;
import com.nachtraben.soundstage.client.video.GpuCompose;
import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.client.video.SubtitleLanguage;
import com.nachtraben.soundstage.client.video.ClientVideoReceivers;
import com.nachtraben.soundstage.core.PlayState;
import com.nachtraben.soundstage.core.hive365.FeaturedStations;
import com.nachtraben.soundstage.core.hive365.HiveLists;
import com.nachtraben.soundstage.core.hive365.HiveLocale;
import com.nachtraben.soundstage.core.hive365.HiveNewsText;
import com.nachtraben.soundstage.core.hive365.HivePictures;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;
import com.nachtraben.soundstage.core.hive365.StationPalette;
import com.nachtraben.soundstage.core.hive365.StationTvSize;
import com.nachtraben.soundstage.core.hive365.StationVote;
import com.nachtraben.soundstage.core.hive365.VoteRequest;
import com.nachtraben.soundstage.hive365.armaweave.HiveTextModel;
import com.nachtraben.soundstage.hive365.armaweave.StationTvModel;
import dev.armadeus.armalib.ui.ArtworkCache;
import dev.armadeus.armalib.ui.StreamingTexture;
import dev.armadeus.armalib.ui.surface.WorldSurface;
import dev.armadeus.armalib.ui.surface.ModResources;
import dev.armadeus.armaweave.embed.AppPage;
import dev.armadeus.armaweave.embed.ElementBox;
import dev.armadeus.armaweave.embed.ElementHit;
import dev.armadeus.armaweave.embed.ScrollIntoViewOptions;
import dev.armadeus.armaweave.embed.ScrollOffset;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

// The Hive365 TV app drawn by its ArmaWeave page, in place of the painted card's still layer, for one card. Which page
// shows, and every draft, is this player's own: a press changes only their view.
public final class StationScreenPage {
    static final String PAGE = "tv.html";

    // The mod's own copy only: no resource pack can change what a press on these pages does.
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    public static final ModResources RESOURCES = ModResources.ownJar(StationScreenPage.class,
            "assets/soundstage/ui/hive365");

    // The spectrum the page leaves room for; its long lines scroll on the page itself.
    private static final String[] BOXES = {"bars"};
    private static final String[] LISTEN_SCROLLED = {"now", "card-upnext", "card-news", "card-top40"};

    private final BlockPos receiverPos;
    private static final int LISTEN_TOP = 3;
    private final StationTvModel model = new StationTvModel();
    private final WorldSurface page;
    private long composed = -1;
    private long listenAfter = -1, scheduleAfter = -1;
    private int scheduleTries, listenTries;
    private StationNowPlaying shown;
    private StationPalette.Tokens tokens;
    private int art = -1;
    private long second = Long.MIN_VALUE;
    private long votes = Long.MIN_VALUE;
    private long drafts = Long.MIN_VALUE;
    private long lists = Long.MIN_VALUE;
    private boolean listsArt;
    private String youName;
    private boolean youKeyed;
    private boolean youMatch;
    private int width, height;
    // Replaced, never changed in place, since the card's painter thread reads it.
    private volatile Map<String, int[]> boxes;
    private boolean drawnOnce;
    private String backTo = "listen";
    private int newsIndex;
    private static final ScrollIntoViewOptions INTO_VIEW = ScrollIntoViewOptions.DEFAULT
            .withBlock(ScrollIntoViewOptions.Position.NEAREST).withBehavior(ScrollIntoViewOptions.Behavior.INSTANT);
    private static final ScrollIntoViewOptions AT_TOP = ScrollIntoViewOptions.DEFAULT
            .withBlock(ScrollIntoViewOptions.Position.START).withBehavior(ScrollIntoViewOptions.Behavior.INSTANT);
    private final HiveListsView listPages = new HiveListsView();
    // Set on the render thread when a picture lands, so the rows waiting for it rebuild once, at the next update.
    private boolean artArrived;
    private final Runnable stopArrivals;
    private int listenHeld;
    private int youHeld;
    private long sendsVersion = Long.MIN_VALUE;
    private long sendsSecond = Long.MIN_VALUE;
    private String sendsLabels = "";

    public StationScreenPage(BlockPos receiverPos) {
        this.receiverPos = receiverPos.immutable();
        model.palette(StationPalette.HIVE_NIGHT);
        model.page(HiveTvState.page(this.receiverPos));
        page = new WorldSurface(RESOURCES, PAGE, model, StationTvSize.LONG, StationTvSize.SHORT, 1f);
        stopArrivals = ArtworkCache.onArrival(url -> artArrived = true);
        prebuild();
    }

    // The typing dialog is warmed once the TV is first shown, so its first opening parses and lays out nothing.
    private void prebuild() {
        try {
            HiveTextModel sample = new HiveTextModel(t("request.title"), t("request.song_title"), "", "icon:music", "",
                    120, StationPalette.HIVE_NIGHT, text -> { });
            page.view().prebuild(AppPage.of(RESOURCES.address("text.html"), sample));
        } catch (RuntimeException e) {
            LOGGER.debug("The TV's typing dialog was not warmed", e);
        }
    }

    public static boolean wanted() {
        return SoundstageAppearance.get().stationPage() && GpuCompose.available();
    }

    public WorldSurface page() {
        return page;
    }

    // Before the page's first frame there is nothing on show to ask about.
    private boolean onShow() {
        return !page.view().closed() && page.view().scrollOffset() != null;
    }

    // An element's box on the page as {x, y, width, height} in CSS px, with the lists scrolled as shown, or null.
    public float @Nullable [] box(String id) {
        ElementBox b = page.view().closed() ? null : page.view().elementBox(id);
        return b == null ? null : new float[]{b.x(), b.y(), b.width(), b.height()};
    }

    // Changes with every frame the page shows, so a page switched to is known to have arrived once it moves on.
    private long shownVersion() {
        return page.view().surface().version();
    }

    public BlockPos receiverPos() {
        return receiverPos;
    }

    // The pressable element under a point in CSS px, by id, or null. Pressable elements carry the class "press".
    public @Nullable String button(float x, float y) {
        if (page.view().closed()) return null;
        for (ElementHit hit : page.view().elementsFromPoint(x, y)) {
            if (hit.hasClass("press")) return hit.id() == null || hit.id().isEmpty() ? null : hit.id();
        }
        return null;
    }

    // Whether a point lies on a list longer than its box, which a drag can scroll.
    public boolean scrollable(float x, float y) {
        ElementHit list = page.view().closed() ? null : page.view().scrollerAt(x, y, 0, 0);
        return list != null && list.scroll().maxY() > 0;
    }

    // The rows of a list at least partly in sight, by place: row i has the id rows-i. Null when the frame on show has
    // none, as before a page switched to has drawn.
    public @Nullable BitSet inView(String rows) {
        if (!onShow()) return null;
        BitSet out = null;
        for (int i = 0; ; i++) {
            String id = rows + "-" + i;
            if (page.view().elementBox(id) == null) return out;
            if (out == null) out = new BitSet();
            ElementBox shown = page.view().shownBox(id);
            if (shown != null && shown.height() > 0) out.set(i);
            // The rows run down the list, so once they have passed its bottom edge the rest are out of sight too.
            else if (!out.isEmpty()) return out;
        }
    }

    // The offset of the list holding the row with this id, NaN before the page has drawn it.
    private float scrollY(String id) {
        ScrollOffset at = onShow() ? page.view().scrollOffset(id) : null;
        return at == null ? Float.NaN : at.y();
    }

    // The place in its list that a row's id ends with ("agenda-row-3" is row 3), or -1 for an id that names no row.
    static int place(String id) {
        int dash = id.lastIndexOf('-'), n = 0;
        if (dash < 0 || dash + 1 == id.length() || id.length() - dash > 6) return -1;
        for (int i = dash + 1; i < id.length(); i++) {
            char c = id.charAt(i);
            if (c < '0' || c > '9') return -1;
            n = n * 10 + c - '0';
        }
        return n;
    }

    // Scrolls a row only partly in sight into view. False when it shows whole or its list can't move it further, so a
    // row that never fits whole is still pressed, not scrolled again.
    private boolean revealed(String id) {
        ElementBox box = page.view().elementBox(id), shown = page.view().shownBox(id);
        ScrollOffset list = page.view().scrollOffset(id);
        if (box == null || shown == null || list == null || box.equals(shown)) return false;
        boolean up = shown.y() > box.y() + 0.5f && list.y() > 0.5f;
        boolean down = shown.y() + shown.height() < box.y() + box.height() - 0.5f && list.y() < list.maxY() - 0.5f;
        if (!up && !down) return false;
        page.view().scrollIntoView(id, INTO_VIEW);
        return true;
    }

    // Moves the list an element scrolls with back to its top, through a point of the element in sight.
    private void toTop(String id) {
        ElementBox at = page.view().shownBox(id);
        ScrollOffset list = at == null ? null : page.view().scrollOffset(id);
        if (list != null && list.y() > 0) {
            page.scrollBy(at.x() + at.width() / 2, at.y() + Math.min(4, at.height() / 2), 0, -list.y());
        }
    }

    // A press and release on one element. A row only partly in sight is scrolled into view first, as the app's TV
    // focus does; the next press acts on it.
    public void pressed(String id) {
        if (revealed(id)) return;
        int place = place(id);
        int ordinal = Math.max(0, place);
        String kind = place < 0 ? id : id.substring(0, id.lastIndexOf('-'));
        switch (kind) {
            case "nav-listen", "mini" -> show("listen");
            case "nav-schedule" -> {
                model.getLists().openSchedule();
                scheduleAfter = shownVersion();
                scheduleTries = 0;
                show("schedule");
            }
            case "nav-requests" -> show("requests");
            case "nav-you" -> show("you");
            case "nav-more" -> show("more");
            case "choon", "poon", "djftw" -> StationButtons.press(receiverPos, id);
            case "play", "mini-play" -> StationButtons.play(receiverPos);
            case "card-upnext" -> {
                model.getLists().openHistory(false);
                open("history", "listen");
            }
            case "card-top40" -> {
                model.getLists().openHistory(true);
                open("top40", "listen");
            }
            case "day" -> {
                if (model.getLists().press(kind, ordinal)) listPages.invalidate();
                scheduleAfter = shownVersion();
                scheduleTries = 0;
            }
            case "recent-row", "top-row", "agenda-row", "coming-row" -> {
                if (model.getLists().press(kind, ordinal)) listPages.invalidate();
            }
            case "card-news" -> openNews(0, "listen");
            case "news-all" -> openNews(0, "more");
            case "news-row" -> openNews(ordinal, "more");
            case "news-item" -> {
                newsIndex = ordinal;
                model.news(model.getNews(), newsIndex);
                page.publish();
            }
            case "news-link" -> {
                if (model.getNewsShown() != null) HiveLinks.openPost(model.getNewsShown().link());
            }
            case "back" -> show(backTo);
            case "edit-name", "change-name", "set-name" -> {
                if (!model.isKeyed()) StationButtons.openSettings(receiverPos);
            }
            case "set-match" ->
                    SoundstageAppearance.get().setStationMatchArtwork(
                            !SoundstageAppearance.get().stationMatchArtwork());
            case "field-artist" -> type("request.title", "request.artist", "", "icon:music", HiveTvState.artist(),
                    HiveRequests.ARTIST_MAX, HiveTvState::artist);
            case "field-title" -> type("request.title", "request.song_title", "", "icon:music", HiveTvState.title(),
                    HiveRequests.TITLE_MAX, HiveTvState::title);
            case "field-message" -> type("shoutout.title", "shoutout.message", "shoutout.placeholder",
                    "icon:message-square", HiveTvState.message(), HiveRequests.MESSAGE_MAX, HiveTvState::message);
            case "send-request" -> {
                if (model.isCanRequest()) HiveRequests.send(receiverPos, HiveRequests.Kind.REQUEST,
                        HiveTvState.artist().strip(), HiveTvState.title().strip());
            }
            case "send-shoutout" -> {
                if (model.isCanShoutout()) HiveRequests.send(receiverPos, HiveRequests.Kind.SHOUTOUT,
                        HiveTvState.message().strip(), "");
            }
            default -> {
                if (HiveLinks.has(id)) HiveLinks.open(id);
            }
        }
    }

    private void show(String name) {
        if (name.equals("listen") && !model.getPage().equals("listen")) {
            listenAfter = shownVersion();
            listenTries = 0;
        }
        HiveTvState.page(receiverPos, name);
        model.page(name);
        page.publish();
    }

    private void open(String name, String from) {
        backTo = from;
        show(name);
    }

    private void openNews(int index, String from) {
        newsIndex = index;
        model.news(model.getNews(), index);
        open("news", from);
    }

    // The field's dialog, open or closed as the app's fields are; only Send follows the open state, and only Save
    // changes the draft.
    private void type(String title, String label, String placeholder, String icon, String text, int max,
                      Consumer<String> saved) {
        HiveTextModel popup = new HiveTextModel(t(title), t(label), placeholder.isEmpty() ? "" : t(placeholder), icon,
                text, max, tokens, saved);
        ArmaWeaveScreens.show(t(title), RESOURCES, "text.html", popup, null);
    }

    private static String t(String key) {
        return Component.translatable("gui.soundstage.hive." + key).getString();
    }

    public StreamingTexture texture() {
        return page.texture();
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public float scale() {
        return StationTvSize.scale(width, height);
    }

    // The boxes the card's compose pass fills, by id: the spectrum, as left, top, right and bottom in the card's
    // pixels, once the page has been laid out. A box out of sight is left out.
    public Map<String, int[]> boxes() {
        return boxes;
    }

    // Brings the page up to the station's feed, colours, art, clock and this player's own state. Nothing is rebuilt
    // unless one of them changed.
    public void update(StationNowPlaying np, StationPalette.Tokens palette, long positionMillis) {
        boolean showArt = SoundstageAppearance.get().trackChangeToastArtwork();
        int artNow = showArt
                ? HivePictures.cardHeld(np, url -> ArtworkCache.get(url) != null, ArtworkCache::failed) : -1;
        long now = System.currentTimeMillis();
        long voted = StationVotes.stamp(now);
        // The feed hands the same record until it changes; a new one that looks the same is taken without a rebuild.
        boolean newLook = false;
        if (np != shown) {
            newLook = shown == null || !np.sameLook(shown);
            if (!newLook) shown = np;
        }
        if (newLook || voted != votes) {
            votes = voted;
            model.votes(StationVotes.look(np, StationVote.CHOON, now), StationVotes.look(np, StationVote.POON, now),
                    StationVotes.look(np, StationVote.DJFTW, now));
            you(showArt);
            page.publish();
        }
        if (newLook || artNow != art) {
            shown = np;
            art = artNow;
            model.set(np, FeaturedStations.HIVE365.name(),
                    Component.translatable("gui.soundstage.card.station.just_played").getString(),
                    Component.translatable("gui.soundstage.card.station.up_next").getString(),
                    HiveLocale.forGameLanguage(SubtitleLanguage.gameLanguage()),
                    // Held only: asking here would also fetch a tile's full-size fallback while its small copy loads.
                    url -> showArt && ArtworkCache.holds(url));
            model.bee(HiveArt.bee());
            second = Long.MIN_VALUE;
            page.publish();
        }
        StationButtons.Notice notice = StationButtons.notice(receiverPos, System.nanoTime());
        boolean playChanged = model.playing(ClientVideoReceivers.playShown(receiverPos) == PlayState.PLAYING);
        boolean noticeChanged = model.notice(notice == null ? "" : notice.text(), notice != null && notice.refused());
        if (playChanged || noticeChanged) page.publish();
        String name = name();
        boolean keyed = !StationVotes.voteServer().isEmpty();
        boolean match = SoundstageAppearance.get().stationMatchArtwork();
        if (!name.equals(youName) || keyed != youKeyed || match != youMatch) {
            youName = name;
            youKeyed = keyed;
            youMatch = match;
            you(showArt);
            page.publish();
        }
        boolean arrived = artArrived;
        artArrived = false;
        if (listPages.update(model, showArt, newsIndex, this::inView, arrived, this::scrollY)) page.publish();
        if (arrived) {
            int held = listenHeld(HiveListsClient.get(np.stationId()), showArt);
            if (held != listenHeld) {
                listenHeld = held;
                lists = Long.MIN_VALUE;
            }
            int votes = youHeld(showArt);
            if (votes != youHeld) {
                youHeld = votes;
                you(showArt);
                page.publish();
            }
        }
        if (HiveListsClient.stamp() != lists || showArt != listsArt) {
            lists = HiveListsClient.stamp();
            listsArt = showArt;
            lists(HiveListsClient.get(np.stationId()), showArt);
            page.publish();
        }
        long sendSecond = now / 1000;
        if (sendSecond != sendsSecond) HiveRequests.expire(now);
        if (HiveRequests.version() != sendsVersion || sendSecond != sendsSecond) {
            sendsVersion = HiveRequests.version();
            sendsSecond = sendSecond;
            String request = send(HiveRequests.Kind.REQUEST, now);
            String shoutout = send(HiveRequests.Kind.SHOUTOUT, now);
            if (!(request + "|" + shoutout).equals(sendsLabels)) {
                sendsLabels = request + "|" + shoutout;
                model.sends(request, busy(HiveRequests.Kind.REQUEST, now), shoutout,
                        busy(HiveRequests.Kind.SHOUTOUT, now));
                page.publish();
            }
        }
        if (HiveTvState.version() != drafts) {
            drafts = HiveTvState.version();
            model.drafts(HiveTvState.artist(), HiveTvState.title(), HiveTvState.message(), HiveRequests.MESSAGE_MAX);
            page.publish();
        }
        if (palette != null && palette != tokens) {
            tokens = palette;
            HiveTvState.tokens(palette);
            model.palette(palette);
            page.publish();
        }
        long s = positionMillis / 1000;
        if (s != second) {
            second = s;
            if (model.time(positionMillis, np.durationMillis()) && "listen".equals(model.getPage())) page.repaint();
        }
    }

    // The server's news and Top 40, as the Listen, More and News pages show them.
    private List<HiveLists.News> newsFrom;
    private String newsIn;
    private List<StationTvModel.News> posts = List.of();

    private void lists(HiveLists l, boolean showArt) {
        String language = SubtitleLanguage.gameLanguage();
        if (l.news() != newsFrom || !language.equals(newsIn)) {
            newsFrom = l.news();
            newsIn = language;
            posts = news(l.news());
        }
        model.news(posts, newsIndex);
        List<StationTvModel.Row> rows = new ArrayList<>();
        List<HiveLists.Top40> top = l.top40();
        for (int i = 0; i < top.size(); i++) {
            HiveLists.Top40 t = top.get(i);
            // Listen shows three rows; asking for the other pictures would queue them ahead of the page in view.
            String art = i < LISTEN_TOP ? tileHeld(t.art(), showArt) : "";
            rows.add(new StationTvModel.Row(Integer.toString(t.place()), t.title(), t.artist(), art));
        }
        model.top40(rows);
    }

    // The news posts as the More and News pages show them, made when the news or the game's language changes.
    private static List<StationTvModel.News> news(List<HiveLists.News> news) {
        List<StationTvModel.News> out = new ArrayList<>();
        for (HiveLists.News n : news) {
            HiveNewsText.Preview preview = HiveNewsText.previewOf(HiveNewsText.clean(n.content()));
            List<StationTvModel.Line> lines = new ArrayList<>();
            for (HiveNewsText.Block b : HiveNewsText.parse(n.content())) {
                String kind = switch (b.kind()) {
                    case HEADING -> "h" + b.level();
                    case BULLET -> "li";
                    default -> "p";
                };
                String bullet = b.kind() == HiveNewsText.Kind.BULLET ? "\u2022  " : "";
                lines.add(new StationTvModel.Line(kind, bullet + b.plain()));
            }
            // No avatar: this game fetches no picture the server did not send for the station's songs.
            String avatar = "";
            String date = n.timeMillis() <= 0 ? "" : HiveLocale.newsDate(n.timeMillis(), ZoneId.systemDefault(),
                    HiveLocale.forGameLanguage(SubtitleLanguage.gameLanguage()));
            out.add(new StationTvModel.News(n.author(), StationTvModel.initial(n.author()), avatar, date,
                    preview.title(), preview.body(), HiveNewsText.firstLink(n.content()), lines));
        }
        return out;
    }

    private static int youHeld(boolean showArt) {
        int n = 0;
        for (StationTvModel.Vote v : StationVotes.recent()) if (!held(v.art(), showArt).isEmpty()) n++;
        return n;
    }

    // What Listen's Top 40 card shows; it changes as each cover replaces the Beekeeper, which a count of rows did not.
    private static int listenHeld(HiveLists l, boolean showArt) {
        return showArt ? HivePictures.tilesShown(l.top40(), LISTEN_TOP, ArtworkCache::holds) : 0;
    }

    // A list row's picture as the app draws it: its small cover once held, else the Beekeeper.
    private static String tileHeld(String url, boolean showArt) {
        String shown = showArt ? HivePictures.shown(url, ArtworkCache::holds) : "";
        return shown.isEmpty() ? "" : StationTvModel.artName(shown);
    }

    private static String held(String url, boolean showArt) {
        return showArt && url != null && !url.isEmpty() && ArtworkCache.get(url) != null
                ? StationTvModel.artName(url) : "";
    }

    // The Send button's label as the app words it: sending, the countdown to the next allowed send, or Send.
    private static String send(HiveRequests.Kind kind, long now) {
        String form = kind == HiveRequests.Kind.SHOUTOUT ? "shoutout" : "request";
        if (HiveRequests.sending(kind, now)) return t("requests.sending");
        long wait = HiveRequests.waitMillis(kind, now);
        if (wait <= 0) return t(form + ".send");
        long s = (wait + 999) / 1000;
        return Component.translatable("gui.soundstage.hive." + form + ".next_in",
                String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)).getString();
    }

    private static boolean busy(HiveRequests.Kind kind, long now) {
        return HiveRequests.sending(kind, now) || HiveRequests.waitMillis(kind, now) > 0;
    }

    private void you(boolean showArt) {
        List<StationTvModel.Vote> recent = new ArrayList<>();
        for (StationTvModel.Vote v : StationVotes.recent()) {
            String a = showArt && !v.art().isEmpty() && ArtworkCache.get(v.art()) != null
                    ? StationTvModel.artName(v.art()) : "";
            recent.add(new StationTvModel.Vote(v.title(), v.artist(), a, v.icon()));
        }
        model.you(name(), !StationVotes.voteServer().isEmpty(), SoundstageAppearance.get().stationMatchArtwork(),
                StationVotes.choons(), StationVotes.poons(), recent);
    }

    private String nameAccount, nameServer, nameSaved, nameShown = "";

    // The name this player's votes and requests carry, as the apps show it; cleaned again only when what it is made
    // from changes, since the page asks every frame.
    private String name() {
        Minecraft mc = Minecraft.getInstance();
        String account = mc.player == null ? "" : mc.player.getScoreboardName();
        String server = StationVotes.voteServer();
        String saved = SoundstageAppearance.get().stationVoteName();
        if (account.equals(nameAccount) && server.equals(nameServer) && saved.equals(nameSaved)) return nameShown;
        nameAccount = account;
        nameServer = server;
        nameSaved = saved;
        String chosen = VoteRequest.name(saved);
        nameShown = !server.isEmpty() ? VoteRequest.attributed(account, server)
                : chosen.isEmpty() ? VoteRequest.name(account) : chosen;
        return nameShown;
    }

    // Sizes the page to the card and answers whether its picture changed since the card last took it. The page itself
    // is drawn at the start of the frame.
    public boolean draw(int cardWidth, int cardHeight) {
        // A card released while a frame was on its way: its view is closed and takes no more calls.
        if (page.view().closed()) return false;
        if (cardWidth != width || cardHeight != height) {
            width = cardWidth;
            height = cardHeight;
            // The page fills the card, so the TV sits centred between equal bands and a pointer maps across all of it.
            page.view().resize(width / scale(), height / scale(), scale());
            drawnOnce = false;
        }
        page.seen((float) width * height);
        long c = page.composites();
        if (c == composed || !onShow()) return false;
        composed = c;
        long shown = shownVersion();
        // Listen opens at its top on every visit, the cards column too, as the app's does. A frame built before the
        // switch can still arrive first, so this waits for one that shows Listen.
        if (listenAfter >= 0 && shown > listenAfter) {
            for (String id : LISTEN_SCROLLED) toTop(id);
            if (page.view().elementBox("now") != null || ++listenTries > 30) listenAfter = -1;
        }
        if (scheduleAfter >= 0 && shown > scheduleAfter && (agendaAtFirst() || ++scheduleTries > 30)) {
            scheduleAfter = -1;
        }
        drawnOnce = true;
        Map<String, int[]> now = new HashMap<>();
        float k = scale();
        for (String id : BOXES) {
            ElementBox b = page.view().elementBox(id);
            if (b == null || !b.equals(page.view().shownBox(id))) continue;
            now.put(id, new int[]{Math.round(b.x() * k), Math.round(b.y() * k), Math.round((b.x() + b.width()) * k),
                    Math.round((b.y() + b.height()) * k)});
        }
        if (boxes == null || !same(now, boxes)) boxes = now;
        return true;
    }

    private static boolean same(Map<String, int[]> a, Map<String, int[]> b) {
        if (a.size() != b.size()) return false;
        for (Map.Entry<String, int[]> e : a.entrySet()) {
            if (!Arrays.equals(e.getValue(), b.get(e.getKey()))) return false;
        }
        return true;
    }

    // A list keeps its old offset across a new day's rows, so the day's first row is put at the top once a frame shows
    // them. False until then.
    private boolean agendaAtFirst() {
        String row = "agenda-row-" + Math.max(0, model.getLists().firstCurrent());
        if (page.view().elementBox(row) == null) return false;
        page.view().scrollIntoView(row, AT_TOP);
        return true;
    }

    public boolean drawn() {
        return drawnOnce;
    }

    public void release() {
        stopArrivals.run();
        page.close();
    }
}
