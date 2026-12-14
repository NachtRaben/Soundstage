package com.nachtraben.soundstage.api;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** Turns identifiers that start with {@link #prefix()} into something Soundstage plays. */
public interface MediaResolver {
    /**
     * The start of every identifier this resolver takes, such as {@code "multimedia:jellyfin:"}: 2 to 66 characters
     * ending in ':', with no '/', not starting with "http". Read once, when it is registered; a prefix that overlaps
     * one already registered (either starts the other) is refused, so one identifier reaches one resolver. A library's
     * entries are queued as {@code <add-on id>:<library id>:<entry id>}, which a resolver for that prefix takes.
     */
    String prefix();

    /**
     * Waited for on the audio loading thread when a player queues the item, and on the playback thread when it plays
     * again after a restart, with a 10 second timeout. An empty answer, a null or an exception means the item cannot
     * play. Start network work on the add-on's own threads and return the future at once.
     */
    CompletableFuture<Optional<Resolved>> resolve(String identifier, Requester requester);

    /**
     * Headers to fetch an item's artwork with, as {@link LibraryProvider#artworkHeaders} are. Asked on the thread that
     * loads the item, with no timeout, so it answers from memory.
     */
    default Map<String, String> artworkHeaders(String url) {
        return Map.of();
    }

    /** The body to fetch an item's artwork with, sent as a POST; asked with {@link #artworkHeaders}. */
    default RequestBody artworkBody(String url) {
        return RequestBody.NONE;
    }
}
