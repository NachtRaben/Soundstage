package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.client.armaweave.browse.Browser;
import dev.armadeus.armaweave.data.Data;
import com.nachtraben.soundstage.addon.Addons;
import com.nachtraben.soundstage.api.ReceiverShare;
import com.nachtraben.soundstage.api.receiver.ReceiverKey;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.block.PartyBoxBlockEntity;
import com.nachtraben.soundstage.config.MeterPlace;
import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.core.hive365.VoteRequest;
import com.nachtraben.soundstage.hive365.armaweave.StationSettingsModel;
import com.nachtraben.soundstage.core.PlayState;
import com.nachtraben.soundstage.core.ShownPosition;
import com.nachtraben.soundstage.core.TrackTime;
import com.nachtraben.soundstage.core.LockRule;
import com.nachtraben.soundstage.core.view.ReceiverView;
import com.nachtraben.soundstage.core.view.ViewerTable;
import com.nachtraben.soundstage.core.video.AudioChoice;
import com.nachtraben.soundstage.network.QueueOpC2SPacket;
import com.nachtraben.soundstage.network.ReceiverNoticeS2CPacket;
import com.nachtraben.soundstage.network.SpeakerControlC2SPacket;
import com.nachtraben.soundstage.network.SpeakerControlC2SPacket.Action;
import com.nachtraben.soundstage.network.ReceiverViewS2CPacket;
import com.nachtraben.soundstage.util.PlayerMessage;
import dev.armadeus.armalib.ui.surface.Synced;
import dev.armadeus.armaweave.bind.Live;
import dev.armadeus.armaweave.bind.UiAction;
import dev.armadeus.armaweave.bind.UiWritable;
import dev.armadeus.armaweave.widgets.SettingsPanel;
import lombok.Getter;
import lombok.Setter;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.regex.Pattern;

// The receiver and party box page: what the server last said of the receiver, and the controls that change it.
public class ReceiverModel {
    private static final long CLEAR_ARMED_NANOS = 3_000_000_000L;
    private static final String LIVE = "gui.soundstage.page.chip.live";
    private static final Pattern BARE_LINK = Pattern.compile(
            "(?i)(www\\.)?[a-z0-9-]+(\\.[a-z0-9-]+)*\\.[a-z]{2,}(/\\S*)?");
    // Only the sources' own prefixes: "research: a song" is words to search for.
    private static final Pattern PREFIXED = Pattern.compile("(?s)(ytsearch|ytmsearch|scsearch|media):.+");

    // A provider's label is a translation key, which the page reads in the player's language.
    public record Provider(String prefix, String label) {}

    private static final List<Provider> PROVIDERS = List.of(
            new Provider("ytsearch:", "gui.soundstage.page.provider.youtube"),
            new Provider("ytmsearch:", "gui.soundstage.page.provider.youtube_music"),
            new Provider("scsearch:", "gui.soundstage.page.provider.soundcloud"));

    public record Track(String title, String artist, String art, int seconds, boolean live,
            String length) implements Data {}

    // The add bar's text as Add would send it, what it lists (SearchResults.listed), the line under the bar and the
    // button's label key.
    private record Typed(String sent, String listed, String resolved, String label) {}

    // One of the nine places the level meter can stand, laid out on the page as a small picture of the screen.
    public record MeterSpot(String key, String name, boolean selected) {}

    private final PagePos pos;
    private final Object dimension;
    private final boolean partyBox;
    private final Consumer<Object> send;
    private final PageSpectrum spectrum;
    @Getter
    private final ReceiverPart receiver = new ReceiverPart();
    @Getter
    private final PlayerPart player = new PlayerPart();
    @Getter
    private final DisplaysPart displays;
    @Getter
    private final SpeakersPart speakers;
    @Getter
    private final ViewerChoices you;
    @Getter
    private final StatsModel stats;
    @Getter
    private final SettingsPart settings;
    @Getter
    private String tab = "now";
    // Settings reopens the topic last read, and Back the activity Settings was opened from.
    private String lastTopic = "receiver";
    private String lastActivity = "now";
    private final VisualizerTiles tiles;
    // The Video decoders topic's part, made when the topic opens and released when it closes.
    @Getter
    private DecodersModel dec;
    // The server's settings, held while the Server or Stats topic shows; null otherwise, and always for a non-operator.
    @Getter
    private SettingsPanel server;
    private final ServerSettingsPage.Holder serverHolder = new ServerSettingsPage.Holder() {
        @Override
        public PageHost host() { return host; }

        @Override
        public boolean editing() { return tab.equals("server"); }

        @Override
        public void openServerDecoders() {
            tab("decoders");
            if (dec != null) dec.view("server");
        }
    };
    private SpeakerSettingsModel boxTune;
    // The Library tab's browser, once the server has said what can be browsed; null until then.
    @Getter
    private Browser library;
    @Getter
    private final boolean popped;
    // The add bar's search results, picked from in a dialog over this page.
    @Getter
    private final SearchResults results;
    // The library session with the server, from when the Library tab or a search first needs it until the page closes.
    private BrowsePage librarySession;
    // What this page queued from its lists, shown as checks there.
    private final QueuedMarks marks = new QueuedMarks();
    private Shown view;
    private Consumer<Shown> libraryBind;
    private Runnable closer;
    private PageHost host = PageHost.GAME;

