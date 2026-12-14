package com.nachtraben.soundstage.core;

import java.util.regex.Pattern;

// Text from outside put in a log or shown to an operator, with any address taken out.
public final class LogText {
    private static final Pattern URL_IN_TEXT = Pattern.compile("[A-Za-z][A-Za-z0-9+.-]*://\\S+");

    private LogText() {
    }

    public static String withoutUrls(String line) {
        return URL_IN_TEXT.matcher(line).replaceAll("<url>");
    }
}
