package com.nachtraben.soundstage.api;

/** What a library {@link Entry} is. Constants may be added within 1.x; treat one you do not know as {@link #FOLDER}. */
public enum Kind {
    /** Opens to more entries: its {@link Entry#id()} is the next {@link BrowseRequest#path()}. */
    FOLDER,
    /** Plays: its {@link Entry#id()} is given to a resolver whose prefix it starts with, or played as a link. */
    PLAYABLE
}