    // The view as the server last sent it, and whether the server last said the receiver is out of reach. Until the
    // server first answers, nothing can be changed, and an ask with no answer is made again.
    private static final long ASK_AGAIN_NANOS = 2_500_000_000L;
    private ReceiverView told = ReceiverView.EMPTY;
    private boolean away;
    private boolean answered;
    private long askedAt;
    private final String dimensionId;
    private final String titleKey;
    private String title = "";
    private String artist = "";
    private String thumbnail = "";
    private boolean playing;
    private int volume = IAudioReceiver.DEFAULT_VOLUME;
    private List<ReceiverView.QueueRow> queue = List.of();
    private int loopMode;
    private boolean shuffle;
    private boolean locked;
    private boolean pictureEnabled = true;
    private boolean levelling;
    private boolean browseAvailable;
    private long duration;
    private long position;
    private long syncedAt;
    private AudioChoice.Offer offer;
    private Double seekPreview;
    private PlayState state = PlayState.PAUSED;
    private final ShownPosition held = new ShownPosition();
    private int seeksSeen = -1;
    private int seeksAsked = -1;
    private final Synced<Integer> volumeSynced;

    private final PageWorld game;
    private final RecentSearches recent;

    public ReceiverModel(PageWorld game, PagePos pos, boolean partyBox) {
        this(game, pos, partyBox, false, game::send, RecentSearches.GAME);
    }

    public ReceiverModel(PageWorld game, PagePos pos, boolean partyBox, Consumer<Object> send) {
        this(game, pos, partyBox, false, send, RecentSearches.GAME);
    }

    ReceiverModel(PageWorld game, PagePos pos, boolean partyBox, boolean popped, Consumer<Object> send,
                  RecentSearches recent) {
        this.game = game;
        this.recent = recent;
        player.provider(recent.lastSource(player.provider));
        this.dimension = game.dimension();
        this.dimensionId = game.dimensionId();
        this.pos = pos;
        this.partyBox = partyBox;
        this.titleKey = game.receiverTitleKey(pos, partyBox);
        this.popped = popped;
        this.send = send;
        this.spectrum = new PageSpectrum(game, pos);
        this.volumeSynced = Synced.of(() -> volume,
                v -> new SpeakerControlC2SPacket(PageGame.block(pos), Action.SET_VOLUME, "", v),
                send).when(this::mayEdit);
        this.speakers = new SpeakersPart(game, pos, () -> told, send, this::mayEdit);
        this.displays = new DisplaysPart(game, () -> told, send, this::mayEdit, () -> pictureEnabled, () -> {
            pictureEnabled = !pictureEnabled;
            control(Action.TOGGLE_PICTURE, "");
        });
        this.you = new ViewerChoices(game, () -> pos, () -> pos, send, () ->
                ArmaWeaveScreens.openCaptionStyle(host, null, () -> ArmaWeaveScreens.openReceiver(pos, partyBox)));
        this.stats = new StatsModel(game, pos, this::loaded, () -> player.getAudioTrackLabel(),
                () -> you.getSubtitleTrackLabel());
        this.results = new SearchResults(game, pos, send, this::mayEdit, this::librarySession, () -> host,
                marks);
        this.settings = new SettingsPart(SettingRows.of(receiver), game::text, game::language, new SettingLinks());
        this.tiles = new VisualizerTiles(game);
    }

    public PagePos pos() { return pos; }
    public boolean partyBox() { return partyBox; }
    public void opened() {
        askedAt = System.nanoTime();
        view(Action.REQUEST_SYNC);
    }

    // Once a tick while open: an ask the server never answered (lost, or over budget) is made again.
    public void tick(long nanos) {
        if (!answered && nanos - askedAt > ASK_AGAIN_NANOS) opened();
        if (!admits(tab)) tab(isSettingsMode() ? "receiver" : "now");
        // An operator who is demoted while a search or the server's rows are open loses them.
        if (server != null && !game.operator()) releaseServer();
    }

    private void view(Action action) {
        send.accept(new SpeakerControlC2SPacket(PageGame.block(pos), action, dimensionId, ViewerTable.PAGE));
    }

