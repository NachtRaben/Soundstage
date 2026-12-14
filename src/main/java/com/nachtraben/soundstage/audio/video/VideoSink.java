package com.nachtraben.soundstage.audio.video;

import com.nachtraben.soundstage.core.video.NoPictureReason;
import com.nachtraben.soundstage.core.video.PictureAdmission;
import com.nachtraben.soundstage.core.video.PicturePressure;
import com.nachtraben.soundstage.core.video.SlowRetry;
import com.nachtraben.soundstage.core.video.SurroundBuffer;
import com.nachtraben.soundstage.core.video.VideoAccessUnit;
import com.nachtraben.soundstage.core.video.MediaProbe;
import com.nachtraben.soundstage.core.video.Passthrough;
import com.nachtraben.soundstage.core.video.VideoStream;
import com.nachtraben.soundstage.core.video.VideoCodec;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.Set;

public interface VideoSink {
    void begin(int generation, long startMillis);

    void accept(int generation, long ptsMillis, VideoAccessUnit unit);

    void end(int generation);

    default Passthrough.Decision passthrough(MediaProbe probe) {
        return passthrough(probe, false);
    }

    // `outsideTs` is whether the source can send a picture beside its sound, as AV1 and VP9 must be.
    default Passthrough.Decision passthrough(MediaProbe probe, boolean outsideTs) {
        return Passthrough.Decision.copy("nothing shows its picture");
    }

    default void passingThrough(@Nullable VideoStream stream, int width, int height) {
    }

    // A copy is being made in this stream at this size, which the start of its pictures names.
    default void copying(VideoStream stream, int width, int height) {
    }

    // The run makes no picture until someone watches, so nothing waits for its first keyframe.
    default void parked(boolean parked) {
    }

    // What each viewer may be sent of this picture, in kilobits a second: a player's limit or a share of the server's
    // upload cap. 0 sets none.
    default long bandwidthKbps() {
        return 0;
    }

    // The codecs every watcher that reported what it decodes can show at this size, 8-bit SDR.
    default Set<VideoCodec> watchersShow(int width, int height) {
        return EnumSet.allOf(VideoCodec.class);
    }

    // Whether every watcher that reported shows this stream at this size.
    default boolean watchersShow(VideoStream stream, int width, int height) {
        return true;
    }

    // Whether every watcher that reported decodes this picture in time at its size and rate, 8-bit SDR.
    default boolean watchersPlaySmoothly(VideoCodec codec, int width, int height, double fps) {
        return true;
    }

    default void abandon() {
    }

    // Gives the picture up and says why, for the card that takes its place.
    default void abandon(NoPictureReason reason) {
        abandon();
    }

    default boolean paused() {
        return false;
    }

    // Which receiver this is (its position, packed) and what it plays, for an operator's list of what runs.
    default long panelKey() {
        return 0;
    }

    // The relay this sink feeds, so the operators' views match a run to its receiver in its own dimension.
    default Object panelOwner() {
        return null;
    }

    default String panelTitle() {
        return "";
    }

    default boolean hasScreens() {
        return true;
    }

    default boolean wantsPicture() {
        return true;
    }

    // Nobody has been sent this picture for five minutes, so a copy of it can stop.
    default boolean unwatched() {
        return false;
    }

    // Some player has watched this picture long enough to decide its form.
    default boolean watched() {
        return !unwatched();
    }

    default PictureAdmission.Answer askPicturePlace(PicturePressure.Wish wish) {
        return new PictureAdmission.Answer(PictureAdmission.Kind.ADMITTED, null);
    }

    default long pictureAdmittedNanos() {
        return 0;
    }

    default void releasePicturePlace() {
    }

    default int rememberedStep() {
        return 0;
    }

    default void stepped(int height) {
    }

    // The schedule a picture given up for falling behind tries again on, read once a track is given this sink. A sink
    // that keeps none across a replay gives each track its own.
    default SlowRetry pictureRetry() {
        return new SlowRetry();
    }

    default SurroundBuffer surround() {
        return null;
    }

    // A sink with no viewers of its own has nobody to read subtitles for.
    default void subtitleSource(SubtitleSource source) {
    }
}
