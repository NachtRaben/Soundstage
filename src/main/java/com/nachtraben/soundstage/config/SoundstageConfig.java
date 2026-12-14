package com.nachtraben.soundstage.config;

import com.nachtraben.soundstage.core.UrlPolicy;

import java.util.List;
import java.util.function.Predicate;

public final class SoundstageConfig {

    private SoundstageConfig() {}

    private static final SoundstageSettings DEFAULTS = new SoundstageSettings() {};

    private static volatile SoundstageSettings settings = DEFAULTS;

    public static void install(SoundstageSettings platformSettings) {
        settings = platformSettings == null ? DEFAULTS : platformSettings;
    }

    public static SoundstageSettings get() {
        return settings;
    }

    // The lists as last read, with the web-link switch; a new snapshot whenever either changes, never a lock.
    private record Links(List<? extends String> allow, List<? extends String> deny, boolean http, UrlPolicy policy) {}

    private static volatile Links links = new Links(null, null, false, UrlPolicy.of(List.of(), List.of()));

    private static Links links() {
        Links now = links;
        List<? extends String> allow = settings.urlAllowPatterns();
        List<? extends String> deny = settings.urlDenyPatterns();
        boolean http = settings.enableHttp();
        if (allow != now.allow() || deny != now.deny() || http != now.http()) {
            UrlPolicy policy = allow == now.allow() && deny == now.deny() ? now.policy() : UrlPolicy.of(allow, deny);
            now = new Links(allow, deny, http, policy);
            links = now;
        }
        return now;
    }

    public static boolean isUrlAllowed(String url, Predicate<String> resolverClaims) {
        return links().policy().allows(url, resolverClaims);
    }

    public static Object linkPolicy() {
        return links();
    }
}
