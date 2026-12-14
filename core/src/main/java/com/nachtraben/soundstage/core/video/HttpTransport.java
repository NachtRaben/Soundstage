package com.nachtraben.soundstage.core.video;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// One HTTP exchange over one of Soundstage's screened clients, which screens every address it connects to.
// The caller decides what is asked, and what an answer may be.
public interface HttpTransport {

    Answer send(Request request) throws IOException;

    // True for a client that follows redirects itself: the reader then sends it no source's own headers at all.
    default boolean followsRedirects() {
        return false;
    }

    // body is null for a request without one, and contentType then too.
    record Request(URI url, String method, Map<String, String> headers, byte[] body, String contentType) {
        public Request {
            headers = Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        }
    }

    interface Answer extends AutoCloseable {
        int status();

        // The first value of a header, by a name in any case; null when the answer has none.
        String header(String name);

        // The body's stated length, or -1.
        long length();

        // Never null: an answer without a body reads as empty.
        InputStream body() throws IOException;

        // Hops a client that follows redirects itself took to reach this answer, in order.
        default List<URI> followed() {
            return List.of();
        }

        // Reads a body of at most maxBytes to its end before closing, so its connection serves the next request.
        void release(int maxBytes);

        @Override
        void close();
    }
}
