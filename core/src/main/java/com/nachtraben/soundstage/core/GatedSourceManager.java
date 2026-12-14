package com.nachtraben.soundstage.core;

import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.track.AudioItem;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

public final class GatedSourceManager<T extends AudioSourceManager> implements AudioSourceManager {
    private final Predicate<String> opens;
    private final CurrentSource<T> source;

    public GatedSourceManager(T delegate, BooleanSupplier enabled) {
        this(new CurrentSource<>(delegate), address -> enabled.getAsBoolean());
    }

    // Asked with the address each time, so a setting turned off can still let a built-in address through.
    public GatedSourceManager(T delegate, Predicate<String> opens) {
        this(new CurrentSource<>(delegate), opens);
    }

    public GatedSourceManager(CurrentSource<T> source, Predicate<String> opens) {
        this.source = source;
        this.opens = opens;
    }

    public T delegate() {
        return source.get();
    }

    public static AudioSourceManager unwrap(AudioSourceManager source) {
        return source instanceof GatedSourceManager<?> gate ? gate.delegate() : source;
    }

    @Override
    public String getSourceName() {
        return source.get().getSourceName();
    }

    // Null lets LavaPlayer try the next source, as if this one were not registered. A load holds its source until it
    // ends, so a source replaced meanwhile is not shut down under it.
    @Override
    public AudioItem loadItem(AudioPlayerManager manager, AudioReference reference) {
        String address = reference == null ? null : reference.identifier;
        if (!opens.test(address)) return null;
        try (CurrentSource.Use<T> use = source.use()) {
            return use.source().loadItem(manager, reference);
        }
    }

    @Override
    public boolean isTrackEncodable(AudioTrack track) {
        return source.get().isTrackEncodable(track);
    }

    @Override
    public void encodeTrack(AudioTrack track, DataOutput output) throws IOException {
        source.get().encodeTrack(track, output);
    }

    // A saved queue entry from a source that is off does not play.
    @Override
    public AudioTrack decodeTrack(AudioTrackInfo trackInfo, DataInput input) throws IOException {
        String address = trackInfo == null ? null : trackInfo.identifier;
        return opens.test(address) ? source.get().decodeTrack(trackInfo, input) : null;
    }

    @Override
    public void shutdown() {
        source.close();
    }
}
