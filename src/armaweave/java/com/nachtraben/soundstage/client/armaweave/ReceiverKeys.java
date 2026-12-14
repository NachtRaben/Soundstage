package com.nachtraben.soundstage.client.armaweave;

// The receiver page's keys, decided in this one place. ArmaLib hands them over only when no control of the page
// used them and no layer that Escape closes is open, so Escape stays the dialog's.
public final class ReceiverKeys {
    public static final long SEEK_MILLIS = 10_000;
    public static final String ADD_BAR = "add-input";
    public static final String SETTINGS_FIND = "settings-find";

    private ReceiverKeys() {}

    // key is a key's name, or for "/" the character typed, whichever key typed it. True when it was a shortcut.
    public static boolean press(ReceiverModel model, String key, boolean modified, boolean repeat) {
        if (modified || key == null) return false;
        ReceiverModel.PlayerPart player = model.getPlayer();
        switch (key) {
            case " " -> {
                // Held down, Space would play and pause on every repeat.
                if (!repeat) player.toggle();
            }
            case "ArrowLeft" -> player.seekBy(-SEEK_MILLIS);
            case "ArrowRight" -> player.seekBy(SEEK_MILLIS);
            case "/" -> {
                if (model.isSettingsMode()) {
                    model.focusSettingsSearch();
                } else {
                    if (!model.mayEdit()) return false;
                    model.focusAddBar();
                }
            }
            case "Enter" -> {
                if (!"library".equals(model.getTab()) || model.getLibrary() == null) return false;
                int selected = model.getLibrary().getSelectedIndex();
                if (selected < 0) return false;
                if (!repeat) model.getLibrary().activate(selected);
            }
            default -> {
                return false;
            }
        }
        return true;
    }
}
