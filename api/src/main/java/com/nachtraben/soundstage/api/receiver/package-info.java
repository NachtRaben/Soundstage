/**
 * The receiver part of the add-on API, on the server side: finding receivers and controlling them, hearing what they
 * do, and having a say in what they may do.
 *
 * <ul>
 *   <li>{@link Receivers}, from {@code Registrar.receivers()}, finds loaded receivers by place or key, and
 *       {@link Selection} controls many at once; {@link Receiver} reads and controls one.</li>
 *   <li>{@link ReceiverListener} hears every receiver load, play and go, and the server start and stop.</li>
 *   <li>{@link StartGate} decides whether a track may start, {@link ActionGate} whether a player may act on a
 *       receiver, and {@link ListenerMute} who is left out of its sound and pictures.</li>
 *   <li>{@link AddonCommand} adds a subcommand under {@code /soundstage}.</li>
 * </ul>
 *
 * <p>Everything here runs on the server thread, but where a type says otherwise: the gates and mutes are asked on the
 * thread making the decision, and must answer at once. Events reach listeners at the end of the tick in which they
 * happened, in order. Controls act with the server's authority, past a receiver's lock and the server's limit on
 * receivers playing at once; a reason given to a control is shown to the players the receiver's sound reaches.
 */
package com.nachtraben.soundstage.api.receiver;
