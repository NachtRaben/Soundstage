package com.nachtraben.soundstage.api;

import com.nachtraben.soundstage.api.receiver.ReceiverKey;

/**
 * The Share button on a receiver's page, on a player's game: registered with {@link Registrar#receiverShare} on the
 * client side, by one add-on at most. An add-on implements it; methods added within 1.x are default methods. Every
 * method is called on the game's render thread and must answer at once.
 */
public interface ReceiverShare {
    /**
     * The button's words: a language key the player's game translates, or words shown as written; blank for
     * Soundstage's own.
     */
    String title();

    /** Whether the button shows now. */
    boolean available();

    /**
     * The button was pressed on the receiver's page.
     *
     * @param receiver the receiver whose page it is, in the player's own dimension
     * @param over     that page, for the add-on to open its own page over; null when the button was pressed elsewhere
     */
    void open(ReceiverKey receiver, ReceiverPage over);
}
