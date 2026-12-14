package com.nachtraben.soundstage.core;

// Where a see-through part lies against a glass shell. Blended parts are drawn layer by layer across block entities
// and grouped by render type within one, so a block entity puts parts whose order shows in different layers.
public enum BlendLayer {
    UNDER,
    SHELL,
    OVER
}
