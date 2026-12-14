package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.core.Link;
import com.nachtraben.soundstage.core.video.RangedReader;
import com.nachtraben.soundstage.core.video.ScreenedTransport.Reach;
import com.nachtraben.soundstage.core.video.WebMediaFetch;

import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

final class AddonWebSources {

    static final int MAX_HEADERS = 32;
    static final int MAX_HEADER_VALUE = 8192;
    private static final int MAX_SOURCES = 32;
    // A library answers a piece once its own conversion has made it.
    static final Duration READ_TIMEOUT = Duration.ofSeconds(15);
    private static final Pattern HEADER_NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]{1,128}");

    record Origin(String host, int port) {
        // The host and port its reads connect to (Link), which the trusted screen is then asked about.
        static Origin of(URI url) {
            Link link = url == null ? null : Link.parse(url.toString());
            return link == null ? null : new Origin(WebMediaFetch.host(link.host()), link.portNumber());
        }
    }

    private record Key(AddonFetch fetch, Origin origin, boolean trusted, boolean patient) {}

    private static final Map<Key, WebMediaSourceManager> SOURCES = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, WebMediaSourceManager> eldest) {
            return size() > MAX_SOURCES;
        }
    };

    private AddonWebSources() {}

    static WebMediaSourceManager forOrigin(URI url, AddonFetch fetch, boolean trusted) {
        return source(url, fetch, trusted, false);
    }

    // A library cuts an embedded subtitle out of its file before it answers, which can take longer than 3 s.
    static WebMediaSourceManager forLibraryFile(URI url, AddonFetch fetch) {
        return source(url, fetch, true, true);
    }

    // A library's shaped stream answers a piece only once its own conversion has made it, which can take longer than
    // the 3 s LavaPlayer waits for any other server.
    static WebMediaSourceManager forShapedStream(URI url, Map<String, String> headers) {
        return source(url, AddonFetch.headers(headers), true, true);
    }

    private static synchronized WebMediaSourceManager source(URI url, AddonFetch fetch, boolean trusted,
                                                             boolean patient) {
        Origin origin = Origin.of(url);
        AddonFetch clean = fetch == null ? AddonFetch.NONE : fetch;
        Key key = new Key(clean, origin, trusted, patient);
        WebMediaSourceManager source = SOURCES.get(key);
        if (source == null) {
            source = new WebMediaSourceManager(false, reach(origin, trusted, patient, clean.ask()), url, clean.ask());
            SOURCES.put(key, source);
        }
        return source;
    }

    static Map<String, String> clean(Map<String, String> headers) {
        Map<String, String> clean = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (headers == null) return Map.copyOf(clean);
        for (Map.Entry<String, String> header : headers.entrySet()) {
            if (clean.size() >= MAX_HEADERS) break;
            String name = header.getKey();
            String value = header.getValue();
            if (name == null || value == null || !HEADER_NAME.matcher(name).matches()) continue;
            if (value.length() > MAX_HEADER_VALUE || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0
                    || value.indexOf('\0') >= 0) {
                continue;
            }
            clean.put(name, value);
        }
        return Map.copyOf(clean);
    }

    // A trusted library's own host at any address, every other host public only; the add-on's client name, if any.
    static Reach reach(Origin origin, boolean trusted, boolean patient, RangedReader.Ask ask) {
        Reach reach = trusted && origin != null ? Reach.trusting(origin.host()) : Reach.publicOnly();
        if (patient) reach = reach.waiting(READ_TIMEOUT);
        for (Map.Entry<String, String> header : ask.headers().entrySet()) {
            if (header.getKey().equalsIgnoreCase("User-Agent")) return reach.named(header.getValue());
        }
        return reach;
    }
}
