package com.nachtraben.soundstage.client;

import com.nachtraben.soundstage.audio.LiveInputTrack;
import com.nachtraben.soundstage.audio.media.AddonSourceManager;
import com.nachtraben.soundstage.audio.media.MediaFolderSourceManager;
import net.minecraft.network.chat.Component;

// A track's words as the server sends them, with the one the mod itself writes put in the player's language.
public final class ClientTrackText {
    private ClientTrackText() {
    }

    // A share or library item with no title of its own is sent with Soundstage's fixed one; it is shown translated.
    public static String title(String title) {
        if (LiveInputTrack.DEFAULT_TITLE.equals(title)) {
            return Component.translatable("soundstage.track.live_audio").getString();
        }
        if (AddonSourceManager.LIBRARY_ITEM.equals(title)) {
            return Component.translatable("soundstage.track.library_item").getString();
        }
        return title;
    }

    // The media folder's tracks carry a fixed author in what is saved and sent; it is shown translated.
    public static String artist(String artist) {
        if (MediaFolderSourceManager.AUTHOR.equals(artist)) {
            return Component.translatable("soundstage.artist.media_folder").getString();
        }
        return artist;
    }
}
