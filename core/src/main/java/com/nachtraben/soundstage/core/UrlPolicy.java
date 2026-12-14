package com.nachtraben.soundstage.core;

import dev.armadeus.armalib.core.ui.PublicAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public final class UrlPolicy {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private final boolean allowListed;
    private final List<Pattern> allow;
    private final List<Pattern> deny;

    private UrlPolicy(boolean allowListed, List<Pattern> allow, List<Pattern> deny) {
        this.allowListed = allowListed;
        this.allow = allow;
        this.deny = deny;
    }

    public static UrlPolicy of(List<? extends String> allowPatterns, List<? extends String> denyPatterns) {
        List<Pattern> allow = compile("urlAllowPatterns", allowPatterns);
        boolean allowListed = allowPatterns != null && !allowPatterns.isEmpty();
        if (allowListed && allow.isEmpty()) {
            LOGGER.warn("None of the urlAllowPatterns could be read, so no address is allowed until they are fixed");
        }
        return new UrlPolicy(allowListed, allow, compile("urlDenyPatterns", denyPatterns));
    }

    private static List<Pattern> compile(String setting, List<? extends String> raw) {
        if (raw == null || raw.isEmpty()) return List.of();
        List<Pattern> compiled = new ArrayList<>(raw.size());
        for (String s : raw) {
            if (!isValidPattern(s)) {
                LOGGER.warn("Ignoring an entry of {} that is not a valid pattern: {}", setting, s);
                continue;
            }
            if (!ascii(s)) {
                LOGGER.warn("Ignoring an entry of {} that no address can match: {}. {}", setting, s, NOT_ASCII);
                continue;
            }
            compiled.add(Pattern.compile(s, Pattern.CASE_INSENSITIVE));
        }
        return List.copyOf(compiled);
    }

    // An identifier a registered library resolver claims names a library the server set up, not a link to screen.
    public boolean allows(String identifier, Predicate<String> resolverClaims) {
        return identifier != null && resolverClaims.test(identifier) || allows(identifier);
    }

    // The lists judge the address the server would fetch (Link), in ASCII alone: an international name is matched
    // in its xn-- form, since a look-alike letter could match another name's ASCII under Unicode case rules.
    public boolean allows(String url) {
        if (url == null || url.isBlank()) return false;
        String form = Link.canonical(url);
        if (form == null) return false;
        // A site's root is one address with or without its "/", so an entry written either way matches it.
        String bare = root(form) ? form.substring(0, form.length() - 1) : null;
        List<Pattern> listed = allowListed ? allow : deny;
        boolean matched = matches(listed, form) || bare != null && matches(listed, bare);
        return allowListed == matched;
    }

    private static boolean root(String form) {
        int authority = form.indexOf("://");
        return authority > 0 && form.indexOf('/', authority + 3) == form.length() - 1;
    }

    private static boolean matches(List<Pattern> patterns, String address) {
        for (Pattern p : patterns) {
            if (p.matcher(address).matches()) return true;
        }
        return false;
    }

    // Why an entry with characters beyond ASCII matches nothing, and how to write it.
    public static final String NOT_ASCII = "Addresses are matched in ASCII: write an international host name in its "
            + "xn-- form and other characters in a path as %-escaped UTF-8, such as %C3%BC for ü";

    public static boolean ascii(String entry) {
        for (int i = 0; i < entry.length(); i++) {
            if (entry.charAt(i) > 127) return false;
        }
        return true;
    }

    public static boolean isValidPattern(Object value) {
        if (!(value instanceof String s) || s.isBlank()) return false;
        try {
            Pattern.compile(s, Pattern.CASE_INSENSITIVE);
            return true;
        } catch (PatternSyntaxException e) {
            return false;
        }
    }

    // ArmaLib's one rule, which the artwork fetch shares: an address carrying an IPv4 one is judged by that one.
    public static boolean isPubliclyRoutable(InetAddress address) {
        return PublicAddress.isPubliclyRoutable(address);
    }
}
