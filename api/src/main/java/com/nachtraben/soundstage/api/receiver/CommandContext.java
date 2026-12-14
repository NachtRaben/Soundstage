package com.nachtraben.soundstage.api.receiver;

import java.util.List;
import java.util.UUID;

/**
 * One run of an {@link AddonCommand}: what was typed after its name and who typed it. Soundstage implements this
 * interface; an add-on calls it and never implements it, not even in its tests, since methods may be added within
 * 1.x. Server thread only, during {@link CommandHandler#run}; {@link #reply(String)}
 * may also be called later from any thread, and the line is carried to the server thread.
 */
public interface CommandContext {
    /** The words after the command's name, split on spaces; empty when there were none. */
    List<String> args();

    /** The player who ran it, or null for the server console, a command block or a function. */
    UUID player();

    /** The sender's name as the server shows it. */
    String senderName();

    /** A line to the sender, as written (at most 1,000 characters are shown). */
    void reply(String text);
}
