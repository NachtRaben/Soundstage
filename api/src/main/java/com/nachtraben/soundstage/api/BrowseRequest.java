package com.nachtraben.soundstage.api;

/**
 * One page a player asks a {@link LibraryProvider} for. Soundstage makes these; an add-on reads them, and makes one
 * only in its own tests.
 *
 * @param path      the folder's {@link Entry#id()}, or "" for the library's top
 * @param query     the words searched for, at most {@link #MAX_QUERY} characters; "" when browsing
 * @param offset    the first entry wanted, from 0
 * @param limit     the most entries wanted, 1 to {@link #MAX_LIMIT}
 * @param requester who is asking
 */
public record BrowseRequest(String path, String query, int offset, int limit, Requester requester) {
    public static final int MAX_QUERY = 100;
    public static final int MAX_LIMIT = 100;
}
