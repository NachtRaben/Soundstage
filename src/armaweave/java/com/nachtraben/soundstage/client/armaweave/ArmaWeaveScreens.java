package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.api.ReceiverPage;
import com.nachtraben.soundstage.block.PartyBoxBlockEntity;
import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.block.SpeakerEndpoint;
import com.nachtraben.soundstage.network.ReceiverNoticeS2CPacket;
import com.nachtraben.soundstage.network.ReceiverViewS2CPacket;
import dev.armadeus.armalib.ui.UiScreens;
import dev.armadeus.armalib.ui.surface.PageScreen;
import dev.armadeus.armalib.ui.surface.ModResources;
import dev.armadeus.armaweave.bind.Actions;
import dev.armadeus.armaweave.data.Open;
import dev.armadeus.armaweave.embed.AppPage;
import dev.armadeus.armaweave.embed.View;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

public final class ArmaWeaveScreens {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    // The pages' fonts load from this CDN on first use, as web pages do; the jar ships none.
    private static final String FONT_HOST = "cdn.jsdelivr.net";
    // Pages with buttons load from the mod's own jar only: no resource pack can change where a press goes.
    private static final ModResources RESOURCES = ModResources.ownJar(ArmaWeaveScreens.class, "assets/soundstage/ui")
            .fontsFrom(FONT_HOST);
    // Cards drawn in the world take no input, so resource packs may still restyle them.
    private static final ModResources CARDS = new ModResources(ArmaWeaveScreens.class, "assets/soundstage/ui",
            "soundstage").fontsFrom(FONT_HOST);

    private static PageScreen open;
    private static Object model;
    private static Runnable onClose;
    private static Layers layers;
    // A question or link screen over the open page, which returns to it: the page and its layers are kept meanwhile.
    private static Object asked;
    // The game screen's messages, over whichever of Soundstage's pages it shows.
    private static final PageToasts TOASTS = new PageToasts(() -> {
        PageScreen screen = current();
        return screen == null ? null : screen.view();
    });
    // What the open page's model hooks onto its surface; made again if the screen comes back with a new one.
    private static Consumer<Shown> attach;
    private static View attachedTo;

    // Pages opened over a receiver page, in game or in its own
    // window, open as a dialog layer; closing one returns to it.
    static final class Layers implements PageHost {
        private final Supplier<View> surfaces;
        private final PageToasts toasts;
        private SurfaceShown layer;
        private Runnable closed;

        Layers(Supplier<View> surfaces, PageToasts toasts) {
            this.surfaces = surfaces;
            this.toasts = toasts;
        }

        @Override
        public PageToasts toasts() { return toasts; }

        @Override
        public boolean popped() { return true; }

        @Override
        public Shown push(String title, String page, Object model, Runnable closed) {
            AppPage made;
            try {
                made = page(page, model);
            } catch (RuntimeException e) {
                LOGGER.warn("Could not open the {} page over the receiver", page, e);
                return null;
            }
            return push(title, made, model, closed);
        }

        @Override
        public Shown push(String title, AppPage page, Object model, Runnable closed) {
            View surface = surfaces.get();
            if (surface == null || surface.closed()) return null;
            if (layer != null) surface.closeLayer(layer.layer());
            finishLayer();
            try {
                int id = surface.openLayer(Open.modal(), page);
                layer = new SurfaceShown(surface, id, model);
                toasts.raise();
            } catch (Exception e) {
                LOGGER.warn("Could not open the page \"{}\" over the receiver", title, e);
                return null;
            }
            this.closed = closed;
            return layer;
        }

        @Override
        public void leave(Runnable inGame) {
            if (layer == null) {
                if (inGame != null) inGame.run();
                return;
            }
            View surface = surfaces.get();
            // The receiver's screen may have closed first, and a closed view takes no more calls.
            boolean open = !layer.surface().closed();
            if (open && (surface == null || surface == layer.surface())) layer.surface().closeLayer(layer.layer());
            finishLayer();
        }

        @Override
        public void leaveShown(Shown shown) {
            if (shown != null && shown == layer) leave(null);
        }

        // A layer closes on the page's own too: its close button, Escape, a click outside.
        void layerClosed(int id) {
            toasts.layerClosed(id);
            if (layer != null && layer.layer() == id) finishLayer();
        }

