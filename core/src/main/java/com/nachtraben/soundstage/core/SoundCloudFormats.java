package com.nachtraben.soundstage.core;

import com.sedmelluq.discord.lavaplayer.source.soundcloud.DefaultSoundCloudFormatHandler;
import com.sedmelluq.discord.lavaplayer.source.soundcloud.SoundCloudFormatHandler;
import com.sedmelluq.discord.lavaplayer.source.soundcloud.SoundCloudHelper;
import com.sedmelluq.discord.lavaplayer.source.soundcloud.SoundCloudM3uInfo;
import com.sedmelluq.discord.lavaplayer.source.soundcloud.SoundCloudTrackFormat;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpClientTools;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.client.methods.HttpUriRequest;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.client.methods.CloseableHttpResponse;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.client.methods.HttpGet;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SoundCloudFormats implements SoundCloudFormatHandler {

    static final String AAC_PREFIX = "A:";
    static final int MAX_PLAYLIST_BYTES = 4 << 20;

    private static final String UNKNOWN_PREFIX = "X:";
    private static final Pattern MAP = Pattern.compile("^#EXT-X-MAP:.*?URI=\"([^\"]+)\"", Pattern.MULTILINE);

    private final DefaultSoundCloudFormatHandler standard = new DefaultSoundCloudFormatHandler();
    private final Supplier<HttpInterface> http;

    public SoundCloudFormats(Supplier<HttpInterface> http) {
        this.http = http;
    }

    static boolean isAac(SoundCloudTrackFormat format) {
        return "hls".equals(format.getProtocol())
                && format.getMimeType().toLowerCase(Locale.ROOT).startsWith("audio/mp4");
    }

    private boolean standardReads(SoundCloudTrackFormat format) {
        return !standard.buildFormatIdentifier(format).startsWith(UNKNOWN_PREFIX);
    }

    @Override
    public SoundCloudTrackFormat chooseBestFormat(List<SoundCloudTrackFormat> formats) {
        for (SoundCloudTrackFormat format : formats) {
            if (standardReads(format)) return standard.chooseBestFormat(formats);
        }
        for (SoundCloudTrackFormat format : formats) {
            if (isAac(format)) return format;
        }
        throw new RuntimeException("Did not detect any supported formats");
    }

    @Override
    public String buildFormatIdentifier(SoundCloudTrackFormat format) {
        if (!standardReads(format) && isAac(format)) return AAC_PREFIX + format.getLookupUrl();
        return standard.buildFormatIdentifier(format);
    }

    @Override
    public SoundCloudM3uInfo getM3uInfo(String identifier) {
        if (identifier.startsWith(AAC_PREFIX)) {
            String lookupUrl = identifier.substring(AAC_PREFIX.length());
            return new SoundCloudM3uInfo(lookupUrl,
                    segments -> new SoundCloudAacSegmentDecoder(segments, () -> initFor(lookupUrl)));
        }
        return standard.getM3uInfo(identifier);
    }

    @Override
    public String getMp3LookupUrl(String identifier) {
        return standard.getMp3LookupUrl(identifier);
    }

    Fmp4Init initFor(String lookupUrl) throws IOException {
        try (HttpInterface httpInterface = http.get()) {
            String playbackUrl = SoundCloudHelper.loadPlaybackUrl(httpInterface, lookupUrl);
            if (playbackUrl == null) throw new IOException("SoundCloud gave no playlist for this track");
            String playlist;
            try (InputStream body = body(httpInterface, new HttpGet(playbackUrl))) {
                byte[] bytes = body.readNBytes(MAX_PLAYLIST_BYTES + 1);
                if (bytes.length > MAX_PLAYLIST_BYTES) throw new IOException("a playlist of over 4 MB");
                playlist = new String(bytes, StandardCharsets.UTF_8);
            }
            String initUrl = initUrl(playbackUrl, playlist);
            if (initUrl == null) throw new IOException("the playlist names no initialisation segment");
            byte[] init;
            try (InputStream body = body(httpInterface, new HttpGet(initUrl))) {
                init = body.readNBytes(MAX_INIT_BYTES + 1);
            }
            if (init.length > MAX_INIT_BYTES) throw new IOException("an init segment of over a megabyte");
            Fmp4Init parsed = Fmp4Init.parse(init);
            if (parsed.audio() == null) throw new IOException("the init segment has no AAC");
            return parsed;
        }
    }

    static String initUrl(String playlistUrl, String playlist) {
        Matcher map = MAP.matcher(playlist);
        if (!map.find()) return null;
        return URI.create(playlistUrl).resolve(map.group(1).strip()).toString();
    }

    static final int MAX_INIT_BYTES = 1 << 20;

    static InputStream body(HttpInterface http, HttpUriRequest request) throws IOException {
        CloseableHttpResponse response = http.execute(request);
        int status = response.getStatusLine().getStatusCode();
        if (!HttpClientTools.isSuccessWithContent(status)) {
            response.close();
            throw new IOException("init segment status " + status);
        }
        return new FilterInputStream(response.getEntity().getContent()) {
            @Override
            public void close() throws IOException {
                try {
                    super.close();
                } finally {
                    response.close();
                }
            }
        };
    }
}
