package com.nachtraben.soundstage.client.armaweave.browse;

import java.util.List;
import java.util.concurrent.CompletableFuture;

// A library a Browser can browse: folders and playable entries, with the text its provider chooses.
public interface MediaSource {
    // subtitle is whatever the provider puts under a title: an artist, a year, an episode code.
    record Entry(String id, boolean folder, String title, String subtitle, int seconds, boolean live, String art,
                 String description) {}

    record Page(String title, List<Entry> entries, int total) {}


    // How far a query reaches when given a folder: that folder and everything beneath it, or the whole source with
    // the folder ignored (as Plex's and Subsonic's search APIs do).
    enum SearchReach { FOLDER, SOURCE }

    String name();

    default SearchReach searchReach() {
        return SearchReach.FOLDER;
    }

    // What an operator should do about a library that needs setting up; empty for a library that works.
    default String notice() {
        return "";
    }

    // What the library holds, in the player's language, as its provider words it; empty for none.
    default String description() {
        return "";
    }

    // The library's own logo for its tab, as an image name, or null.
    default String icon() {
        return null;
    }

    // Completes once anything found after opening (such as the icon) is in place, so the page can redraw then.
    default CompletableFuture<?> ready() {
        return CompletableFuture.completedFuture(null);
    }

    // An empty path is the source's top level; a query searches beneath the path.
    CompletableFuture<Page> browse(String path, String query, int offset, int limit);

    // False for an entry that plays over the queue instead of joining it, as a station does.
    default boolean queues(Entry entry) {
        return true;
    }

    default int pageSize() {
        return 100;
    }
}