        void tick() {
            if (layer == null) return;
            if (surfaces.get() != layer.surface()) {
                finishLayer();
                return;
            }
            if (menuGone(layer.model())) {
                leave(null);
                return;
            }
            layer.refresh();
        }

        void finishLayer() {
            Runnable done = closed;
            layer = null;
            closed = null;
            if (done != null) done.run();
        }
    }

    private ArmaWeaveScreens() {}

    // A display's or speaker's menu closes once its block is gone, since all it shows is read from that block.
    static boolean menuGone(Object pageModel) {
        if (pageModel instanceof DisplayMenuModel display) return PageGame.gone(display.screen());
        return pageModel instanceof SpeakerSettingsModel speaker && PageGame.gone(speaker.speaker());
    }

    // While a receiver's pop-out is open every page asked for it opens there, and the window comes forward.
    private static boolean openNear(PagePos receiver, Function<PageHost, Boolean> open) {
        PageHost popout = receiver == null ? null : Popouts.hostFor(receiver);
        if (popout == null) return open.apply(PageHost.GAME);
        if (!open.apply(popout)) return false;
        Popouts.raise(receiver);
        return true;
    }

    public static boolean openSpeaker(SpeakerEndpoint speaker) {
        return openNear(speaker instanceof PartyBoxBlockEntity ? PageGame.GAME.posOf(speaker)
                        : PageGame.GAME.receiverOf(speaker),
                host -> openSpeaker(host, speaker));
    }

    public static boolean openSpeaker(PageHost host, SpeakerEndpoint speaker) {
        return openSpeaker(host, new SpeakerSettingsModel(PageGame.GAME, speaker));
    }

    public static boolean openSpeaker(PageHost host, SpeakerSettingsModel model) {
        model.host(host);
        return PageHost.present(host, model.getTitle(), "speaker.html", model, null) != null;
    }

    public static boolean openSeveral(PageHost host, SeveralSpeakersModel model) {
        model.host(host);
        return PageHost.present(host, model.getTitle(), "speaker.html", model, null) != null;
    }

    public static boolean openDisplay(ScreenBlockEntity screen) {
        return openNear(PageGame.GAME.receiverOf(screen), host -> openDisplay(host, screen));
    }

    public static boolean openDisplay(PageHost host, ScreenBlockEntity screen) {
        DisplayMenuModel model = new DisplayMenuModel(PageGame.GAME, screen);
        model.setHost(host);
        Shown shown = PageHost.present(host, PageGame.GAME.text("gui.soundstage.display"), "display.html", model,
                model::closed);
        if (shown == null) return false;
        attach(shown, model::attached);
        return true;
    }

    // display is the display whose menu opened the page, which shows the sample caption while it is open; may be null.
    public static boolean openCaptionStyle(PageHost host, PagePos display, Runnable back) {
        CaptionStyleModel model = new CaptionStyleModel(PageGame.GAME, display, back);
        model.setHost(host);
        Shown shown = PageHost.present(host, PageGame.GAME.text("gui.soundstage.caption.title"), "caption.html", model,
                model::closed);
        if (shown == null) {
            model.closed();
            return false;
        }
        attach(shown, model::attached);
        return true;
    }

    public static boolean openOAuth(String address, String code) {
        return show(PageGame.GAME.text("gui.soundstage.oauth.title"), "oauth.html",
                new OAuthModel(PageGame.GAME, address, code), null);
    }

    public static boolean openReceiver(PagePos pos, boolean partyBox) {
        return Popouts.raise(pos) || openReceiver(new ReceiverModel(PageGame.GAME, pos, partyBox));
    }

    public static boolean openReceiver(ReceiverModel model) {
        if (!show(model.getReceiver().getName(), "receiver.html", model, model::closed)) return false;
        // Another mod may have replaced or refused the screen; the next tick then lets the page go.
        Shown shown = shown();
        if (shown == null) return false;
        attach(shown, model::attached);
        PageScreen screen = open;
        layers = new Layers(screen::view, TOASTS);
        screen.onLayerClosed(layers::layerClosed);
        PageShortcuts shortcuts = new PageShortcuts(model);
        screen.onKeys(shortcuts).onUnusedKey(shortcuts::unused);
        model.host(layers);
        model.opened();
        return true;
    }

