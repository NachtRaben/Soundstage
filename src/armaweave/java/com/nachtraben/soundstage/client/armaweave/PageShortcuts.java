package com.nachtraben.soundstage.client.armaweave;

import dev.armadeus.armalib.ui.surface.PageKeys;
import dev.armadeus.armaweave.input.InputEvent;

// One window's keys on their way to a receiver page: Space, the arrows and Enter once the page left them unused,
// and "/" by the character typed, so it works on any keyboard layout.
public final class PageShortcuts implements PageKeys {
    private final ReceiverModel model;
    private boolean dropSpace;

    public PageShortcuts(ReceiverModel model) {
        this.model = model;
    }

    @Override
    public boolean take(InputEvent event) {
        if (!(event instanceof InputEvent.Text text)) return false;
        boolean drop = dropSpace && " ".equals(text.text());
        dropSpace = false;
        return drop || "/".equals(text.text()) && ReceiverKeys.press(model, "/", false, false);
    }

    // A key press no control of the page used.
    public void unused(InputEvent.Key key) {
        if (!key.down() || "/".equals(key.key())) return;
        boolean modified = (key.modifiers() & ~InputEvent.SHIFT) != 0;
        dropSpace = ReceiverKeys.press(model, key.key(), modified, key.repeat()) && " ".equals(key.key());
    }
}
