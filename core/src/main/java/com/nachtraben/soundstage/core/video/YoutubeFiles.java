package com.nachtraben.soundstage.core.video;

import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface;

import java.io.Closeable;
import java.io.IOException;
import java.net.URI;
import java.util.function.Supplier;

// A YouTube picture and sound fetched by the server's own screened client: one file each, as the media module reads
// them as two inputs with their own seeks.
public final class YoutubeFiles implements Closeable {

    private final WebFile video;
    private final WebFile audio;

    private YoutubeFiles(WebFile video, WebFile audio) {
        this.video = video;
        this.audio = audio;
    }

    public static YoutubeFiles open(Supplier<HttpInterface> client, YoutubeStreams.Streams streams, String name)
            throws IOException {
        WebFile video = streams.video() == null ? null : file(client, streams.video(), name);
        return new YoutubeFiles(video, file(client, streams.audio(), name));
    }

    private static WebFile file(Supplier<HttpInterface> client, URI url, String name) throws IOException {
        if (!YoutubeStreamUrls.isAcceptable(url)) throw new IOException("not a YouTube stream URL");
        return new WebFile((from, to) -> YoutubeFetch.open(client, url, from, to), name);
    }

    // Null when the streams carry no picture.
    public WebFile video() {
        return video;
    }

    public WebFile audio() {
        return audio;
    }

    @Override
    public void close() {
        if (video != null) video.close();
        audio.close();
    }
}