    // A receiver's page on one of its tabs: its pop-out when one is open, else the game's page, opened if need be.
    public static boolean openReceiverTab(PagePos pos, String tab) {
        ReceiverModel page = receiverModel(pos);
        if (page != null) page.tab(tab);
        return page != null;
    }

    // A linked speaker's receiver page on Speakers with these speakers chosen; a party box, or a speaker with no
    // receiver, opens the page it opens from the block.
    public static boolean showSpeakers(List<SpeakerEndpoint> speakers) {
        SpeakerEndpoint first = speakers.get(0);
        PagePos receiver = PageGame.GAME.receiverOf(first);
        if (first instanceof PartyBoxBlockEntity || receiver == null) return openFor(first);
        ReceiverModel page = receiverModel(receiver);
        if (page == null) return false;
        page.showSpeakers(speakers.stream().map(PageGame.GAME::posOf).toList());
        return true;
    }

    private static ReceiverModel receiverModel(PagePos pos) {
        ReceiverModel popped = Popouts.modelFor(pos);
        if (popped != null) {
            Popouts.raise(pos);
            return popped;
        }
        if (!showsReceiver(pos) && !openReceiver(new ReceiverModel(PageGame.GAME, pos,
                PageGame.GAME.partyBox(pos) != null))) {
            return null;
        }
        return currentModel() instanceof ReceiverModel shown ? shown : null;
    }

    public static boolean openFor(SpeakerEndpoint speaker) {
        boolean partyBox = speaker instanceof PartyBoxBlockEntity;
        PagePos receiver = PageGame.GAME.receiverOf(speaker);
        return openReceiver(partyBox || receiver == null ? PageGame.GAME.posOf(speaker) : receiver, partyBox);
    }

    public static boolean showsReceiver(PagePos pos) {
        return currentModel() instanceof ReceiverModel receiver && receiver.pos().equals(pos);
    }

    // An add-on's page over a receiver's page. closed runs when the page goes, however it goes; leave closes only that
    // page, while it is still shown.
    public static ReceiverPage receiverPage(PagePos receiver) {
        return new ReceiverPage() {
            @Override
            @SuppressWarnings("deprecation")
            public ReceiverPage.Shown present(String title, String page, Object model, Runnable closed) {
                return over(receiver, host -> host.push(title, page, model, closed));
            }

            @Override
            public ReceiverPage.Shown present(String title, Class<?> owner, String page, Object model,
                                              Runnable closed) {
                AppPage made = addonPage(owner, page, model);
                return made == null ? null : over(receiver, host -> host.push(title, made, model, closed));
            }
        };
    }

    // In the receiver's pop-out, which comes forward, else over its page in game; null when neither shows it.
    private static ReceiverPage.Shown over(PagePos receiver, Function<PageHost, Shown> push) {
        PageHost host = Popouts.hostFor(receiver);
        boolean popout = host != null;
        if (host == null && layers != null && showsReceiver(receiver)) host = layers;
        if (host == null) return null;
        Shown shown = push.apply(host);
        if (shown == null) return null;
        if (popout) Popouts.raise(receiver);
        PageHost shownBy = host;
        return new ReceiverPage.Shown() {
            @Override
            public void refresh() {
                shown.refresh();
            }

            @Override
            public void leave() {
                shownBy.leaveShown(shown);
            }
        };
    }

    // One of the mod's own pages, its buttons bound to the model's actions.
    static AppPage page(String page, Object model) {
        return AppPage.of(RESOURCES.address(page), model).withActions(new Actions().from(model));
    }

    // An add-on's page, read from its own jar each time so no resource pack can change it. Its relative stylesheets
    // and icons are this mod's, so it can take the look of the page under it. Null, and logged, when it can't be read.
    static AppPage addonPage(Class<?> owner, String path, Object model) {
        String name = path == null ? "" : path.startsWith("/") ? path.substring(1) : path;
        int slash = name.lastIndexOf('/');
        if (slash <= 0 || !name.endsWith(".html") || name.contains("..")) {
            LOGGER.warn("An add-on asked for a page that is not an .html file in a folder of its jar: {}", path);
            return null;
        }
        String file = name.substring(slash + 1);
        try {
            String html = ModResources.ownJar(owner, name.substring(0, slash)).read(file);
            return AppPage.markup(RESOURCES.address(file), html, model).withActions(new Actions().from(model));
        } catch (Exception e) {
            LOGGER.warn("Could not read the add-on page {}", name, e);
            return null;
        }
    }

