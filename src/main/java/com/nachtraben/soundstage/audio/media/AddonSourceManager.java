package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.addon.Addons;
import com.nachtraben.soundstage.api.Requester;
import com.nachtraben.soundstage.api.Resolved;
import com.nachtraben.soundstage.core.Link;
import com.nachtraben.soundstage.core.video.ScreenedTransport.Reach;
import com.sedmelluq.discord.lavaplayer.container.MediaContainerDetection;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.tools.Units;
import com.sedmelluq.discord.lavaplayer.track.AudioItem;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.net.URI;
import java.util.Optional;

import static com.sedmelluq.discord.lavaplayer.tools.FriendlyException.Severity.COMMON;

public final class AddonSourceManager implements AudioSourceManager {

    public static final String SOURCE_NAME = "soundstage-addon";

    static final int MAX_TEXT = 200;
    // Sent as is for an item nobody named; each player's game shows it translated (ClientTrackText).
    public static final String LIBRARY_ITEM = "Library item";

    private final WebMediaSourceManager codec = new WebMediaSourceManager(false, Reach.publicOnly());

    @Override
    public String getSourceName() {
        return SOURCE_NAME;
    }

    @Override
    public AudioItem loadItem(AudioPlayerManager manager, AudioReference reference) {
        if (Addons.resolverFor(reference.identifier) == null) return null;
        Resolved resolved = resolve(reference.identifier, requester(reference));
        URI url = urlOf(resolved);
        if (url == null) throw new FriendlyException("That library item could not be found.", COMMON, null);
        WebMediaSourceManager source = AddonWebSources.forOrigin(url, AddonFetch.of(resolved),
                resolved.ownerConfigured());
        AudioItem item = source.loadItem(manager, new AudioReference(url.toString(), null),
                resolved.durationMillis() <= 0);
        if (!(item instanceof WebMediaTrack web)) {
            throw new FriendlyException("That library item is not a file this server can play.", COMMON, null);
        }
        AudioTrackInfo found = web.getInfo();
        long length = resolved.durationMillis() > 0 ? resolved.durationMillis() : found.length;
        boolean stream = found.isStream && resolved.durationMillis() <= 0;
        AudioTrackInfo info = new AudioTrackInfo(text(resolved.title(), ownTitle(found)), text(resolved.author(), ""),
                stream ? Units.DURATION_MS_UNKNOWN : length, reference.identifier, stream, reference.identifier,
                registerArtwork(resolved, url, reference.identifier), null);
        return new AddonTrack(info, web.getContainerTrackFactory(), this, source, resolved);
    }

    static Resolved resolve(String identifier, Requester requester) {
        Addons.Resolver resolver = Addons.resolverFor(identifier);
        if (resolver == null) return null;
        try {
            Optional<Resolved> answer = Addons.resolve(resolver, identifier, requester);
            return answer == null ? null : answer.orElse(null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    static Requester requester(AudioReference reference) {
        return reference instanceof AddonReference addon && addon.requester() != null
                ? addon.requester() : Requester.server();
    }

    static String registerArtwork(Resolved resolved, URI url, String identifier) {
        if (resolved == null) return null;
        String key = ArtworkRelay.publicKey(resolved.artworkUrl(),
                resolved.ownerConfigured() && url != null ? url.getHost() : "",
                artworkFetch(identifier, resolved.artworkUrl()));
        return key.isEmpty() ? null : key;
    }

    static AddonFetch artworkFetch(String identifier, String artworkUrl) {
        Addons.Resolver resolver = Addons.resolverFor(identifier);
        if (resolver == null || artworkUrl == null || artworkUrl.isBlank()) return AddonFetch.NONE;
        try {
            return new AddonFetch(resolver.resolver().artworkHeaders(artworkUrl),
                    resolver.resolver().artworkBody(artworkUrl));
        } catch (Throwable t) {
            return AddonFetch.NONE;
        }
    }

    static URI urlOf(Resolved resolved) {
        return resolved == null ? null : fetchable(resolved.url());
    }

    // A library's address read as players' links are (Link), with no user name: its credentials belong in its headers.
    static URI fetchable(String url) {
        Link link = Link.parse(url);
        return link == null || link.hasUserInfo() ? null : link.fetched();
    }

    // An item the resolver left unnamed takes the title in the file itself, when it has one.
    static String ownTitle(AudioTrackInfo found) {
        String title = found == null ? null : found.title;
        return MediaContainerDetection.UNKNOWN_TITLE.equals(title) ? LIBRARY_ITEM : text(title, LIBRARY_ITEM);
    }

    private static String text(String value, String fallback) {
        if (value == null || value.isBlank()) return fallback;
        String stripped = value.strip();
        return stripped.length() > MAX_TEXT ? stripped.substring(0, MAX_TEXT) : stripped;
    }

    @Override
    public boolean isTrackEncodable(AudioTrack track) {
        return track instanceof AddonTrack;
    }

    @Override
    public void encodeTrack(AudioTrack track, DataOutput output) throws IOException {
        codec.encodeTrack(track, output);
    }

    @Override
    public AudioTrack decodeTrack(AudioTrackInfo trackInfo, DataInput input) throws IOException {
        AudioTrack decoded = codec.decodeTrack(trackInfo, input);
        if (!(decoded instanceof WebMediaTrack web)) return null;
        return new AddonTrack(trackInfo, web.getContainerTrackFactory(), this, codec, null);
    }

    @Override
    public void shutdown() {
        codec.shutdown();
    }
}
