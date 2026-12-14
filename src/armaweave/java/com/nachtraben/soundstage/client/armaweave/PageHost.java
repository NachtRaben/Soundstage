package com.nachtraben.soundstage.client.armaweave;

import dev.armadeus.armaweave.embed.AppPage;

// Where a page opened from another page goes: the game's screen, or the pop-out window the action came from.
public interface PageHost {
    PageHost GAME = new PageHost() {
        @Override
        public boolean popped() { return false; }

        @Override
        public Shown push(String title, String page, Object model, Runnable closed) { return null; }

        @Override
        public void leave(Runnable inGame) { if (inGame != null) inGame.run(); }

        @Override
        public PageToasts toasts() { return ArmaWeaveScreens.toasts(); }
    };

    boolean popped();

    Shown push(String title, String page, Object model, Runnable closed);

    // A page already made, such as an add-on's from its own jar; null where this host shows no page over another.
    default Shown push(String title, AppPage page, Object model, Runnable closed) {
        return null;
    }

    void leave(Runnable inGame);

    // Leaves that page only while it is still the one this host shows.
    default void leaveShown(Shown shown) {
    }

    // The messages of the window this host shows pages in, drawn over whatever is open there.
    PageToasts toasts();

    // Shows the page and answers it as shown, or null when it couldn't be shown.
    static Shown present(PageHost host, String title, String page, Object model, Runnable closed) {
        if (host.popped()) return host.push(title, page, model, closed);
        if (!ArmaWeaveScreens.show(title, page, model, closed)) return null;
        return ArmaWeaveScreens.shown();
    }
}
