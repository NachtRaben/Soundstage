package com.nachtraben.soundstage.api.receiver;

/**
 * Asked whether a player may do something to a receiver, after Soundstage's own rules (reach and the receiver's lock)
 * and the server's permission nodes ({@code soundstage.receiver.add}, {@code .control}, {@code .lock}, {@code .link})
 * have allowed it. Registered with {@code Registrar.actionGate}; every gate is asked and the first refusal wins. The
 * player reads the reason where they would read that the receiver is locked.
 *
 * <p>Called on the server thread, for every action a player's game sends, sometimes many times a second: answer at
 * once from what the add-on already knows, and never block. An exception counts as allow and is logged. Allow any
 * {@link Action} you do not know.
 *
 * <pre>{@code
 * registrar.actionGate(request -> request.action() == Action.ADD && banned.contains(request.player())
 *         ? Verdict.refuse("You can't add music here") : Verdict.allow());
 * }</pre>
 */
@FunctionalInterface
public interface ActionGate {
    Verdict check(ActionRequest request);
}