    // The game screen and a pop-out of the same receiver share the player's one view of it from the server.
    public void closed() {
        stats.close();
        releaseDec();
        releaseServer();
        you.releaseCards();
        if (librarySession != null) librarySession.release();
        librarySession = null;
        library = null;
        if (popped ? ArmaWeaveScreens.showsReceiver(pos) : Popouts.isOpenFor(pos)) return;
        view(Action.CLOSE_SYNC);
    }

    public void host(PageHost host) {
        this.host = host;
        speakers.host(host);
    }

    // The server's view of this receiver: a whole one when the page opens or comes back in reach, then its changes.
    public void update(ReceiverViewS2CPacket packet) {
        if (!pos.equals(PageGame.page(packet.pos())) || !Objects.equals(dimension, game.dimension())) return;
        answered = true;
        away = !packet.reachable();
        if (away) return;
        told = told.with(packet.sections(), packet.view());
        if (packet.has(ReceiverView.CONTROLS)) {
            ReceiverView.Controls controls = told.controls();
            volume = controls.volume();
            loopMode = controls.loopMode();
            shuffle = controls.shuffle();
            locked = controls.locked();
            pictureEnabled = controls.picture();
            levelling = controls.levelling();
            browseAvailable = controls.browse();
        }
        if (packet.has(ReceiverView.QUEUE)) queue = told.queue();
        if (packet.has(ReceiverView.TRACK)) track(told.track());
    }

    private void track(ReceiverView.Track track) {
        title = track.title();
        artist = track.artist();
        thumbnail = track.thumbnail();
        playing = track.state() != PlayState.PAUSED;
        duration = track.duration();
        position = track.position();
        syncedAt = System.currentTimeMillis();
        state = track.state();
        seeksSeen = track.seeks();
        if (held.waiting() && seeksSeen != seeksAsked) held.clear();
        offer = track.audio();
        seekPreview = null;
    }

    // Each topic's lifetime is here: Stats' figures, the decoders part, and the receiver's cards for the tiles.
    @UiAction
    public void tab(String next) {
        if (!admits(next)) return;
        String was = tab;
        tab = next;
        if (isTopic(next)) lastTopic = next;
        else lastActivity = next;
        if (next.equals("library")) librarySession();
        if (next.equals("stats")) stats.open();
        else if (was.equals("stats")) stats.close();
        if (next.equals("decoders")) openDec();
        else if (was.equals("decoders")) releaseDec();
        if (!isTopic(next)) settings.clearQuery();
        holdServer();
        if (next.equals("look") && !partyBox) you.holdCards();
        else if (was.equals("look")) you.releaseCards();
    }

    public static boolean isTopic(String tab) {
        return switch (tab) {
            case "receiver", "look", "notices", "decoders", "server", "stats" -> true;
            default -> false;
        };
    }

    // Server and Stats are an operator's alone, as the server sends them to operators alone; a party box drives no
    // screens.
    boolean admits(String tab) {
        return switch (tab) {
            case "now", "receiver", "look", "notices" -> true;
            case "server", "stats" -> game.operator();
            case "displays", "speakers", "decoders" -> !partyBox;
            case "library" -> browseAvailable;
            default -> false;
        };
    }

    public boolean isSettingsMode() { return isTopic(tab); }

    @UiAction
    public void openSettings() { tab(admits(lastTopic) ? lastTopic : "receiver"); }

    @UiAction
    public void back() { tab(admits(lastActivity) ? lastActivity : "now"); }

    // The open topic's name, and whose setting it holds: everyone here, only this player, or operators.
    public String getTopicTitle() { return game.text(topicTitleKey(tab, partyBox)); }

    public String getTopicTag() {
        String key = topicTagKey(tab);
        return key.isEmpty() ? "" : game.text(key);
    }

    public boolean isTopicYours() { return isYours(tab); }

    public static String topicTitleKey(String tab, boolean partyBox) {
        return switch (tab) {
            case "receiver" -> partyBox ? "gui.soundstage.page.settings.this_party_box"
                    : "gui.soundstage.page.settings.this_receiver";
            case "look" -> "gui.soundstage.page.settings.look";
            case "notices" -> "gui.soundstage.page.settings.notices";
            case "decoders" -> "gui.soundstage.page.decoders.title";
            case "speakers" -> "gui.soundstage.receiver.tab.speakers";
            case "displays" -> "gui.soundstage.receiver.tab.displays";
            case "server" -> "gui.soundstage.page.settings.server";
            case "stats" -> "gui.soundstage.page.stats.title";
            default -> "gui.soundstage.page.receiver.settings";
        };
    }

    public static String topicTagKey(String tab) {
        return switch (tab) {
            case "receiver" -> "gui.soundstage.page.settings.tag_everyone";
            case "look", "notices", "decoders" -> "gui.soundstage.page.settings.tag_you";
            case "server" -> "gui.soundstage.page.settings.tag_server";
            case "stats" -> "gui.soundstage.page.stats.operators_only";
            default -> "";
        };
    }

