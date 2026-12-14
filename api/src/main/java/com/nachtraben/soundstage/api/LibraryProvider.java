package com.nachtraben.soundstage.api;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * A tab in the receiver's Library. Every method but {@link #browse} is read on the server thread and must answer at
 * once, from memory: no network or disk work. An exception from any of them counts as no answer. The tab questions
 * ({@link #title(Requester)}, {@link #enabled}, {@link #iconUrl}, {@link #description(Requester)},
 * {@link #status(Requester)}, {@link #searchesWholeLibrary}) are asked each time a player opens a receiver's Browse
 * tab.
 *
 * <p>Soundstage calls the methods that take a {@link Requester}: the player the Library tab is shown to. Their
 * {@link Requester#language()} lets a library word its name, description and status in that player's language, from
 * its own translations, since the player's game may not have the add-on. Each of those methods calls the one without a
 * {@link Requester} unless the library overrides it, so a library that words them in one language implements only
 * those. Methods added within 1.x are default methods.
 *
 * <p>An entry the library lists is queued as {@code <add-on id>:<library id>:<entry id>}, so the add-on's resolver
 * for that prefix ({@link MediaResolver}) is what turns it into something to play.
 */
public interface LibraryProvider {
    /** The library's id within its add-on: 1 to 32 of a-z, 0-9 and _; read once, when it is registered. */
    String id();

    /**
     * The tab's name, at most 64 characters; blank shows the library's key. A language key the player's game knows is
     * shown translated, and anything else as written.
     */
    String title();

    /**
     * The tab's name for one player, as {@link #title()} is.
     *
     * @param viewer the player the Library tab is shown to
     */
    default String title(Requester viewer) {
        return title();
    }

    /** Whether the tab is shown at all, for instance once the library has somewhere to read from. */
    boolean enabled();

    /**
     * One page of a folder or a search. Called on Soundstage's add-on threads with a 10 second timeout; a library that
     * fetches starts that work on its own threads and returns the future at once. Soundstage cancels the future when it
     * no longer wants the answer (the page closed, a newer request from the same player, or the timeout). A null
     * future, a null page or an exception is a page that failed.
     */
    CompletableFuture<Page> browse(BrowseRequest request);

    /** An image for the tab, fetched by the server as row artwork is; blank for none. */
    default String iconUrl() {
        return "";
    }

    /** A line or two about the library, at most {@link Entry#MAX_DESCRIPTION} characters; blank for none. */
    default String description() {
        return "";
    }

    /**
     * A line or two about the library for one player, as {@link #description()} is.
     *
     * @param viewer the player the Library tab is shown to
     */
    default String description(Requester viewer) {
        return description();
    }

    /**
     * The host whoever runs the server configured for this library, such as a media server on the home network;
     * blank for none. Artwork from that host is fetched even when it is on a private network, which other fetches
     * refuse.
     */
    default String ownerConfiguredHost() {
        return "";
    }

    /**
     * Whether the library's search ignores the folder the player is in and looks through all of it, as a media
     * server's search does. The Library tab then says so beside the results, instead of offering a search of the
     * folder.
     */
    default boolean searchesWholeLibrary() {
        return false;
    }

    /**
     * Read on the server thread. A {@link LibraryStatus.State#MISCONFIGURED} answer lists the library to operators
     * only, so a library that needs setting up can tell them what to do without showing players an empty tab.
     */
    default LibraryStatus status() {
        return LibraryStatus.OK;
    }

    /**
     * The library's status for one player, as {@link #status()} is. Only its message may follow the player's language:
     * the state is the same for every player, since it decides who is shown the tab.
     *
     * @param viewer the player the Library tab is shown to, who sees the message only when they are an operator
     */
    default LibraryStatus status(Requester viewer) {
        return status();
    }

    /**
     * Headers to fetch one row's artwork with, such as the library server's token; asked once for each row, on the
     * server thread. Sent only to the artwork's own address.
     */
    default Map<String, String> artworkHeaders(String url) {
        return Map.of();
    }

    /** The body to fetch one row's artwork with, sent as a POST; asked with {@link #artworkHeaders}. */
    default RequestBody artworkBody(String url) {
        return RequestBody.NONE;
    }
}
