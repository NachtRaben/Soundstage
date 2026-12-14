package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.network.ReceiverNoticeS2CPacket;
import com.nachtraben.soundstage.network.ReceiverViewS2CPacket;
import dev.armadeus.armalib.ui.weave.SurfacePopout;
import dev.armadeus.armaweave.embed.AppPage;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class Popouts {
    private static final List<Popped> OPEN = new ArrayList<>();
    // After a failed open, the next try waits this long, so a one-off failure does not end pop-outs for the session.
    private static final long RETRY_NANOS = 30_000_000_000L;
    private static long brokenAt = -RETRY_NANOS;

    private Popouts() {}

    // A page opened from the window's receiver page shows over it as a dialog, as it does in game.
    private static final class Popped implements PageHost {
        final SurfacePopout window;
        final ReceiverModel model;
        final ArmaWeaveScreens.Layers layers;

        Popped(SurfacePopout window, ReceiverModel model) {
            this.window = window;
            this.model = model;
            this.layers = new ArmaWeaveScreens.Layers(() -> window.isOpen() ? window.view() : null,
                    new PageToasts(() -> window.isOpen() ? window.view() : null));
            window.onLayerClosed(layers::layerClosed);
        }

        @Override
        public boolean popped() { return true; }

        @Override
        public Shown push(String title, String page, Object pageModel, Runnable closed) {
            if (!window.isOpen()) return null;
            return layers.push(title, page, pageModel, closed);
        }

        @Override
        public Shown push(String title, AppPage page, Object pageModel, Runnable closed) {
            if (!window.isOpen()) return null;
            return layers.push(title, page, pageModel, closed);
        }

        // The window has no game screen to return to: leaving only closes the page over the receiver.
        @Override
        public void leave(Runnable inGame) { layers.leave(null); }

        @Override
        public void leaveShown(Shown shown) { layers.leaveShown(shown); }

        @Override
        public PageToasts toasts() { return layers.toasts(); }
    }

    public static boolean isOpenFor(PagePos pos) { return find(pos) != null; }

    private static Popped find(PagePos receiver) {
        for (Popped popped : OPEN) if (popped.model.pos().equals(receiver) && popped.window.isOpen()) return popped;
        return null;
    }

    // Where the pages opened for a receiver go while its pop-out is open; null when it has none.
    static PageHost hostFor(PagePos receiver) { return find(receiver); }

    // The page model of a receiver's open pop-out, or null.
    static ReceiverModel modelFor(PagePos receiver) {
        Popped popped = find(receiver);
        return popped == null ? null : popped.model;
    }

    // Brings a receiver's pop-out forward; false when it has none.
    static boolean raise(PagePos receiver) {
        Popped popped = find(receiver);
        if (popped == null) return false;
        popped.window.raise();
        return true;
    }

    // One pop-out at most: asked again, the open one comes forward, switched to the receiver it was asked for.
    public static boolean popOut(ReceiverModel source) {
        if (System.nanoTime() - brokenAt < RETRY_NANOS) return false;
        for (Popped popped : List.copyOf(OPEN)) {
            if (!popped.window.isOpen()) continue;
            if (popped.model.pos().equals(source.pos())) {
                popped.window.raise();
                return true;
            }
            OPEN.remove(popped);
            popped.layers.finishLayer();
            popped.model.closed();
            ReceiverModel model = inWindow(source);
            popped.window.replace(title(model), "receiver.html", model);
            attach(popped.window, model);
            return true;
        }
        ReceiverModel model = inWindow(source);
        SurfacePopout window;
        try {
            SurfacePopout.appId("soundstage");
            window = SurfacePopout.open(title(model), ArmaWeaveScreens.resources(), "receiver.html", model, "icon.png");
        } catch (Throwable t) {
            brokenAt = System.nanoTime();
            LoggerFactory.getLogger("Soundstage").warn("The receiver could not open in its own window", t);
            return false;
        }
        if (window == null) return false;
        attach(window, model);
        return true;
    }

    private static ReceiverModel inWindow(ReceiverModel source) {
        return new ReceiverModel(PageGame.GAME, source.pos(), source.partyBox(), true, PageGame.GAME::send,
                RecentSearches.GAME);
    }

    private static String title(ReceiverModel model) {
        return PageGame.GAME.text("gui.soundstage.page.popout.title", model.getReceiver().getName());
    }

    private static void attach(SurfacePopout window, ReceiverModel model) {
        Popped popped = new Popped(window, model);
        PageShortcuts shortcuts = new PageShortcuts(model);
        window.onKeys(shortcuts).onUnusedKey(shortcuts::unused);
        model.host(popped);
        model.closer(window::close);
        model.attached(new SurfaceShown(window.view(), 0, model));
        window.onClose(() -> {
            OPEN.remove(popped);
            popped.layers.finishLayer();
            model.closed();
        });
        OPEN.add(popped);
        model.opened();
    }

    // A row's picture fills the texture it was named with, so each window's page is told its pixels changed.
    static void picturesArrived(Set<String> art) {
        for (Popped popped : OPEN) {
            if (!popped.window.isOpen()) continue;
            for (String id : art) popped.window.surface().textureChanged(id);
        }
    }

    public static void view(ReceiverViewS2CPacket packet) {
        for (Popped popped : List.copyOf(OPEN)) popped.model.update(packet);
    }

    public static void notice(ReceiverNoticeS2CPacket packet) {
        for (Popped popped : List.copyOf(OPEN)) popped.model.notice(packet);
    }

    public static void tick() {
        if (OPEN.isEmpty()) return;
        if (PageGame.GAME.dimension() == null) {
            closeAll();
            return;
        }
        for (Popped popped : List.copyOf(OPEN)) {
            if (!popped.window.isOpen()) {
                OPEN.remove(popped);
                popped.layers.finishLayer();
                popped.model.closed();
                continue;
            }
            popped.model.tick(System.nanoTime());
            popped.layers.tick();
            popped.layers.toasts().tick();
        }
    }

    public static void closeAll() {
        if (OPEN.isEmpty()) return;
        for (Popped popped : List.copyOf(OPEN)) {
            if (popped.window.isOpen()) {
                try {
                    popped.window.close();
                    continue;
                } catch (RuntimeException | LinkageError ignored) {
                }
            }
            popped.layers.finishLayer();
            popped.model.closed();
        }
        OPEN.clear();
    }
}