    public static boolean isYours(String tab) {
        return tab.equals("look") || tab.equals("notices") || tab.equals("decoders");
    }

    private void openDec() {
        if (dec != null) return;
        dec = new DecodersModel(game, pos);
        dec.setHost(host);
        dec.setStatsInPage(() -> tab("stats"));
        if (view != null) dec.attached(view);
    }

    // Server and Stats show the server's settings, and so does a search while it may find them.
    private void holdServer() {
        boolean wanted = game.operator()
                && (tab.equals("server") || tab.equals("stats") || isSettingsMode() && settings.isSearching());
        if (wanted) server = game.holdServerSettings(serverHolder);
        else releaseServer();
    }

    // What the settings search reaches of this page.
    private final class SettingLinks implements SettingsPart.Links {
        @Override
        public List<SettingsPart.ServerRow> serverRows() {
            if (server == null) return List.of();
            List<SettingsPart.ServerRow> rows = new ArrayList<>();
            for (SettingsPanel.Group g : server.getGroups()) {
                for (SettingsPanel.Row r : g.entries()) rows.add(new SettingsPart.ServerRow(r.path(), r.title(),
                        r.help(), g.name(), r));
            }
            return rows;
        }

        @Override
        public String topicName(String topic) { return game.text(topicTitleKey(topic, partyBox)); }

        @Override
        public void reveal(String topic, String anchor) {
            tab(topic);
            if (view != null && !anchor.isEmpty() && tab.equals(topic)) view.reveal(anchor);
        }

        @Override
        public void revealServer(String group, String anchor) {
            tab("server");
            if (server != null) server.section(group);
            if (view != null && tab.equals("server")) view.reveal(anchor);
        }

        @Override
        public void searching(boolean on) { holdServer(); }
    }

    void focusSettingsSearch() {
        if (view != null) view.focus(ReceiverKeys.SETTINGS_FIND);
    }

    private void releaseServer() {
        if (server == null) return;
        game.releaseServerSettings(serverHolder);
        server = null;
    }

    private void releaseDec() {
        if (dec == null) return;
        dec.release();
        dec = null;
    }

    // A party box's own settings sit in This receiver, read from the game's loaded block and locked as the page is.
    public SpeakerSettingsModel getTune() {
        if (!partyBox) return null;
        PartyBoxBlockEntity box = game.partyBox(pos);
        if (box == null) return null;
        if (boxTune == null || boxTune.speaker() != box) {
            boxTune = new SpeakerSettingsModel(game, box, this::mayEdit, send);
            boxTune.host(host);
        }
        return boxTune;
    }

    // The Speakers tab with these speakers chosen, as their window's Open receiver asks.
    public void showSpeakers(List<PagePos> chosen) {
        tab("speakers");
        speakers.show(chosen);
    }

    @UiAction
    public void close() {
        if (closer != null) closer.run();
        else game.closeScreen();
    }

    public void closer(Runnable closer) { this.closer = closer; }

    // The page stays open out of reach, its controls waiting until the server says the receiver is in reach again.
    public boolean isInactive() {
        Object now = game.dimension();
        return away || now == null || !now.equals(dimension);
    }

    @UiAction
    public void popOut() { if (!popped && Popouts.popOut(this)) game.closeScreen(); }

    // The server's line about this receiver shows over whatever is open in this page's window, a dialog included.
    public void notice(ReceiverNoticeS2CPacket packet) {
        if (!pos.equals(PageGame.page(packet.receiverPos()))) return;
        String text = PlayerMessage.decoded(packet.text()).getString();
        String kind = switch (packet.severity()) {
            case REFUSED -> "refused";
            case INFO -> "info";
            case WARNING -> "warn";
        };
        if (packet.answers() != 0) marks.answered(packet.answers(), packet.severity());
        results.answered();
        long undo = packet.undo();
        if (undo != 0 && mayEdit()) {
            host.toasts().offer(text, kind, game.text("gui.soundstage.page.toast.undo"), () -> undo(undo));
        } else {
            host.toasts().show(text, kind);
        }
        if (view != null) view.refresh();
    }

    // "/" from any tab: the Now tab shows first, then its add bar takes the focus.
    void focusAddBar() {
        if (!"now".equals(tab)) tab("now");
        if (view != null) view.focus(ReceiverKeys.ADD_BAR);
    }

    private void undo(long token) {
        if (mayEdit()) send.accept(new QueueOpC2SPacket(PageGame.block(pos), QueueOpC2SPacket.Action.UNDO, token, 0));
    }

    private BrowsePage librarySession() {
        if (librarySession != null) return librarySession;
        librarySession = BrowsePage.load(game, pos, marks, (browser, bind) -> {
            library = browser;
            libraryBind = bind;
            if (view == null) return;
            bind.accept(view);
            view.refresh();
        });
        librarySession.showing(results::entries);
        return librarySession;
    }