    public static PageToasts toasts() { return TOASTS; }

    public static ModResources resources() { return RESOURCES; }
    public static ModResources cards() { return CARDS; }
    public static Object currentModel() { return current() == null ? null : model; }

    public static PageScreen current() {
        return open != null && UiScreens.current() == open ? open : null;
    }

    // The open screen's page as its model reaches it, or null when none is open.
    static Shown shown() {
        PageScreen screen = current();
        View surface = screen == null ? null : screen.view();
        return surface == null ? null : new SurfaceShown(surface, 0, model);
    }

    // Hooks a page's model onto where it shows; a game screen's hooks are made again on the surface it comes back with.
    private static void attach(Shown shown, Consumer<Shown> hooks) {
        hooks.accept(shown);
        if (!(shown instanceof SurfaceShown s) || s.layer() != 0) return;
        attach = hooks;
        attachedTo = s.surface();
    }

    public static void view(ReceiverViewS2CPacket packet) {
        if (currentModel() instanceof ReceiverModel receiver) receiver.update(packet);
        Popouts.view(packet);
    }

    public static void notice(ReceiverNoticeS2CPacket packet) {
        if (currentModel() instanceof ReceiverModel receiver) receiver.notice(packet);
        Popouts.notice(packet);
    }

    static void ask(Runnable shows) {
        boolean page = current() != null;
        shows.run();
        keepUnder(page ? UiScreens.current() : null);
    }

    private static void keepUnder(Object shown) {
        asked = shown == open ? null : shown;
    }

    public static boolean show(String title, String page, Object model, Runnable closed) {
        return show(title, RESOURCES, page, model, closed);
    }

    // A page from other resources, whose own icons folder answers the page's icon names.
    public static boolean show(String title, ModResources resources, String page, Object model, Runnable closed) {
        try {
            PageScreen screen = PageScreen.open(title, resources, page, model);
            screen.onLayerClosed(TOASTS::layerClosed);
            finish();
            UiScreens.show(screen);
            open = screen;
            ArmaWeaveScreens.model = model;
            onClose = closed;
            return true;
        } catch (Throwable t) {
            LOGGER.warn("Could not open the {} page", page, t);
            return false;
        }
    }

    private static void finish() {
        Layers host = layers;
        layers = null;
        attach = null;
        attachedTo = null;
        if (host != null) host.finishLayer();
        Runnable closed = onClose;
        open = null;
        model = null;
        onClose = null;
        asked = null;
        if (closed != null) closed.run();
    }

    public static void tick() {
        ReceiverPrep.tick();
        Popouts.tick();
        // Row and chip pictures arrive whichever window shows them, so this runs with no screen open too.
        Set<String> art = BrowsePage.tickArt();
        if (!art.isEmpty()) Popouts.picturesArrived(art);
        Set<String> cards = PageGame.GAME.drawnCards();
        if (!cards.isEmpty()) Popouts.picturesArrived(cards);
        TOASTS.tick();
        if (open == null) return;
        PageScreen screen = current();
        if (screen == null) {
            if (asked == null || UiScreens.current() != asked) finish();
            return;
        }
        asked = null;
        if (model instanceof ReceiverModel receiver) receiver.tick(System.nanoTime());
        if (menuGone(model)) {
            PageGame.GAME.closeScreen();
            return;
        }
        View surface = screen.view();
        if (surface != null && surface.closed()) surface = null;
        if (attach != null && surface != null && surface != attachedTo) {
            attachedTo = surface;
            attach.accept(new SurfaceShown(surface, 0, model));
        }
        if (layers != null) layers.tick();
        if (!art.isEmpty() && surface != null) {
            // A row's picture fills the texture it was named with, so the page is told its pixels changed.
            for (String id : art) surface.surface().textureChanged(id);
            surface.publish(model);
        }
        if (surface != null) for (String id : cards) surface.surface().textureChanged(id);
    }
}
