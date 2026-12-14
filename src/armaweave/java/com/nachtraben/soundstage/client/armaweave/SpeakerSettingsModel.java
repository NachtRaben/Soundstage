package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.block.SpeakerEndpoint;
import com.nachtraben.soundstage.block.speaker.SpeakerMount;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.network.SpeakerSettingC2SPacket;
import com.nachtraben.soundstage.network.SpeakerSettingC2SPacket.Setting;
import dev.armadeus.armalib.ui.surface.Synced;
import dev.armadeus.armaweave.bind.UiAction;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public class SpeakerSettingsModel {
    private PageHost host = PageHost.GAME;
    private int leftOut;

    private final SpeakerEndpoint speaker;
    @Getter private final Synced<Double> pitch;
    @Getter private final Synced<Double> yaw;
    @Getter private final Synced<Integer> volume;
    @Getter private final Synced<Integer> delay;
    @Getter private final Synced<Boolean> grille;
    private final Synced<ChannelMode> channelMode;
    private final Synced<SpeakerMount> mount;
    private final Synced<Boolean> mirrored;
    private final BooleanSupplier editable;

    private final PageWorld game;

    public SpeakerSettingsModel(PageWorld game, SpeakerEndpoint speaker) { this(game, speaker, game::send); }

    public SpeakerSettingsModel(PageWorld game, SpeakerEndpoint speaker, Consumer<Object> send) {
        this(game, speaker, loadedLock(game, speaker), send);
    }

    // editable is the host's rule: the speaker's own window reads the game's copy of the receiver's lock.
    public SpeakerSettingsModel(PageWorld game, SpeakerEndpoint speaker, BooleanSupplier editable,
                                Consumer<Object> send) {
        this.game = game;
        this.speaker = speaker;
        this.editable = editable;
        PagePos pos = game.posOf(speaker);
        pitch = Synced.of(() -> (double) speaker.getPitch(),
                v -> SpeakerSettingC2SPacket.aim(PageGame.block(pos), v.floatValue(), getYaw().get().floatValue()),
                send).when(this::isEditable);
        yaw = Synced.of(() -> (double) speaker.getYawOffset(),
                v -> SpeakerSettingC2SPacket.aim(PageGame.block(pos), getPitch().get().floatValue(), v.floatValue()),
                send).when(this::isEditable);
        volume = Synced.of(speaker::getVolumePercent,
                v -> SpeakerSettingC2SPacket.of(PageGame.block(pos), Setting.VOLUME, v), send).when(this::isEditable);
        delay = Synced.of(speaker::getDelayMs, v -> SpeakerSettingC2SPacket.of(PageGame.block(pos), Setting.DELAY, v),
                send).when(this::isEditable);
        grille = Synced.of(() -> game.grille(speaker),
                v -> SpeakerSettingC2SPacket.of(PageGame.block(pos), Setting.GRILLE, v ? 1 : 0), send)
                .when(this::isEditable);
        channelMode = Synced.of(speaker::getChannelMode,
                v -> SpeakerSettingC2SPacket.of(PageGame.block(pos), Setting.CHANNEL, v.ordinal()), send)
                .when(this::isEditable);
        mount = Synced.of(speaker::getMount,
                v -> SpeakerSettingC2SPacket.of(PageGame.block(pos), Setting.MOUNT, v.ordinal()), send)
                .when(this::isEditable);
        mirrored = Synced.of(speaker::isMirrored,
                v -> SpeakerSettingC2SPacket.of(PageGame.block(pos), Setting.MIRROR, v ? 1 : 0), send)
                .when(this::isEditable);
    }

    public SpeakerEndpoint speaker() { return speaker; }
    public String getTitle() { return game.title(speaker); }
    public boolean isPartyBox() { return game.isPartyBox(speaker); }
    public boolean isSeveral() { return false; }
    public boolean isVolumeMixed() { return false; }
    public boolean isDelayMixed() { return false; }
    public boolean isGrilleMixed() { return false; }

    static BooleanSupplier loadedLock(PageWorld game, SpeakerEndpoint speaker) {
        return () -> game.mayControl(game.receiver(game.receiverOf(speaker)));
    }

    // The part's root name, the same in the speaker's own window and in a page that holds the part.
    public SpeakerSettingsModel getTune() { return this; }

    public boolean isEditable() { return editable.getAsBoolean(); }

    public String getLockNote() { return game.text("gui.soundstage.armaweave.speaker_locked"); }

    public String getChannel() { return label(game, channelMode.get()); }

    public List<String> getChannels() {
        List<String> labels = new ArrayList<>();
        for (ChannelMode mode : modes()) labels.add(label(game, mode));
        return labels;
    }

    public boolean isLinked() { return game.receiverOf(speaker) != null; }

    public boolean isSupportsMount() { return game.allowedMounts(speaker).length > 1; }

    public boolean isAimedByTopBox() { return speaker.aimedByHangTop(); }

    public boolean isSupportsTilt() { return game.supportsTilt(speaker); }

    public double getMaxPitch() { return game.maxPitch(speaker); }

    public double getPitchStep() { return game.pitchStep(speaker); }

    public double getMinPitch() { return -game.maxPitch(speaker); }

    public boolean isSupportsMirror() { return game.supportsMirror(speaker); }

    public String getProfileNote() { return game.profileNote(speaker); }

    public String getMount() { return mountLabel(game, mount.get()); }

    public List<String> getMounts() {
        List<String> labels = new ArrayList<>();
        for (SpeakerMount m : game.allowedMounts(speaker)) labels.add(mountLabel(game, m));
        return labels;
    }

    public boolean isMirrored() { return mirrored.get(); }

    @UiAction
    public void mount(String label) {
        if (!isEditable() || !isSupportsMount()) return;
        for (SpeakerMount m : game.allowedMounts(speaker)) {
            if (mountLabel(game, m).equals(label)) {
                mount.set(m);
                mount.commit();
                return;
            }
        }
    }

    @UiAction
    public void mirror(boolean on) {
        if (!isEditable() || !isSupportsMirror()) return;
        mirrored.set(on);
        mirrored.commit();
    }

    @UiAction
    public void channel(String label) {
        if (!isEditable() || modes().length < 2) return;
        for (ChannelMode mode : modes()) {
            if (label(game, mode).equals(label)) {
                channelMode.set(mode);
                channelMode.commit();
                return;
            }
        }
    }

    @UiAction
    public void commit() { Synced.commitAll(this); }

    @UiAction
    public void grille(boolean on) {
        if (!isEditable()) return;
        grille.set(on);
        grille.commit();
    }

    // A speaker opens its receiver's page on Speakers with itself chosen; a party box opens its own page.
    @UiAction
    public void openReceiver() {
        if (!isLinked()) return;
        host.leave(null);
        ArmaWeaveScreens.showSpeakers(List.of(speaker));
    }

    @UiAction
    public void close() { host.leave(game::closeScreen); }

    public void host(PageHost host) { this.host = host; }

    // How many of the speakers chosen with this one were too far away to open; the window says so.
    public SpeakerSettingsModel leftOut(int count) {
        leftOut = count;
        return this;
    }

    public int getLeftOut() { return leftOut; }

    static String label(PageWorld game, ChannelMode mode) {
        return game.text("gui.soundstage.channel." + mode.name().toLowerCase(Locale.ROOT));
    }

    static String mountLabel(PageWorld game, SpeakerMount mount) {
        return game.text(mount.key());
    }

    private ChannelMode[] modes() { return game.channelModes(speaker); }
}
