package com.nachtraben.soundstage.api.receiver;

/**
 * Asked before any track starts on any receiver: a player's pick, the queue moving on, a restore after loading, a
 * station, a share or a broadcast. Registered with {@code Registrar.startGate}; every gate is asked and the first
 * refusal wins.
 *
 * <ul>
 *   <li>A refused start changes nothing a player chose: a track picked is not added, a queued track stays queued, and
 *       Skip or Play now leaves the current track playing. The asking player reads the reason.</li>
 *   <li>When the queue moves on by itself, a refused track is passed over (left out of the queue) and the next is
 *       asked; after three refusals in a row the receiver stops with the rest of its queue kept. Whoever has the
 *       receiver's page open reads the reason (with nobody there, the player who last started a track on it).</li>
 *   <li>A receiver restored after loading comes back stopped, its track first in the queue at its place.</li>
 * </ul>
 *
 * <p>Called on the thread making the decision, the server thread or one of Soundstage's playback threads, often
 * while a receiver's own lock is held: answer at once from what the add-on already knows, never block, and never call
 * {@link Receiver} from here. An exception counts as allow and is logged.
 *
 * <pre>{@code
 * registrar.startGate(request -> off ? Verdict.refuse("Receivers are turned off on this server") : Verdict.allow());
 * }</pre>
 */
@FunctionalInterface
public interface StartGate {
    Verdict check(StartRequest request);
}
