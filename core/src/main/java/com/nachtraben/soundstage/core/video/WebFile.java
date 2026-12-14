package com.nachtraben.soundstage.core.video;

import java.io.Closeable;
import java.io.IOException;

// A far file the server's own screened fetcher reads by range. Each reader opened on it shares what the host's answers
// said, its validators and a refused address, and closing it ends every reader at its next piece.
public final class WebFile implements Closeable {

    // The last byte wanted goes upstream, or -1 for the rest: an answer read to its end keeps its connection.
    @FunctionalInterface
    public interface Upstream {
        WebMediaFetch.Body open(long from, long to) throws IOException;
    }

    private final Upstream upstream;
    private final String name;
    private volatile boolean closed;
    private volatile WebMediaFetch.Validators validators;
    private volatile boolean refused;

    public WebFile(Upstream upstream, String name) {
        this.upstream = upstream;
        this.name = name;
    }

    // A reader of its own, opened with the file's first piece and its length.
    public WebFileSource source() throws IOException {
        if (closed) throw new IOException("the file was closed");
        try {
            return new WebFileSource(this);
        } catch (IOException e) {
            throw new SourceFailure(e);
        }
    }

    // True once a request's address was refused by its source's rules, which the track tells its player.
    public boolean refused() {
        return refused;
    }

    public WebMediaFetch.Validators validators() {
        return validators;
    }

    String name() {
        return name;
    }

    boolean closed() {
        return closed;
    }

    WebMediaFetch.Body open(long from, long to) throws IOException {
        WebMediaFetch.Body body;
        try {
            body = upstream.open(from, to);
        } catch (WebMediaFetch.Refused e) {
            refused = true;
            throw e;
        }
        WebMediaFetch.Validators seen = body.validators();
        if (seen != null) validators = seen;
        return body;
    }

    @Override
    public void close() {
        closed = true;
    }
}
