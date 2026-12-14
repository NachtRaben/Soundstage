package com.nachtraben.soundstage.audio.media;

import com.sedmelluq.discord.lavaplayer.source.twitch.TwitchStreamAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.source.twitch.TwitchStreamSegmentUrlProvider;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

// A channel's master playlist, fetched with LavaPlayer's access token; the media module's reader plays it from there.
final class TwitchMaster extends TwitchStreamSegmentUrlProvider {

    private String[] lines;

    private TwitchMaster(String channel, TwitchStreamAudioSourceManager manager) {
        super(channel, manager);
    }

    @Override
    protected List<ChannelStreamInfo> loadChannelStreamsList(String[] lines) {
        this.lines = lines;
        return super.loadChannelStreamsList(lines);
    }

    static byte[] fetch(TwitchStreamAudioSourceManager manager, String channel) throws IOException {
        TwitchMaster master = new TwitchMaster(channel, manager);
        try (HttpInterface http = manager.getHttpInterface()) {
            master.fetchSegmentPlaylistUrl(http);
        }
        if (master.lines == null) throw new IOException("Twitch listed no stream for " + channel);
        return String.join("\n", master.lines).getBytes(StandardCharsets.UTF_8);
    }

    // Where the reader resolves the master's renditions from; Twitch lists them by their full address.
    static String address(String channel) {
        return "https://usher.ttvnw.net/api/channel/hls/" + channel + ".m3u8";
    }
}
