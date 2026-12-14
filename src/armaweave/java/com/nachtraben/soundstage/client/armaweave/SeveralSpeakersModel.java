package com.nachtraben.soundstage.client.armaweave;

import dev.armadeus.armalib.ui.surface.Synced;
import dev.armadeus.armaweave.bind.UiAction;
import dev.armadeus.armaweave.bind.Value;
import lombok.Getter;

import com.nachtraben.soundstage.block.SpeakerEndpoint;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public class SeveralSpeakersModel {
    private PageHost host = PageHost.GAME;
    private int leftOut;

    private final List<SpeakerSettingsModel> speakers;
    @Getter private final Value<Integer> volume = all(SpeakerSettingsModel::getVolume);
    @Getter private final Value<Integer> delay = all(SpeakerSettingsModel::getDelay);
    @Getter private final Value<Boolean> grille = all(SpeakerSettingsModel::getGrille);
    @Getter private final Value<Double> pitch = firstOnly(SpeakerSettingsModel::getPitch);
    @Getter private final Value<Double> yaw = firstOnly(SpeakerSettingsModel::getYaw);

    private final PageWorld game;

    public SeveralSpeakersModel(PageWorld game, List<SpeakerSettingsModel> speakers) {
        this.game = game;
        if (speakers.isEmpty()) throw new IllegalArgumentException("no speakers");
        this.speakers = List.copyOf(speakers);
    }

    private SpeakerSettingsModel first() { return speakers.get(0); }

    // Reads the first speaker's value and sets every speaker's.
    private <T> Value<T> all(Function<SpeakerSettingsModel, Synced<T>> field) {
        return new Value<>() {
            @Override
            public T get() { return field.apply(first()).get(); }

            @Override
            public void set(T value) { for (SpeakerSettingsModel speaker : speakers) field.apply(speaker).set(value); }
        };
    }

    // The aim is set one speaker at a time, so the page shows the first's and writes nothing.
    private <T> Value<T> firstOnly(Function<SpeakerSettingsModel, Synced<T>> field) {
        return new Value<>() {
            @Override
            public T get() { return field.apply(first()).get(); }

            @Override
            public void set(T value) {
            }
        };
    }

    public SeveralSpeakersModel getTune() { return this; }

    public String getTitle() {
        return game.text("gui.soundstage.armaweave.speakers_several", speakers.size());
    }

    public double getMinPitch() { return first().getMinPitch(); }
    public double getMaxPitch() { return first().getMaxPitch(); }
    public double getPitchStep() { return first().getPitchStep(); }

    public boolean isVolumeMixed() { return differs(SpeakerSettingsModel::getVolume); }
    public boolean isDelayMixed() { return differs(SpeakerSettingsModel::getDelay); }
    public boolean isGrilleMixed() { return differs(SpeakerSettingsModel::getGrille); }

    private <T> boolean differs(Function<SpeakerSettingsModel, Synced<T>> field) {
        T first = field.apply(first()).get();
        for (SpeakerSettingsModel speaker : speakers) if (!first.equals(field.apply(speaker).get())) return true;
        return false;
    }

    public boolean isPartyBox() { return false; }
    public boolean isSeveral() { return true; }

    public boolean isEditable() {
        for (SpeakerSettingsModel speaker : speakers) if (!speaker.isEditable()) return false;
        return true;
    }

    public String getLockNote() { return first().getLockNote(); }

    public String getChannel() {
        String channel = first().getChannel();
        for (SpeakerSettingsModel speaker : speakers) if (!speaker.getChannel().equals(channel)) return "";
        return channel;
    }

    // Only speakers of one kind share a channel list; a mixed pick keeps each speaker's own channel.
    public List<String> getChannels() {
        List<String> channels = first().getChannels();
        for (SpeakerSettingsModel speaker : speakers) {
            if (!speaker.getChannels().equals(channels)) return List.of();
        }
        return channels;
    }

    public boolean isLinked() { return first().isLinked(); }

    public boolean isSupportsMount() { return false; }

    public boolean isSupportsTilt() { return false; }
    public boolean isAimedByTopBox() { return false; }

    public boolean isSupportsMirror() { return false; }

    public String getProfileNote() { return ""; }

    public String getMount() { return first().getMount(); }

    public List<String> getMounts() { return first().getMounts(); }

    public boolean isMirrored() { return first().isMirrored(); }

    @UiAction
    public void mount(String mount) { }

    @UiAction
    public void mirror(boolean on) { }

    @UiAction
    public void channel(String channel) {
        if (getChannels().size() > 1) for (SpeakerSettingsModel speaker : speakers) speaker.channel(channel);
    }

    @UiAction
    public void commit() { for (SpeakerSettingsModel speaker : speakers) speaker.commit(); }

    @UiAction
    public void grille(boolean on) { for (SpeakerSettingsModel speaker : speakers) speaker.grille(on); }

    @UiAction
    public void openReceiver() {
        if (!first().isLinked()) return;
        host.leave(null);
        List<SpeakerEndpoint> blocks = new ArrayList<>();
        for (SpeakerSettingsModel speaker : speakers) blocks.add(speaker.speaker());
        ArmaWeaveScreens.showSpeakers(blocks);
    }

    @UiAction
    public void close() { host.leave(game::closeScreen); }

    public void host(PageHost host) { this.host = host; }

    // How many of the speakers chosen were too far away to open; the window says so.
    public SeveralSpeakersModel leftOut(int count) {
        leftOut = count;
        return this;
    }

    public int getLeftOut() { return leftOut; }
}
