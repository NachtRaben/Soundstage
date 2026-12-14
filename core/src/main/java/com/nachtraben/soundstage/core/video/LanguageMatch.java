package com.nachtraben.soundstage.core.video;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

public final class LanguageMatch {

    private static final Map<String, String> THREE_TO_TWO = new HashMap<>();

    static {
        for (String two : Locale.getISOLanguages()) {
            @SuppressWarnings("deprecation")
            Locale locale = new Locale(two);
            try {
                THREE_TO_TWO.put(locale.getISO3Language(), two);
            } catch (MissingResourceException ignored) {
            }
        }
        String[][] bibliographic = {
                {"ger", "de"}, {"fre", "fr"}, {"dut", "nl"}, {"chi", "zh"}, {"cze", "cs"}, {"gre", "el"},
                {"per", "fa"}, {"rum", "ro"}, {"slo", "sk"}, {"ice", "is"}, {"arm", "hy"}, {"baq", "eu"},
                {"geo", "ka"}, {"mac", "mk"}, {"may", "ms"}, {"alb", "sq"}, {"bur", "my"}, {"wel", "cy"},
                {"tib", "bo"}, {"mao", "mi"}, {"cmn", "zh"}};
        for (String[] pair : bibliographic) THREE_TO_TWO.putIfAbsent(pair[0], pair[1]);
    }

    static final Set<String> LATIN_AMERICA = Set.of("419", "ar", "bo", "cl", "co", "cr", "cu", "do", "ec", "gt",
            "hn", "mx", "ni", "pa", "pe", "pr", "py", "sv", "us", "uy", "ve");

    private static final String TRADITIONAL = "hant";
    private static final String SIMPLIFIED = "hans";

    // A game language that is a variant or dialect of another reads that one's subtitles.
    private record Variant(List<String> languages, String region, Set<String> near, String script) {
        Variant(List<String> languages) {
            this(languages, null, Set.of(), null);
        }
    }

    private static final Map<String, Variant> VARIANTS = Map.ofEntries(
            Map.entry("en_pt", new Variant(List.of("en"))),
            Map.entry("en_ud", new Variant(List.of("en"))),
            Map.entry("enws", new Variant(List.of("en"))),
            Map.entry("enp", new Variant(List.of("en"))),
            Map.entry("lol_us", new Variant(List.of("en"))),
            Map.entry("esan", new Variant(List.of("es"), "es", Set.of(), null)),
            Map.entry("nb_no", new Variant(List.of("nb", "no", "nn"))),
            Map.entry("no_no", new Variant(List.of("no", "nb", "nn"))),
            Map.entry("nn_no", new Variant(List.of("nn", "no", "nb"))),
            Map.entry("hn_no", new Variant(List.of("nn", "no", "nb"))),
            Map.entry("fil_ph", new Variant(List.of("fil", "tl"))),
            Map.entry("tl_ph", new Variant(List.of("tl", "fil"))),
            Map.entry("bar", new Variant(List.of("de"))),
            Map.entry("ksh", new Variant(List.of("de"))),
            Map.entry("nds_de", new Variant(List.of("de"))),
            Map.entry("sxu", new Variant(List.of("de"))),
            Map.entry("swg", new Variant(List.of("de"))),
            Map.entry("fra_de", new Variant(List.of("de"))),
            Map.entry("val_es", new Variant(List.of("ca"))),
            Map.entry("hal_ua", new Variant(List.of("uk"))),
            Map.entry("rpr", new Variant(List.of("ru"))),
            Map.entry("zlm_arab", new Variant(List.of("ms"))),
            Map.entry("brb", new Variant(List.of("nl"))),
            Map.entry("vro", new Variant(List.of("et"))),
            Map.entry("ovd", new Variant(List.of("sv"))),
            Map.entry("sr_cs", new Variant(List.of("sr"))),
            Map.entry("sr_sp", new Variant(List.of("sr"))),
            Map.entry("lzh", new Variant(List.of("zh"), null, Set.of(), TRADITIONAL)));

    private static final int NO_MATCH = Integer.MAX_VALUE;

    private LanguageMatch() {}

    public static String language(String tag) {
        String base = LanguageTag.base(tag);
        if (base == null || base.equals("und") || base.equals("mul") || base.equals("zxx")) return null;
        if (base.length() == 3) return THREE_TO_TWO.getOrDefault(base, base);
        return base;
    }

    public static String region(String tag) {
        if (tag == null) return null;
        String[] parts = LanguageTag.parts(tag);
        for (int i = 1; i < parts.length; i++) {
            String part = parts[i];
            if (part.length() == 2 || (part.length() == 3 && part.chars().allMatch(Character::isDigit))) {
                return part.toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    public static boolean sameLanguage(String a, String b) {
        String la = language(a);
        return la != null && la.equals(language(b));
    }

    // The subtitle track that suits a player's language best: their own region first, then a neighbour, then the
    // language with no region, then any other region of it.
    public static <T> Optional<T> best(String playerLanguage, List<T> candidates, Function<T, String> tagOf) {
        Variant wanted = preference(playerLanguage);
        if (wanted == null) return Optional.empty();
        T best = null;
        int bestRank = NO_MATCH;
        for (T candidate : candidates) {
            int rank = rank(wanted, tagOf.apply(candidate));
            if (rank < bestRank) {
                bestRank = rank;
                best = candidate;
            }
        }
        return Optional.ofNullable(best);
    }

    private static Variant preference(String code) {
        if (code == null || code.isBlank()) return null;
        String normal = code.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        Variant variant = VARIANTS.get(normal);
        if (variant != null) return variant;
        String language = language(normal);
        if (language == null) return null;
        String region = region(normal);
        if (language.equals("zh")) return new Variant(List.of("zh"), region, Set.of(), chineseScript(normal));
        Set<String> near = language.equals("es") && region != null && LATIN_AMERICA.contains(region)
                ? LATIN_AMERICA : Set.of();
        return new Variant(List.of(language), region, near, null);
    }

    private static int rank(Variant wanted, String tag) {
        int index = wanted.languages().indexOf(language(tag));
        if (index < 0) return NO_MATCH;
        // Traditional and Simplified Chinese are different writing; one is never offered for the other. A track that
        // names neither script nor region could be either, so it comes last rather than never.
        if (wanted.script() != null && !wanted.script().equals(chineseScript(tag))) {
            return chineseScript(tag) == null && LanguageTag.parts(tag).length == 1
                    ? wanted.languages().size() * 4 : NO_MATCH;
        }
        String region = region(tag);
        int tier;
        if (region != null && region.equals(wanted.region())) tier = 0;
        else if (region != null && wanted.near().contains(region)) tier = 1;
        else if (region == null) tier = 2;
        else tier = 3;
        return index * 4 + tier;
    }

    static String chineseScript(String tag) {
        if (tag == null) return null;
        String[] parts = LanguageTag.parts(tag.toLowerCase(Locale.ROOT));
        for (int i = 1; i < parts.length; i++) {
            if (parts[i].equals(TRADITIONAL) || parts[i].equals(SIMPLIFIED)) return parts[i];
        }
        String region = region(tag);
        if (region == null) return null;
        return switch (region) {
            case "tw", "hk", "mo" -> TRADITIONAL;
            case "cn", "sg", "my" -> SIMPLIFIED;
            default -> null;
        };
    }
}
