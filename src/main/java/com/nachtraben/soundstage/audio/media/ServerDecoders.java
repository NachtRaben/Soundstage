package com.nachtraben.soundstage.audio.media;

import dev.armadeus.armalib.media.MediaRuntime;
import dev.armadeus.armaweave.media.MediaException;
import dev.armadeus.armaweave.media.codec.Decoders;
import dev.armadeus.armaweave.media.settings.Scope;

// The server's decoders for its copies, its films' sound and its operators' list; the list itself is ArmaLib's.
final class ServerDecoders {
    private ServerDecoders() {
    }

    static Decoders of(MediaRuntime host) throws MediaException {
        return host.serverDecoders();
    }

    // Whether the server's choice leaves a decoder on: the
    // operators' switch on a dedicated server, every one in a game.
    static boolean on(MediaRuntime host, boolean hostSwitch) {
        return host.scope() != Scope.SERVER || hostSwitch;
    }
}
