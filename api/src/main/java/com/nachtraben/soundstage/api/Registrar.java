package com.nachtraben.soundstage.api;

import com.nachtraben.soundstage.api.receiver.ActionGate;
import com.nachtraben.soundstage.api.receiver.AddonCommand;
import com.nachtraben.soundstage.api.receiver.ListenerMute;
import com.nachtraben.soundstage.api.receiver.ReceiverListener;
import com.nachtraben.soundstage.api.receiver.Receivers;
import com.nachtraben.soundstage.api.receiver.StartGate;

import java.nio.file.Path;

/**
 * Where an add-on registers its parts, handed to {@link SoundstageAddon#register} once for each side. Soundstage
 * implements this interface; an add-on calls it and never implements it, not even in its tests, since methods may be
 * added within 1.x.
 *
 * <p>Register during {@code register}; parts registered later are not guaranteed to be seen. A null part is ignored.
 * Each method says the side it is for. Settings, receiver listeners, gates, mutes and commands registered on the
 * client side do nothing, and the log says so.
 */
public interface Registrar {
    /** A tab in the receiver's Library (server side). */
    void library(LibraryProvider provider);

    /** Turns identifiers with the resolver's prefix into something Soundstage plays (server side). */
    void resolver(MediaResolver resolver);

    /** A scene the receiver's displays may show (client side). */
    void visualizer(VisualizerFactory factory);

    /**
     * The game's {@code config} folder, which every mod shares: name your files after your add-on. Any thread. For
     * state that belongs to one world, use {@link Receivers#worldDir()} instead.
     */
    Path configDir();

    /** Plays a player's own sound through a receiver (server side; {@link LiveAudio#UNAVAILABLE} elsewhere). */
    default LiveAudio liveAudio() {
        return LiveAudio.UNAVAILABLE;
    }

    /** The Share button on a receiver's page (client side); one add-on at most. */
    default void receiverShare(ReceiverShare share) {
    }

    /** A group of lines on the Server settings page (server side); an add-on may add up to 8 groups. */
    default void settings(SettingsProvider provider) {
    }

    /**
     * Every loaded receiver, to read and control (server side; {@link Receivers#UNAVAILABLE} on the client side). The
     * handle may be kept and used for as long as the game runs; between servers it reaches no receiver.
     */
    default Receivers receivers() {
        return Receivers.UNAVAILABLE;
    }

    /** Hears every receiver's events, and the server starting and stopping (server side). */
    default void receiverListener(ReceiverListener listener) {
    }

    /** Asked before any track starts on any receiver (server side). */
    default void startGate(StartGate gate) {
    }

    /** Asked whether a player may do something to a receiver (server side). */
    default void actionGate(ActionGate gate) {
    }

    /** Leaves players out of receivers' hearers (server side). */
    default void listenerMute(ListenerMute mute) {
    }

    /** A subcommand under {@code /soundstage} (server side). */
    default void command(AddonCommand command) {
    }
}
