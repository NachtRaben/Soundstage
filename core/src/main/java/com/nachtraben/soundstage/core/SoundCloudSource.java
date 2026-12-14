package com.nachtraben.soundstage.core;

import com.sedmelluq.discord.lavaplayer.source.soundcloud.DefaultSoundCloudDataLoader;
import com.sedmelluq.discord.lavaplayer.source.soundcloud.DefaultSoundCloudDataReader;
import com.sedmelluq.discord.lavaplayer.source.soundcloud.DefaultSoundCloudPlaylistLoader;
import com.sedmelluq.discord.lavaplayer.source.soundcloud.SoundCloudAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.source.soundcloud.SoundCloudClientIdTracker;
import com.sedmelluq.discord.lavaplayer.source.soundcloud.SoundCloudDataLoader;
import com.sedmelluq.discord.lavaplayer.source.soundcloud.SoundCloudDataReader;
import com.sedmelluq.discord.lavaplayer.source.soundcloud.SoundCloudHttpContextFilter;
import com.sedmelluq.discord.lavaplayer.tools.http.HttpContextFilter;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpClientTools;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterfaceManager;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.HttpResponse;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.client.config.RequestConfig;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.client.methods.HttpUriRequest;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.client.protocol.HttpClientContext;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.impl.client.HttpClientBuilder;

import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

public final class SoundCloudSource extends SoundCloudAudioSourceManager {

    static final String USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/76.0.3809.100 Safari/537.36";

    private final HttpInterfaceManager playback;

    private SoundCloudSource(SoundCloudDataReader reader, SoundCloudDataLoader loader, SoundCloudFormats formats) {
        super(true, reader, loader, formats, new DefaultSoundCloudPlaylistLoader(loader, reader, formats), false);
        playback = HttpClientTools.createDefaultThreadLocalManager();
        playback.setHttpContextFilter(new ClientIdForApiOnly(
                new SoundCloudHttpContextFilter(new SoundCloudClientIdTracker(playback))));
    }

    public static SoundCloudSource create() {
        AtomicReference<SoundCloudSource> built = new AtomicReference<>();
        SoundCloudDataReader reader = new DefaultSoundCloudDataReader();
        SoundCloudDataLoader loader = new DefaultSoundCloudDataLoader();
        SoundCloudSource source = new SoundCloudSource(reader, loader,
                new SoundCloudFormats(() -> built.get().getHttpInterface()));
        built.set(source);
        return source;
    }

    static boolean needsClientId(String host) {
        if (host == null) return false;
        String name = host.toLowerCase(Locale.ROOT);
        return name.equals("soundcloud.com") || name.endsWith(".soundcloud.com");
    }

    @Override
    public HttpInterface getHttpInterface() {
        return playback.getInterface();
    }

    @Override
    public void configureRequests(Function<RequestConfig, RequestConfig> configurator) {
        super.configureRequests(configurator);
        playback.configureRequests(configurator);
    }

    @Override
    public void configureBuilder(Consumer<HttpClientBuilder> configurator) {
        super.configureBuilder(configurator);
        playback.configureBuilder(configurator);
    }

    @Override
    public void shutdown() {
        super.shutdown();
        try {
            playback.close();
        } catch (IOException ignored) {
        }
    }

    static final class ClientIdForApiOnly implements HttpContextFilter {
        private final HttpContextFilter soundCloud;

        ClientIdForApiOnly(HttpContextFilter soundCloud) {
            this.soundCloud = soundCloud;
        }

        @Override
        public void onContextOpen(HttpClientContext context) {
            soundCloud.onContextOpen(context);
        }

        @Override
        public void onContextClose(HttpClientContext context) {
            soundCloud.onContextClose(context);
        }

        @Override
        public void onRequest(HttpClientContext context, HttpUriRequest request, boolean isRepetition) {
            if (needsClientId(request.getURI().getHost())) {
                soundCloud.onRequest(context, request, isRepetition);
            } else {
                request.setHeader("user-agent", USER_AGENT);
            }
        }

        @Override
        public boolean onRequestResponse(HttpClientContext context, HttpUriRequest request, HttpResponse response) {
            return needsClientId(request.getURI().getHost())
                    && soundCloud.onRequestResponse(context, request, response);
        }

        @Override
        public boolean onRequestException(HttpClientContext context, HttpUriRequest request, Throwable error) {
            return soundCloud.onRequestException(context, request, error);
        }
    }
}
