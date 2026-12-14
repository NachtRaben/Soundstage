package com.nachtraben.soundstage.core;

import java.util.Set;

public final class OAuthPrompt {

    // Only a typed command opens the screen: any server can put a disguised command link in chat.
    public static final long ASKED_WINDOW_NANOS = 60_000_000_000L;
    public static final int MAX_ADDRESS = 256;
    public static final int MAX_CODE = 64;
    public static final String COMMAND = "soundstage oauth";

    private static final Set<String> VERIFICATION_ADDRESSES =
            Set.of("https://www.google.com/device", "https://google.com/device");

    private boolean asked;
    private long askedAtNanos;

    public static boolean isVerificationAddress(String address) {
        return address != null && VERIFICATION_ADDRESSES.contains(address);
    }

    public static boolean isOAuthCommand(String command) {
        return command != null && command.strip().equals(COMMAND);
    }

    public synchronized void commandSent(String command, long nowNanos) {
        if (!isOAuthCommand(command)) return;
        asked(nowNanos);
    }

    // The player's own Sign in click in Server settings asks as a typed command does; no server message can click it.
    public synchronized void asked(long nowNanos) {
        asked = true;
        askedAtNanos = nowNanos;
    }

    public synchronized boolean take(long nowNanos) {
        if (!asked) return false;
        asked = false;
        return nowNanos - askedAtNanos <= ASKED_WINDOW_NANOS;
    }

    public synchronized void forget() {
        asked = false;
    }
}
