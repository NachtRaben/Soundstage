package com.nachtraben.soundstage.audio.media;

import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.twitch.TwitchStreamAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.source.twitch.TwitchStreamAudioTrack;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioItem;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;

import java.io.DataInput;
import java.io.IOException;

public class TwitchVideoSourceManager extends TwitchStreamAudioSourceManager {

    @Override
    public AudioItem loadItem(AudioPlayerManager manager, AudioReference reference) {
        String vod = TwitchVod.idOf(reference.identifier);
        if (vod != null) return pastBroadcast(vod);
        AudioItem item = super.loadItem(manager, reference);
        return item instanceof TwitchStreamAudioTrack track ? new TwitchVideoTrack(track.getInfo(), this) : item;
    }

    private AudioItem pastBroadcast(String id) {
        try {
            return new TwitchVideoTrack(TwitchVod.info(TwitchVod.fetch(this, id)), this);
        } catch (IOException e) {
            throw new FriendlyException(TwitchVod.NOT_LOADED, FriendlyException.Severity.SUSPICIOUS, e);
        }
    }

    @Override
    public AudioTrack decodeTrack(AudioTrackInfo trackInfo, DataInput input) {
        return new TwitchVideoTrack(trackInfo, this);
    }
}
