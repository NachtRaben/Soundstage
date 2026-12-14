package com.nachtraben.soundstage.core.hive365;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;

public final class HiveLocale {
    private HiveLocale() {
    }

    // The game names a language "de_de"; Java wants a language tag.
    public static Locale forGameLanguage(String code) {
        if (code == null || code.isEmpty()) return Locale.ENGLISH;
        Locale locale = Locale.forLanguageTag(code.replace('_', '-'));
        return locale.getLanguage().isEmpty() ? Locale.ENGLISH : locale;
    }

    public static String newsDate(long millis, ZoneId zone, Locale locale) {
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
                .format(Instant.ofEpochMilli(millis).atZone(zone));
    }
}
