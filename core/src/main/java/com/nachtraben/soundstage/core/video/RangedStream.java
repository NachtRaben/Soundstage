package com.nachtraben.soundstage.core.video;

import com.sedmelluq.discord.lavaplayer.tools.Units;
import com.sedmelluq.discord.lavaplayer.tools.io.SeekableInputStream;
import com.sedmelluq.discord.lavaplayer.track.info.AudioTrackInfoBuilder;
import com.sedmelluq.discord.lavaplayer.track.info.AudioTrackInfoProvider;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

// A file as LavaPlayer reads it: one open-ended range from the current place, opened again at the new place by a far
// seek, and once more when a connection drops during a read.
public final class RangedStream extends SeekableInputStream {

    private static final long MAX_SKIP_DISTANCE = 512L * 1024L;

    private final RangedReader reader;
    private WebMediaFetch.Body current;
    private InputStream content;
    private long position;
    // Decided once, from the first answer: live sound is picked up where the host is, a file only at its place.
    private Kind kind;

    private enum Kind {
        // Icecast's headers: asked for no part, picked up where the host is now.
        ICECAST,
        // No stated length: asked from its place, a part resumes there, a whole answer is taken as live.
        UNSIZED,
        // A stated length: read on to its place or refused, never resumed anywhere else.
        FILE
    }

    RangedStream(RangedReader reader) {
        super(Units.CONTENT_LENGTH_UNKNOWN, MAX_SKIP_DISTANCE);
        this.reader = reader;
    }

    // Opens the file at the current place unless it is open; a refused or failed answer throws as it came.
    public void open() throws IOException {
        connect();
    }

    public String header(String name) {
        return current == null ? null : current.header(name);
    }

    private void connect() throws IOException {
        if (current != null) return;
        // A whole-file answer comes positioned, or for a live stream as the host sends it now.
        WebMediaFetch.Body body = openAt(position);
        if (kind == null) kind = kind(body);
        if (contentLength == Units.CONTENT_LENGTH_UNKNOWN && body.total() >= 0) contentLength = body.total();
        content = new BufferedInputStream(body.stream());
        current = body;
    }

    // A server error is asked once more, as LavaPlayer's own stream does.
    private WebMediaFetch.Body openAt(long at) throws IOException {
        RangedReader.Whole whole = kind == null || kind == Kind.FILE
                ? RangedReader.Whole.POSITION : RangedReader.Whole.CARRY_ON;
        long from = kind == Kind.ICECAST ? 0 : at;
        try {
            return reader.open(from, -1, whole);
        } catch (WebMediaFetch.Status e) {
            // A live server that refuses the part is asked for the stream as it is now.
            if (e.status() == 416 && kind == Kind.UNSIZED) return reader.open(0, -1, whole);
            if (e.status() < 500) throw e;
            return reader.open(from, -1, whole);
        }
    }

    // Icecast's headers, or no stated length; a sound type alone says nothing, since files carry it too.
    private static Kind kind(WebMediaFetch.Body body) {
        if (body.header("icy-name") != null || body.header("icy-metaint") != null || body.header("icy-br") != null
                || body.header("icy-description") != null) {
            return Kind.ICECAST;
        }
        return body.total() < 0 ? Kind.UNSIZED : Kind.FILE;
    }

    // A connection dropped during a read is opened again where it stopped, once for each read.
    private boolean resumes(int attempt) {
        if (attempt > 0 || Thread.currentThread().isInterrupted()) return false;
        drop();
        return true;
    }

    @Override
    public int read() throws IOException {
        for (int attempt = 0; ; attempt++) {
            connect();
            try {
                int value = content.read();
                if (value >= 0) position++;
                return value;
            } catch (IOException e) {
                if (!resumes(attempt)) throw e;
            }
        }
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        for (int attempt = 0; ; attempt++) {
            connect();
            try {
                int read = content.read(buffer, offset, length);
                if (read > 0) position += read;
                return read;
            } catch (IOException e) {
                if (!resumes(attempt)) throw e;
            }
        }
    }

    @Override
    public long skip(long count) throws IOException {
        for (int attempt = 0; ; attempt++) {
            connect();
            try {
                long skipped = content.skip(count);
                if (skipped > 0) position += skipped;
                return skipped;
            } catch (IOException e) {
                if (!resumes(attempt)) throw e;
            }
        }
    }

    @Override
    public int available() throws IOException {
        connect();
        return content.available();
    }

    @Override
    public long getPosition() {
        return position;
    }

    @Override
    protected void seekHard(long to) {
        drop();
        position = to;
    }

    @Override
    public boolean canSeekHard() {
        return contentLength != Units.CONTENT_LENGTH_UNKNOWN;
    }

    // An Icecast server names its station in the answer's headers.
    @Override
    public List<AudioTrackInfoProvider> getTrackInfoProviders() {
        if (current == null) return List.of();
        AudioTrackInfoBuilder station = AudioTrackInfoBuilder.empty()
                .setTitle(current.header("icy-description"))
                .setAuthor(current.header("icy-name"));
        if (station.getTitle() == null) station.setTitle(current.header("icy-url"));
        return List.of(station);
    }

    @Override
    public void close() {
        drop();
    }

    private void drop() {
        WebMediaFetch.Body open = current;
        current = null;
        content = null;
        if (open != null) open.close();
    }
}