    public void attached(Shown view) {
        this.view = view;
        view.map("node-map", speakers.getMap());
        view.paint("spectrum", spectrum);
        view.paint("visualizer-tiles", tiles);
        if (dec != null) dec.attached(view);
        if (libraryBind != null) libraryBind.accept(view);
    }

    public String getFolderProblem() { return librarySession == null ? "" : librarySession.folderProblem(); }
    public String getFolderHint() { return librarySession == null ? "" : librarySession.folderHint(); }

    // Whether this player may change the receiver: answered, in reach, and its lock as the server last sent it.
    public boolean mayEdit() {
        if (!answered || isInactive()) return false;
        return LockRule.mayControl(locked, told.controls().owner(), game.self(), game.operator());
    }

    private void control(Action action, String text) {
        send.accept(new SpeakerControlC2SPacket(PageGame.block(pos), action, text, 0));
    }

    private void queueOp(QueueOpC2SPacket.Action action, int index, int target) {
        if (mayEdit() && index >= 0 && index < queue.size()) {
            send.accept(new QueueOpC2SPacket(PageGame.block(pos), action, queue.get(index).id(), target));
        }
    }

    private static int excursionPercent() {
        return Math.max(25, Math.min(400, Math.round(SoundstageAppearance.get().driverExcursionGain() * 100f)));
    }

    private boolean loaded() { return !title.isBlank(); }
    private boolean live() { return loaded() && duration <= 0; }

    private long positionMillis() {
        long at = position + (state == PlayState.PLAYING ? System.currentTimeMillis() - syncedAt : 0);
        return held.shown(duration > 0 ? Math.min(at, duration) : at);
    }

    private AudioChoice.Offer rowsFor;
    private Object rowsIn;
    private List<PageWorld.Choice> rows = List.of();

    // Made again only when the server's offer or the game's language changes: the page reads it every poll.
    private List<PageWorld.Choice> audioRows() {
        Object language = game.language();
        if (rowsFor == offer && rowsIn == language && !rows.isEmpty()) return rows;
        List<PageWorld.Choice> out = new ArrayList<>();
        String named = offer == null || !offer.shown() || offer.defaultLabel() == null ? null
                : game.decoded(offer.defaultLabel());
        out.add(new PageWorld.Choice(AudioChoice.DEFAULT, named == null
                ? game.text("gui.soundstage.player.audio_track.default")
                : game.text("gui.soundstage.player.audio_track.default_named", named)));
        if (offer != null && offer.shown()) {
            for (AudioChoice.Option option : offer.options()) {
                PageWorld.Choice.add(out, option.key(), game.decoded(option.label()));
            }
            if (offer.missingLanguage() != null) {
                PageWorld.Choice.add(out, offer.selected(),
                        game.text("gui.soundstage.player.audio_track.missing", game.decoded(offer.missingLanguage())));
            }
        }
        rowsFor = offer;
        rowsIn = language;
        rows = StableList.frozen(out);
        return rows;
    }

    public final class ReceiverPart implements SettingRows.Target {
        // Held while the slider is dragged, like the volume, and written to the player's settings on release.
        private final Synced<Integer> excursion = Synced.of(ReceiverModel::excursionPercent, v -> v,
                v -> SoundstageAppearance.get().setDriverExcursionGain(v / 100f));
        private final Synced<Integer> meterAcross = Synced.of(() -> SoundstageAppearance.get().meterOffsetX(), v -> v,
                v -> SoundstageAppearance.get().setMeterOffsetX(v));
        private final Synced<Integer> meterDown = Synced.of(() -> SoundstageAppearance.get().meterOffsetY(), v -> v,
                v -> SoundstageAppearance.get().setMeterOffsetY(v));

        public String getName() {
            return game.text(titleKey);
        }

        public boolean isPartyBox() { return partyBox; }

        public boolean isLocked() { return locked; }

        public boolean isEditable() { return mayEdit(); }

        // The lock alone keeps this player out: not while the first answer is awaited, nor out of reach.
        public boolean isLockedOut() { return answered && !isInactive() && !mayEdit(); }

        public boolean isOperator() { return game.operator(); }

        public boolean isLevelling() { return levelling; }

        public boolean isCanLock() {
            return answered && !isInactive() && told.controls().mayToggleLock(game.self(), game.operator());
        }

        public boolean isSmoothMotion() { return SoundstageAppearance.get().smoothUnshownMotion(); }

        public Synced<Integer> getExcursion() { return excursion; }

        public boolean isStationPage() { return SoundstageAppearance.get().stationPage(); }

        public boolean isStationMatchArtwork() { return SoundstageAppearance.get().stationMatchArtwork(); }

