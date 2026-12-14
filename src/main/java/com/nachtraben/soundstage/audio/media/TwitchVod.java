package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.core.video.HlsReader;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.tools.JsonBrowser;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpClientTools;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.client.methods.HttpPost;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.entity.ContentType;
import dev.armadeus.armalib.lavaplayer.shadow.org.apache.http.entity.StringEntity;

import dev.armadeus.armaweave.embed.ResourceLoader;
import dev.armadeus.armaweave.embed.ResourceRequest;
import dev.armadeus.armaweave.media.hls.HlsVariant;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// A Twitch past broadcast: its link, the one anonymous question that names it and gives its playback token, and the
// usher address of its master playlist, which the media module's reader plays like a channel's.
final class TwitchVod {

    static final String NOT_AVAILABLE = "That Twitch video is not available.";
    static final String NOT_LOADED = "That Twitch video could not be loaded.";

    private static final Pattern LINK =
            Pattern.compile("^https://(?:www\\.|m\\.)?twitch\\.tv/videos/(\\d{1,18})/?(?:[?#].*)?$");
    private static final String GRAPHQL = "https://gql.twitch.tv/gql";
    // The id is digits only, so it goes into the text as it is.
    private static final String BODY =
            "{\"query\":\"query($id:ID!){video(id:$id){title lengthSeconds owner{displayName}}"
            + "videoPlaybackAccessToken(id:$id,params:{platform:\\\"web\\\",playerBackend:\\\"mediaplayer\\\","
            + "playerType:\\\"site\\\"}){value signature}}\",\"variables\":{\"id\":\"%s\"}}";

    private TwitchVod() {}

    record Details(String id, String title, String author, long lengthMillis, String token, String signature) {}

    // The broadcast's number, or null for any other address.
    static String idOf(String link) {
        if (link == null) return null;
        Matcher m = LINK.matcher(link.trim());
        return m.matches() ? m.group(1) : null;
    }

    static String requestBody(String id) {
        return BODY.formatted(id);
    }

    // Twitch's own player asks for these; the token and its signature are what let an anonymous viewer in.
    static String masterAddress(Details vod, int random) {
        return "https://usher.ttvnw.net/vod/" + vod.id()
                + ".m3u8?allow_source=true&allow_audio_only=true&player=twitchweb"
                + "&p=" + random + "&nauth=" + encode(vod.token()) + "&nauthsig=" + encode(vod.signature());
    }

    static Details parse(String id, JsonBrowser answer) {
        JsonBrowser data = answer.get("data");
        JsonBrowser video = data.get("video");
        JsonBrowser token = data.get("videoPlaybackAccessToken");
        if (video.isNull() || token.isNull() || token.get("value").text() == null
                || token.get("signature").text() == null) {
            throw new FriendlyException(NOT_AVAILABLE, FriendlyException.Severity.COMMON, null);
        }
        String title = video.get("title").text();
        String author = video.get("owner").get("displayName").text();
        long seconds = video.get("lengthSeconds").asLong(0);
        return new Details(id, title == null ? "Twitch video " + id : title, author == null ? "Twitch" : author,
                seconds * 1000, token.get("value").text(), token.get("signature").text());
    }

    static Details fetch(TwitchVideoSourceManager manager, String id) throws IOException {
        HttpPost post = new HttpPost(GRAPHQL);
        post.setHeader("Client-ID", manager.getClientId());
        post.setHeader("X-Device-ID", manager.getDeviceId());
        post.setEntity(new StringEntity(requestBody(id), ContentType.APPLICATION_JSON));
        try (HttpInterface http = manager.getHttpInterface()) {
            return parse(id, HttpClientTools.fetchResponseAsJson(http, post));
        }
    }

    // Opens the reader over the usher master. A master Twitch refuses (a subscriber-only or restricted video, a token
    // it will not honour) is "not available" here, where the reader alone would say the file could not be read.
    static HlsReader open(ResourceLoader loader, String master, Function<List<HlsVariant>, HlsVariant> chooser, int cap)
            throws IOException, InterruptedException {
        AtomicBoolean refused = new AtomicBoolean();
        ResourceLoader watching = request -> loader.load(request).thenApply(response -> {
            if (request.url().equals(master) && !response.ok()) refused.set(true);
            return response;
        });
        ResourceRequest request = ResourceRequest.builder(master, ResourceRequest.Destination.VIDEO).build();
        try {
            return HlsReader.open(watching, request, null, chooser, cap, HlsPass.SOUND_WAIT_MILLIS);
        } catch (IOException | RuntimeException e) {
            if (refused.get()) throw new FriendlyException(NOT_AVAILABLE, FriendlyException.Severity.COMMON, e);
            throw e;
        }
    }

    // The track a link loads as: a finished video has a length, so it can be skipped through.
    static AudioTrackInfo info(Details vod) {
        String link = "https://www.twitch.tv/videos/" + vod.id();
        return new AudioTrackInfo(vod.title(), vod.author(), vod.lengthMillis(), link, false, link, null, null);
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }
}
