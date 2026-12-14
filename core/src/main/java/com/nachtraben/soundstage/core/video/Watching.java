package com.nachtraben.soundstage.core.video;

// What a client says of a receiver's pictures: looking at a display, looked away lately and holding what still comes
// so a quick return needs nothing from the server, or not watching at all. The order is the wire format.
public enum Watching {
    STOPPED,
    KEPT,
    VIEWING;

    // Whether the server sends this player the pictures.
    public boolean sent() {
        return this != STOPPED;
    }
}
