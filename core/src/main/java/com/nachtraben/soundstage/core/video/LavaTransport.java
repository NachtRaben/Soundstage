package com.nachtraben.soundstage.core.video;

import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.Header;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.HttpEntity;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.client.methods.CloseableHttpResponse;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.client.methods.HttpEntityEnclosingRequestBase;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.client.methods.HttpRequestBase;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.entity.ByteArrayEntity;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.List;
import java.util.function.Supplier;

// HttpTransport over the client of one of LavaPlayer's own sources (YouTube, Twitch), which carries that platform's
// names and cookies and follows its redirects itself. Soundstage's own sources read through ScreenedTransport.
public final class LavaTransport implements HttpTransport {

    private final Supplier<HttpInterface> client;

    public LavaTransport(Supplier<HttpInterface> client) {
        this.client = client;
    }

    @Override
    public boolean followsRedirects() {
        return true;
    }

    @Override
    public Answer send(Request request) throws IOException {
        HttpInterface http = client.get();
        try {
            CloseableHttpResponse response = http.execute(request(request));
            try {
                return new LavaAnswer(http, response, followed(http));
            } catch (RuntimeException e) {
                closeQuietly(response);
                throw e;
            }
        } catch (IOException | RuntimeException e) {
            closeQuietly(http);
            throw e;
        }
    }

    private static HttpRequestBase request(Request request) {
        String method = request.method();
        HttpRequestBase sent;
        if (request.body() != null) {
            HttpEntityEnclosingRequestBase posted = new HttpEntityEnclosingRequestBase() {
                @Override
                public String getMethod() {
                    return method;
                }
            };
            posted.setEntity(new ByteArrayEntity(request.body()));
            sent = posted;
        } else {
            sent = new HttpRequestBase() {
                @Override
                public String getMethod() {
                    return method;
                }
            };
        }
        sent.setURI(request.url());
        request.headers().forEach(sent::setHeader);
        if (request.body() != null) sent.setHeader("Content-Type", request.contentType());
        return sent;
    }

    private static List<URI> followed(HttpInterface http) {
        List<URI> hops = http.getContext().getRedirectLocations();
        return hops == null || hops.isEmpty() ? List.of() : List.copyOf(hops);
    }

    private record LavaAnswer(HttpInterface http, CloseableHttpResponse response, List<URI> followed)
            implements Answer {
        @Override
        public int status() {
            return response.getStatusLine().getStatusCode();
        }

        @Override
        public String header(String name) {
            Header header = response.getFirstHeader(name);
            return header == null ? null : header.getValue();
        }

        @Override
        public long length() {
            HttpEntity entity = response.getEntity();
            return entity == null ? -1 : entity.getContentLength();
        }

        @Override
        public InputStream body() throws IOException {
            HttpEntity entity = response.getEntity();
            return entity == null ? InputStream.nullInputStream() : entity.getContent();
        }

        @Override
        public void release(int maxBytes) {
            long length = length();
            if (length >= 0 && length <= maxBytes) {
                try {
                    body().close();
                } catch (IOException | RuntimeException ignored) {
                }
            }
            close();
        }

        @Override
        public void close() {
            closeQuietly(response);
            closeQuietly(http);
        }
    }

    private static void closeQuietly(AutoCloseable closeable) {
        try {
            closeable.close();
        } catch (Exception ignored) {
        }
    }
}
