package com.nachtraben.soundstage.network;

public final class PacketText {

    private PacketText() {}

    // Never through the middle of a character that takes two chars.
    public static String clip(String text, int max) {
        if (text == null) return "";
        if (text.length() <= max) return text;
        int end = Character.isHighSurrogate(text.charAt(max - 1)) ? max - 1 : max;
        return text.substring(0, end);
    }

    // An address cut short is another address: one that does not fit is not sent at all.
    public static String address(String url, int max) {
        return url == null || url.length() > max ? "" : url;
    }
}
