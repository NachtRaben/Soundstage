package com.nachtraben.soundstage.block;

import com.nachtraben.soundstage.audio.ReceiverDirectory;
import com.nachtraben.soundstage.audio.AudioManager;
import com.nachtraben.soundstage.audio.TrackScheduler;
import com.nachtraben.soundstage.core.video.AudioChoice;
import com.nachtraben.soundstage.core.video.SubtitleChoice;
import dev.armadeus.armalib.platform.block.SaveView;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

// What a receiver and a party box both keep for their player: the track and its place, the queue and the controls.
// The keys are the ones both blocks have always saved under, so a world saved before loads the same.
public final class ReceiverState {
    private String currentTrackData = "";
    private long currentTrackPosition = 0;
    private final List<String> queueData = new ArrayList<>();
    private boolean queueResumes;
    private int volume = IAudioReceiver.DEFAULT_VOLUME;
    private int loopMode = 0;
    private boolean shuffle = false;
    private boolean locked = false;
    private boolean levelling = false;
    private UUID ownerUUID = null;
    private volatile String audioLanguage;
    private final SubtitleChoice.Memory audioChoices = new SubtitleChoice.Memory();
    private boolean restored = false;

    public void save(SaveView.Writer out) {
        out.putInt("volume", volume);
        out.putInt("loopMode", loopMode);
        out.putBoolean("shuffle", shuffle);
        out.putString("currentTrackData", currentTrackData);
        out.putLong("currentTrackPosition", currentTrackPosition);
        out.putStringList("queueData", queueData);
        out.putBoolean("queueResumes", queueResumes);
        if (ownerUUID != null) {
            out.putUuid("ownerUUID", ownerUUID);
        }
        out.putBoolean("isLocked", locked);
        out.putBoolean("levelLoudness", levelling);
        AudioLanguageField.save(out, audioLanguage);
    }

    public void load(SaveView.Reader in) {
        volume = clampVolume(in.getInt("volume", IAudioReceiver.DEFAULT_VOLUME));
        loopMode = in.getInt("loopMode", 0);
        shuffle = in.getBoolean("shuffle", false);
        currentTrackData = in.getString("currentTrackData", "");
        currentTrackPosition = in.getLong("currentTrackPosition", 0L);
        queueData.clear();
        queueData.addAll(in.getStringList("queueData"));
        queueResumes = in.getBoolean("queueResumes", false);
        ownerUUID = in.getUuid("ownerUUID");
        locked = in.getBoolean("isLocked", false);
        levelling = in.getBoolean("levelLoudness", false);
        audioLanguage = AudioLanguageField.load(in);
    }

    // The controls a client shows, without the track and queue it is never sent.
    public void saveControls(SaveView.Writer out) {
        out.putInt("volume", volume);
        out.putInt("loopMode", loopMode);
        out.putBoolean("shuffle", shuffle);
        out.putBoolean("isLocked", locked);
        out.putBoolean("levelLoudness", levelling);
        AudioLanguageField.save(out, audioLanguage);
        if (ownerUUID != null) {
            out.putUuid("ownerUUID", ownerUUID);
        }
    }

    // On the server: the player a saved track needs on the first tick, its metadata each second, its queue saved
    // every five.
    public void tick(ServerLevel level, BlockPos pos, IAudioReceiver receiver) {
        if (!restored) {
            restored = true;
            if (!currentTrackData.isEmpty() || !queueData.isEmpty()) {
                AudioManager.get().getOrCreatePlayer(pos, level);
            } else if (receiver.isPlaying()) {
                receiver.setPlaying(false);
            }
            ReceiverDirectory.loaded(level, pos);
        }
        if (level.getGameTime() % 20 == 0) {
            TrackScheduler scheduler = AudioManager.get().getScheduler(pos, level);
            if (scheduler != null) {
                scheduler.syncMetadata();
                // An Undo older than its seconds is let go here, once a second, measured in real time.
                scheduler.expireUndo(System.nanoTime());
            }
        }
        if (level.getGameTime() % 100 == 0) {
            TrackScheduler scheduler = AudioManager.get().getScheduler(pos, level);
            if (scheduler != null) {
                scheduler.persistToReceiver();
            }
        }
    }

    private static int clampVolume(int volume) {
        return Math.min(Math.max(volume, IAudioReceiver.MIN_VOLUME), IAudioReceiver.MAX_VOLUME);
    }

    public String currentTrackData() {
        return currentTrackData;
    }

    public void setCurrentTrackData(String data) {
        currentTrackData = data;
    }

    public long currentTrackPosition() {
        return currentTrackPosition;
    }

    public void setCurrentTrackPosition(long position) {
        currentTrackPosition = position;
    }

    // The first queued track is one a station or share interrupted, which shuffle does not skip.
    public boolean queueResumes() {
        return queueResumes;
    }

    public void setQueueResumes(boolean resumes) {
        queueResumes = resumes;
    }

    public List<String> queueData() {
        return queueData;
    }

    public void setQueueData(List<String> data) {
        queueData.clear();
        queueData.addAll(data);
    }

    public int volume() {
        return volume;
    }

    // Each setter below answers whether the value changed, which the block then saves and sends.
    public boolean setVolume(int volume) {
        int clamped = clampVolume(volume);
        if (this.volume == clamped) return false;
        this.volume = clamped;
        return true;
    }

    public int loopMode() {
        return loopMode;
    }

    public boolean setLoopMode(int loopMode) {
        if (this.loopMode == loopMode) return false;
        this.loopMode = loopMode;
        return true;
    }

    public boolean shuffle() {
        return shuffle;
    }

    public boolean setShuffle(boolean shuffle) {
        if (this.shuffle == shuffle) return false;
        this.shuffle = shuffle;
        return true;
    }

    public boolean locked() {
        return locked;
    }

    public boolean setLocked(boolean locked) {
        if (this.locked == locked) return false;
        this.locked = locked;
        return true;
    }

    public boolean levelling() {
        return levelling;
    }

    public boolean setLevelling(boolean levelling) {
        if (this.levelling == levelling) return false;
        this.levelling = levelling;
        return true;
    }

    @Nullable
    public String audioLanguage() {
        return audioLanguage;
    }

    public boolean setAudioLanguage(@Nullable String language) {
        String tag = AudioChoice.languageTag(language);
        if (Objects.equals(audioLanguage, tag)) return false;
        audioLanguage = tag;
        return true;
    }

    public SubtitleChoice.Memory audioChoices() {
        return audioChoices;
    }

    @Nullable
    public UUID ownerUUID() {
        return ownerUUID;
    }

    public void setOwnerUUID(@Nullable UUID uuid) {
        ownerUUID = uuid;
    }
}
