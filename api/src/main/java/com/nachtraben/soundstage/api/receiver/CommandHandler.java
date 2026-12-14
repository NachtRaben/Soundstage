package com.nachtraben.soundstage.api.receiver;

/**
 * Runs an {@link AddonCommand} on the server thread. An exception is caught, logged, and told to the sender as a
 * failure.
 */
@FunctionalInterface
public interface CommandHandler {
    void run(CommandContext context);
}