        public boolean isTrackChangeToast() { return SoundstageAppearance.get().trackChangeToast(); }

        public boolean isTrackChangeToastArtwork() { return SoundstageAppearance.get().trackChangeToastArtwork(); }

        // The name a featured station's DJs see with this player's votes, or a note that the first vote asks.
        public String getVoteName() {
            String name = VoteRequest.name(SoundstageAppearance.get().stationVoteName());
            return name.isEmpty() ? game.text("gui.soundstage.page.settings.vote_name_unset") : name;
        }

        public boolean isLevelMeter() { return SoundstageAppearance.get().levelMeter(); }

        public List<MeterSpot> getMeterSpots() {
            MeterPlace now = SoundstageAppearance.get().meterPlace();
            List<MeterSpot> spots = new ArrayList<>(MeterPlace.values().length);
            for (MeterPlace p : MeterPlace.values()) {
                spots.add(new MeterSpot(p.name(),
                        game.text("gui.soundstage.page.settings.meter_spot." + p.name().toLowerCase(Locale.ROOT)),
                        p == now));
            }
            return spots;
        }

        public Synced<Integer> getMeterAcross() { return meterAcross; }

        public Synced<Integer> getMeterDown() { return meterDown; }

        public String getLockHint() {
            return game.text(!isCanLock() ? "gui.soundstage.receiver.lock_hint_other"
                    : told.controls().owns(game.self()) ? "gui.soundstage.receiver.lock_hint_owner"
                    : "gui.soundstage.receiver.lock_hint_operator");
        }

        public boolean isShareAvailable() { return Addons.receiverShare() != null; }

        // The share add-on's own name for its row, in the player's language.
        public String getShareTitle() {
            ReceiverShare share = Addons.receiverShare();
            return share == null ? "" : game.text(Addons.shareTitle(share));
        }

        public String getDecoder() {
            return game.decoderName(pos);
        }

        public boolean isSetupNeeded() { return game.needsSetup(pos); }

        @UiAction
        public void levelling(boolean on) {
            if (on == levelling || !mayEdit()) return;
            levelling = on;
            control(Action.TOGGLE_LEVELLING, "");
        }

        @UiAction
        public void smoothMotion(boolean on) {
            if (on != isSmoothMotion()) SoundstageAppearance.get().setSmoothUnshownMotion(on);
        }

        @UiAction
        public void levelMeter(boolean on) {
            if (on != isLevelMeter()) SoundstageAppearance.get().setLevelMeter(on);
        }

        @UiAction
        public void meterPlace(String key) {
            for (MeterPlace p : MeterPlace.values()) {
                if (p.name().equals(key)
                        && p != SoundstageAppearance.get().meterPlace()) SoundstageAppearance.get().setMeterPlace(p);
            }
        }

        @UiAction
        public void stationPage(boolean on) {
            if (on != isStationPage()) SoundstageAppearance.get().setStationPage(on);
        }

        @UiAction
        public void stationMatchArtwork(boolean on) {
            if (on != isStationMatchArtwork()) SoundstageAppearance.get().setStationMatchArtwork(on);
        }

        @UiAction
        public void trackChangeToast(boolean on) {
            if (on != isTrackChangeToast()) SoundstageAppearance.get().setTrackChangeToast(on);
        }

        @UiAction
        public void trackChangeToastArtwork(boolean on) {
            if (on != isTrackChangeToastArtwork()) SoundstageAppearance.get().setTrackChangeToastArtwork(on);
        }

        // The station's own name sheet, over this page.
        @UiAction
        public void changeVoteName() {
            StationSettingsModel sheet = game.stationNameSheet(host);
            if (sheet != null) PageHost.present(host, game.text("gui.soundstage.hive.name.label"), "hive365/name.html",
                    sheet, null);
        }

        @UiAction
        public void lock(boolean on) {
            if (on == isLocked() || !isCanLock()) return;
            locked = on;
            control(Action.TOGGLE_LOCK, "");
        }

        @UiAction
        public void openShare() {
            ReceiverShare share = Addons.receiverShare();
            if (share == null) return;
            ReceiverKey receiver = new ReceiverKey(dimensionId, pos.x(), pos.y(), pos.z());
            Addons.openShare(share, receiver, ArmaWeaveScreens.receiverPage(pos));
        }

        @UiAction
        public void openDecoders() { tab("decoders"); }

        @UiAction
        public void openCaptionStyle() { you.captionStyle(); }

    }

    public final class PlayerPart {
        @Getter
        private String provider = "ytsearch:";
        @Getter
        @Setter(onMethod_ = @UiWritable)
        private String draft = "";
        private long clearArmedAt;
        private Typed typed;
        private String typedDraft;
        private String typedProvider;
        private Object typedLanguage;

