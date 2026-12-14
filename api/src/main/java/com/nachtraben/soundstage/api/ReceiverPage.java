package com.nachtraben.soundstage.api;

/**
 * The receiver page an add-on's own page opens over, in the game or in the receiver's own window, handed to
 * {@link ReceiverShare#open}. Soundstage implements this interface; an add-on calls it and never implements it, not
 * even in its tests, since methods may be added within 1.x. Call it on the game's render thread.
 */
public interface ReceiverPage {
    /**
     * Shows one of Soundstage's own pages over the receiver's, drawn from the given model. Soundstage's pages, their
     * names and what they read and call are its own and may change in any release, so none is offered to add-ons.
     *
     * @param title  the page's title, shown as written
     * @param page   the page's file name
     * @param model  the object the page reads and calls
     * @param closed run once when the page goes, however it goes
     * @return the page shown, or null when the receiver's page is no longer showing
     * @deprecated an add-on shows its own page with {@link #present(String, Class, String, Object, Runnable)}
     */
    @Deprecated
    Shown present(String title, String page, Object model, Runnable closed);

    /**
     * Shows the add-on's own page over the receiver's, drawn from the add-on's model. The page is markup in the
     * add-on's jar, read from that jar each time it is shown and never from a resource pack, so no pack can change
     * what its buttons do. It is an ArmaWeave page, as Soundstage's own are: it reads the model's properties through
     * their getters ({@code {level}} reads {@code getLevel()} or {@code isLevel()}) and calls its public methods
     * marked {@code @dev.armadeus.armaweave.bind.UiAction}.
     *
     * <p>The page's relative references, such as a stylesheet named {@code theme.css}, and its {@code icon:}
     * pictures are Soundstage's own, so it can take the look of the page it opens over. Their names and classes are
     * Soundstage's and may change, so a page that must keep its look carries its own {@code <style>}. Its
     * {@code {$t.key}} words are looked up in the player's game, which holds the add-on's language files.
     *
     * @param title  the page's title, shown as written
     * @param from   a class in the add-on's jar
     * @param page   the page's path in that jar, such as {@code assets/<namespace>/ui/share.html}
     * @param model  the object the page reads and calls
     * @param closed run once when the page goes, however it goes; null for nothing
     * @return the page shown, or null when the receiver's page is no longer showing or the page could not be read,
     *         which the game's log then names
     */
    Shown present(String title, Class<?> from, String page, Object model, Runnable closed);

    /**
     * A page {@link #present} showed. Soundstage implements this interface; an add-on calls it and never implements
     * it, not even in its tests, since methods may be added within 1.x.
     */
    interface Shown {
        /** Draws the page again after its model changed. */
        void refresh();

        /** Closes this page, back to the receiver's; does nothing once it has gone. */
        void leave();
    }
}
