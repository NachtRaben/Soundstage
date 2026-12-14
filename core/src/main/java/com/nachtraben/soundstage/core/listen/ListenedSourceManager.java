package com.nachtraben.soundstage.core.listen;

import com.nachtraben.soundstage.core.hive365.FeaturedStation;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.track.AudioItem;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;

import java.io.DataInput;
import java.io.DataOutput;

// Asked before every other source, so an item its listeners fetch is never opened by the server, loaded or revived.
public final class ListenedSourceManager implements AudioSourceManager {
    public static final String NAME = "soundstage-listened";

    @Override
    public String getSourceName() {
        return NAME;
    }

    @Override
    public AudioItem loadItem(AudioPlayerManager manager, AudioReference reference) {
        return station(reference.identifier, reference.identifier);
    }

    // The listened form of an item, or null when the server fetches it.
    public ListenedTrack track(AudioTrackInfo info) {
        return station(info.uri, info.identifier);
    }

    private ListenedTrack station(String uri, String identifier) {
        String key = Fetcher.keyOf(uri, identifier);
        FeaturedStation station = Fetcher.stationOf(key);
        if (station == null) return null;
        AudioTrackInfo info = new AudioTrackInfo(station.name(), station.autoDjName(), Long.MAX_VALUE,
                station.streamUrl(), true, station.streamUrl(), station.autoDjArt(), null);
        return new ListenedTrack(info, key, this);
    }

    // A track saved before its item was fetched by listeners comes back in the listened form.
    public AudioTrack adopt(AudioTrack track) {
        if (track == null || track instanceof ListenedTrack) return track;
        ListenedTrack listened = track(track.getInfo());
        return listened != null ? listened : track;
    }

    @Override
    public boolean isTrackEncodable(AudioTrack track) {
        return track instanceof ListenedTrack;
    }

    @Override
    public void encodeTrack(AudioTrack track, DataOutput output) {
    }

    @Override
    public AudioTrack decodeTrack(AudioTrackInfo info, DataInput input) {
        return track(info);
    }

    @Override
    public void shutdown() {
    }
}