        public Track getCurrent() {
            if (!loaded()) return new Track("", "", null, 0, false, "");
            return new Track(PageGame.title(title), PageGame.artist(artist), game.artwork(thumbnail),
                    (int) Math.max(0, duration / 1000),
                    live(), live() ? game.text(LIVE) : TrackTime.format(duration, duration));
        }

        public boolean isLoaded() { return loaded(); }
        public boolean isPlaying() { return playing; }
        public boolean isShuffle() { return shuffle; }
        public String getLoop() { return loopMode == 1 ? "track" : loopMode == 2 ? "queue" : "off"; }

        public Live<Double> getPosition() {
            return () -> seekPreview != null ? seekPreview : positionMillis() / 1000.0;
        }

        public Live<String> getElapsed() {
            return () -> {
                long at = seekPreview != null ? (long) (seekPreview * 1000) : positionMillis();
                return !loaded() ? "" : live() ? TrackTime.format(at) : TrackTime.format(at, duration);
            };
        }

        public Synced<Integer> getVolume() { return volumeSynced; }
        public List<PageWorld.Choice> getAudioTracks() { return audioRows(); }

        // The chosen track's key, which the page's options carry; empty when no offered row sets it.
        public String getAudioTrack() {
            String selected = offer == null ? AudioChoice.DEFAULT : offer.selected();
            return PageText.offers(audioRows(), selected) ? selected : "";
        }

        public String getAudioTrackLabel() {
            return PageText.labelOf(audioRows(), offer == null ? AudioChoice.DEFAULT : offer.selected());
        }

        // Made once per queue the server sends, so a tick's publish hands the page the same list.
        public List<Track> getQueue() {
            if (queueFor != queue) {
                queueFor = queue;
                queueShown = List.copyOf(queueTracks());
            }
            return queueShown;
        }

        private List<ReceiverView.QueueRow> queueFor;
        private List<Track> queueShown = List.of();

        private List<Track> queueTracks() {
            List<Track> tracks = new ArrayList<>();
            for (ReceiverView.QueueRow row : queue) {
                String by = PageGame.artist(row.artist());
                long length = row.durationMillis();
                tracks.add(new Track(PageGame.title(row.title()), by, null, (int) Math.max(0, length / 1000),
                        length <= 0, length <= 0 ? game.text(LIVE) : TrackTime.format(length, length)));
            }
            return tracks;
        }

        public List<Provider> getProviders() { return PROVIDERS; }

        // What Add will do with the text as typed, in the same terms add() sends it.
        public String getResolved() {
            return typed().resolved();
        }

        // What Add does with the text as typed: search, list a playlist's tracks, or queue it.
        public String getAddLabel() {
            return typed().label();
        }

        // The page reads the add bar's meaning on every publish; the patterns and the playlist check run only when the
        // text, the source or the language has changed.
        private Typed typed() {
            Object language = game.language();
            if (typed == null || !draft.equals(typedDraft) || !provider.equals(typedProvider)
                    || language != typedLanguage) {
                typedDraft = draft;
                typedProvider = provider;
                typedLanguage = language;
                typed = typed(draft.trim());
            }
            return typed;
        }

        private Typed typed(String text) {
            if (text.isEmpty()) return new Typed("", null, "", "gui.soundstage.player.add");
            String sent = sent(text);
            String listed = SearchResults.listed(sent);
            String label = listed == null ? "gui.soundstage.player.add"
                    : listed.equals(sent) ? "gui.soundstage.page.now.show_tracks" : "gui.soundstage.page.now.search";
            return new Typed(sent, listed, resolved(sent, listed), label);
        }

        private String resolved(String sent, String listed) {
            for (Provider entry : PROVIDERS) {
                if (sent.startsWith(entry.prefix())) {
                    return game.text("gui.soundstage.page.now.resolved_search", game.text(entry.label()),
                            sent.substring(entry.prefix().length()));
                }
            }
            if (sent.startsWith("media:")) {
                return game.text("gui.soundstage.page.now.resolved_media", sent.substring(6));
            }
            if (!sent.contains("://")) {
                return game.text("gui.soundstage.page.now.resolved_typed", sent);
            }
            String host;
            try {
                host = URI.create(sent).getHost();
            } catch (IllegalArgumentException e) {
                host = null;
            }
            return game.text(sent.equals(listed) ? "gui.soundstage.page.now.resolved_playlist"
                    : "gui.soundstage.page.now.resolved_link", host == null ? sent : host);
        }

        private Provider providerOf(String sent) {
            for (Provider entry : PROVIDERS) if (sent.startsWith(entry.prefix())) return entry;
            return null;
        }

        public boolean isClearArmed() {
            return clearArmedAt != 0 && System.nanoTime() - clearArmedAt < CLEAR_ARMED_NANOS;
        }

