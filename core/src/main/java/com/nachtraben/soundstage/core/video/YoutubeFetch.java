package com.nachtraben.soundstage.core.video;

import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.function.Supplier;

// A YouTube stream read in ranged pieces, as youtube-source reads it: googlevideo slows one long unbroken answer.
public final class YoutubeFetch {

    public static final long CHUNK_BYTES = 10L * 1024 * 1024;

    private YoutubeFetch() {}

    public static WebMediaFetch.Body open(Supplier<HttpInterface> client, URI url, long from) throws IOException {
        return pieces(client, url, from, CHUNK_BYTES);
    }

    // A range that fits one piece is asked for exactly, so its answer is read to the end and its connection kept.
    public static WebMediaFetch.Body open(Supplier<HttpInterface> client, URI url, long from, long to)
            throws IOException {
        long start = Math.max(0, from);
        if (to < start || to - start + 1 > CHUNK_BYTES) return open(client, url, from);
        return WebMediaFetch.open(client, url, start, to, YoutubeStreamUrls::isAcceptable, RangedReader.Whole.POSITION);
    }

    static WebMediaFetch.Body pieces(Supplier<HttpInterface> client, URI url, long from, long chunk)
            throws IOException {
        long start = Math.max(0, from);
        // A host that answers no ranges, or names no size, is read in one open-ended answer, never cut to a piece,
        // and read on to the place once.
        WebMediaFetch.Body first;
        try {
            first = WebMediaFetch.open(client, url, start, start + chunk - 1, YoutubeStreamUrls::isAcceptable,
                    RangedReader.Whole.REFUSE);
        } catch (WebMediaFetch.NoRanges whole) {
            return WebMediaFetch.open(client, url, start, -1, YoutubeStreamUrls::isAcceptable,
                    RangedReader.Whole.POSITION);
        }
        if (!first.ranged() || first.total() < 0) {
            first.close();
            return WebMediaFetch.open(client, url, start, -1, YoutubeStreamUrls::isAcceptable,
                    RangedReader.Whole.POSITION);
        }
        return new Pieces(client, url, chunk, first);
    }

    private static final class Pieces extends InputStream implements WebMediaFetch.Body {
        private final Supplier<HttpInterface> client;
        private final URI url;
        private final long chunk;
        private final long start;
        private final long total;
        private WebMediaFetch.Body piece;
        private long position;
        private long pieceEnd;
        private boolean closed;

        Pieces(Supplier<HttpInterface> client, URI url, long chunk, WebMediaFetch.Body first) {
            this.client = client;
            this.url = url;
            this.chunk = chunk;
            this.start = first.start();
            this.total = first.total();
            this.piece = first;
            this.position = start;
            this.pieceEnd = first.length() < 0 ? total : start + first.length();
        }

        @Override
        public long start() {
            return start;
        }

        @Override
        public long length() {
            return total - start;
        }

        @Override
        public long total() {
            return total;
        }

        @Override
        public boolean ranged() {
            return true;
        }

        @Override
        public InputStream stream() {
            return this;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) return 0;
            while (!closed && position < total) {
                if (position >= pieceEnd) next();
                int read = piece.stream().read(buffer, offset, (int) Math.min(length, pieceEnd - position));
                if (read > 0) {
                    position += read;
                    return read;
                }
                if (position < pieceEnd) throw new IOException("a YouTube stream ended " + (pieceEnd - position)
                        + " bytes early");
            }
            return -1;
        }

        private void next() throws IOException {
            piece.close();
            long to = Math.min(total, position + chunk) - 1;
            piece = WebMediaFetch.open(client, url, position, to, YoutubeStreamUrls::isAcceptable,
                    RangedReader.Whole.REFUSE);
            if (!piece.ranged()) {
                piece.close();
                throw new IOException("a YouTube stream stopped answering in pieces");
            }
            pieceEnd = piece.length() < 0 ? to + 1 : position + piece.length();
        }

        @Override
        public void close() {
            closed = true;
            piece.close();
        }
    }
}
