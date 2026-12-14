package com.nachtraben.soundstage.api;

import java.util.Map;

/**
 * A copy a {@link ShapedSource} opened: where Soundstage reads it, and what the source needs to know it again when it
 * is reported on or closed.
 *
 * @param url     the HLS playlist, over http or https; another address closes the stream as failed
 * @param headers sent with every request for the playlist and its parts; null for none
 * @param session the source's own name for this copy, such as the library server's play session; Soundstage only
 *                hands it back
 */
public record ShapedStream(String url, Map<String, String> headers, String session) {
}