        public boolean isBrowseAvailable() { return browseAvailable; }
        private void control(Action action) { if (mayEdit()) ReceiverModel.this.control(action, ""); }

        @UiAction
        public void toggle() { control(Action.PLAY_PAUSE); }

        @UiAction
        public void next() { control(Action.SKIP); }

        @UiAction
        public void stop() { control(Action.STOP); }

        @UiAction
        public void shuffle() { control(Action.TOGGLE_SHUFFLE); }

        @UiAction
        public void loop() { control(Action.TOGGLE_LOOP); }

        @UiAction
        public void seekPreview(double seconds) { seekPreview = seconds; }

        @UiAction
        public void restart() { if (loaded()) seek(0); }

        @UiAction
        public void seek(double seconds) {
            seekPreview = null;
            if (!mayEdit() || live()) return;
            long millis = Math.max(0, (long) (seconds * 1000));
            send.accept(new SpeakerControlC2SPacket(PageGame.block(pos), Action.SEEK, "", 0, millis));
            held.seek(millis);
            seeksAsked = seeksSeen;
        }

        @UiAction
        public void commitVolume() { volumeSynced.commit(); }

        @UiAction
        public void audio(String key) {
            if (PageText.offers(audioRows(), key) && mayEdit()) ReceiverModel.this.control(Action.CHOOSE_AUDIO, key);
        }

        @UiAction
        public void provider(String prefix) {
            for (Provider entry : PROVIDERS) {
                if (!entry.prefix().equals(prefix)) continue;
                provider = prefix;
                recent.source(prefix);
            }
        }

        // This source's recent searches, offered while the add bar is empty.
        public List<String> getRecent() {
            return draft.isBlank() ? recent.of(provider) : List.of();
        }

        @UiAction
        public void searchRecent(String words) {
            if (!recent.of(provider).contains(words)) return;
            draft = words;
            add();
        }

        // A step back or on through the track, from where it is heard now.
        void seekBy(long millis) {
            if (!loaded() || live()) return;
            long to = Math.max(0, positionMillis() + millis);
            seek((duration > 0 ? Math.min(to, duration) : to) / 1000.0);
        }

        @UiAction
        public void browse() { tab("library"); }

        @UiAction
        public void add() {
            if (draft.isBlank() || !mayEdit()) return;
            Typed typed = typed();
            String sent = typed.sent();
            Provider source = providerOf(sent);
            if (results.find(sent, typed.listed(), source == null ? "" : game.text(source.label()))) {
                if (source != null) recent.searched(source.prefix(), sent.substring(source.prefix().length()));
                return;
            }
            send.accept(new SpeakerControlC2SPacket(PageGame.block(pos), Action.QUEUE, sent,
                    SpeakerControlC2SPacket.PLACE_END));
            draft = "";
        }

        // A link goes as it is (a bare web address gets https://), text that names its own source such as
        // "scsearch:" goes as typed, and words are searched with the chosen provider.
        private String sent(String text) {
            if (text.contains("://")) return text;
            if (!text.contains(" ") && BARE_LINK.matcher(text).matches()) return "https://" + text;
            return PREFIXED.matcher(text).matches() ? text : provider + text;
        }

        @UiAction
        public void play(int index) { queueOp(QueueOpC2SPacket.Action.PLAY_NOW, index, 0); }

        @UiAction
        public void removeAt(int index) { queueOp(QueueOpC2SPacket.Action.REMOVE, index, 0); }

        @UiAction
        public void move(int from, int to) { if (from != to) queueOp(QueueOpC2SPacket.Action.MOVE, from, to); }

        @UiAction
        public void menu(int index) {
            if (mayEdit() && index >= 0 && index < queue.size()) {
                ReceiverView.QueueRow row = queue.get(index);
                PageMenus.open(view, "queue-menu.html",
                        new PageMenus.QueueMenu(this, row.id(), index, queue.size(), row.title()));
            }
        }

        // A menu names its track by id: the queue may move while it is open, and it still acts on that track.
        void queued(long id, QueueOpC2SPacket.Action action, IntUnaryOperator target) {
            for (int at = 0; at < queue.size(); at++) {
                if (queue.get(at).id() != id) continue;
                int to = target.applyAsInt(at);
                if (action != QueueOpC2SPacket.Action.MOVE || (to != at && to >= 0 && to < queue.size())) {
                    queueOp(action, at, to);
                }
                return;
            }
        }

        @UiAction
        public void clear() {
            if (!mayEdit() || queue.isEmpty()) return;
            boolean armed = isClearArmed();
            clearArmedAt = armed ? 0 : System.nanoTime();
            if (armed) send.accept(new QueueOpC2SPacket(PageGame.block(pos), QueueOpC2SPacket.Action.CLEAR, 0L, 0));
        }
    }

    @Override
    public String toString() { return "ReceiverModel" + pos; }
}
