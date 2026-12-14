package com.nachtraben.soundstage.core;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

// The line operators and the log get when YouTube itself seems to have changed. English only, like the console.
public final class YoutubeUpdateNotice {

    public static final String ADDRESS = "https://armadeus.net/soundstage/";
    public static final String TEXT = "YouTube changes often, and Soundstage can stop playing it until an update. "
            + "Server owners: check " + ADDRESS + " for the Soundstage YouTube Update, a quick fix between releases.";
    public static final String SIGN_IN_TEXT = "YouTube asked the server to sign in. Sign it in with "
            + "/soundstage oauth vr; if YouTube still refuses, check " + ADDRESS
            + " for the Soundstage YouTube Update.";

    private static final String SOURCE = "youtube";

    private final Set<UUID> told = new HashSet<>();
    private boolean logged;
    private String latest;

    // Only what the same words give a player as "cannot be played right now" or "asking to sign in": never a private,
    // removed, age-limited or region-blocked video, and never a bad link.
    public static boolean looksLikeYoutubeChange(String source, String raw) {
        if (!SOURCE.equals(source) || raw == null || raw.isBlank()) return false;
        String key = LoadFailureMessage.forPlayer(source, raw).key();
        return key.equals(LoadFailureMessage.SOURCE_FAILING) || key.equals(LoadFailureMessage.SIGN_IN);
    }

    // A sign-in YouTube asked for is named first, since signing in fixes it more often than an update.
    public static String text(String source, String raw) {
        return LoadFailureMessage.SIGN_IN.equals(LoadFailureMessage.forPlayer(source, raw).key()) ? SIGN_IN_TEXT : TEXT;
    }

    // The first qualifying failure of this start is logged once; `text` is that failure's line.
    public synchronized boolean takeLog(String text) {
        latest = text;
        if (logged) return false;
        logged = true;
        return true;
    }

    // An operator who joins after a failure no one was online to see is told the latest one's line once, unless they
    // saw it live; null when they are not told.
    public synchronized String takeOnJoin(UUID operator) {
        return latest != null && told.add(operator) ? latest : null;
    }

    public synchronized boolean takeOperator(UUID operator) {
        return told.add(operator);
    }
}
