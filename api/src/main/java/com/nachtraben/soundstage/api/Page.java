package com.nachtraben.soundstage.api;

import java.util.List;

/**
 * One page of a library's folder or search, answered to a {@link BrowseRequest}. Made by an add-on.
 *
 * @param entries the entries, at most the request's {@link BrowseRequest#limit()}; more are left out
 * @param total   how many entries the whole folder or search has, or {@link #UNKNOWN_TOTAL}
 * @param title   the folder's title, shown as written; "" for none
 */
public record Page(List<Entry> entries, int total, String title) {
    public static final int UNKNOWN_TOTAL = -1;
}
