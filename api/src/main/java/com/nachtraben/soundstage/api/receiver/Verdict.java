package com.nachtraben.soundstage.api.receiver;

import java.util.Objects;

/**
 * A gate's answer: allow, or refuse with a reason the players involved read. The reason is shown as it is written, in
 * every player's language alike, so write it plainly; at most {@link #MAX_REASON} characters are shown.
 *
 * <pre>{@code
 * return live ? Verdict.refuse("Music is paused while the stream is live") : Verdict.allow();
 * }</pre>
 */
public final class Verdict {
    public static final int MAX_REASON = 200;

    private static final Verdict ALLOW = new Verdict(true, "");

    private final boolean allowed;
    private final String reason;

    private Verdict(boolean allowed, String reason) {
        this.allowed = allowed;
        this.reason = reason;
    }

    public static Verdict allow() {
        return ALLOW;
    }

    /** A refusal; a blank reason is shown as Soundstage's own "not allowed" line. */
    public static Verdict refuse(String reason) {
        return new Verdict(false, Objects.requireNonNullElse(reason, "").strip());
    }

    public boolean allowed() {
        return allowed;
    }

    /** The refusal's reason, or "" for an allow or a refusal given none. */
    public String reason() {
        return reason;
    }

    @Override
    public String toString() {
        return allowed ? "allow" : "refuse(" + reason + ")";
    }
}
