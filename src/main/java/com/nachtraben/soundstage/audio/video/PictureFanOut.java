package com.nachtraben.soundstage.audio.video;

import com.nachtraben.soundstage.core.video.MediaProbe;
import com.nachtraben.soundstage.core.video.NoPictureReason;
import com.nachtraben.soundstage.core.video.Passthrough;
import com.nachtraben.soundstage.core.video.PictureAdmission;
import com.nachtraben.soundstage.core.video.PicturePressure;
import com.nachtraben.soundstage.core.video.PictureSize;
import com.nachtraben.soundstage.core.video.SlowRetry;
import com.nachtraben.soundstage.core.video.SurroundBuffer;
import com.nachtraben.soundstage.core.video.VideoAccessUnit;
import com.nachtraben.soundstage.core.video.VideoCodec;
import com.nachtraben.soundstage.core.video.VideoStream;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

// One picture on many receivers' displays: one source track makes it, once, and each member receiver's own relay sends
// it to that receiver's viewers, each picture moved onto that receiver's timeline by where it plays the shared sound.
public final class PictureFanOut implements VideoSink {
    private static final int NONE = Integer.MIN_VALUE;
    private static final long UNHEARD = Long.MIN_VALUE;

    public final class Member {
        private VideoSink sink;
        private volatile long offsetMillis = UNHEARD;
        private volatile PictureSize.Target target;
        private int begun = NONE;

        // This member's receiver plays the source's sound from sourceMillis at its own timecode playedMillis.
        public void heard(long playedMillis, long sourceMillis) {
            offsetMillis = playedMillis - sourceMillis;
        }

        // The relay of this member's receiver takes the picture to its displays, or no longer does (null).
        public void sink(@Nullable VideoSink value) {
            boolean heldPlace;
            synchronized (PictureFanOut.this) {
                heldPlace = sink != null && sink == holder;
                if (heldPlace) holder = null;
                sink = value;
                begun = NONE;
                if (value != null) catchUp(value);
            }
            if (heldPlace) handOver();
        }

        public void target(PictureSize.Target value) {
            target = value;
            retarget();
        }

        public void leave() {
            sink(null);
            members.remove(this);
            retarget();
        }
    }

    private final List<Member> members = new CopyOnWriteArrayList<>();
    private final BooleanSupplier paused;
    private final Consumer<PictureSize.Target> sourceTarget;
    private int generation = NONE;
    private long startMillis;
    private Consumer<VideoSink> form;
    private boolean parked;
    private SubtitleSource subtitles;
    private NoPictureReason abandoned;
    private VideoSink holder;
    private volatile PicturePressure.Wish placeWish;

    // paused: whether the source is paused; sourceTarget: how large the source should make its picture.
    public PictureFanOut(BooleanSupplier paused, Consumer<PictureSize.Target> sourceTarget) {
        this.paused = paused;
        this.sourceTarget = sourceTarget;
    }

    public Member member() {
        Member member = new Member();
        members.add(member);
        return member;
    }

    // A member that comes in late is told what the others were: how the picture is sent, its captions, a giving up.
    private void catchUp(VideoSink sink) {
        if (form != null) form.accept(sink);
        sink.parked(parked);
        if (subtitles != null) sink.subtitleSource(subtitles);
        if (abandoned != null) sink.abandon(abandoned);
    }

    // A member reaches the run that is on once its sound has been heard, so its pictures land on its own timeline.
    private void open(Member member) {
        if (member.sink == null || member.offsetMillis == UNHEARD || generation == NONE || member.begun == generation) {
            return;
        }
        if (!member.sink.wantsPicture()) return;
        member.sink.begin(generation, startMillis + member.offsetMillis);
        member.begun = generation;
    }

    private synchronized List<VideoSink> sinks() {
        List<VideoSink> sinks = new ArrayList<>();
        for (Member member : members) {
            if (member.sink != null) sinks.add(member.sink);
        }
        return sinks;
    }

    // The member whose relay asks for the copy's place and its sizes: the first that shows the picture.
    private @Nullable VideoSink lead() {
        List<VideoSink> sinks = sinks();
        for (VideoSink sink : sinks) if (sink.wantsPicture() && sink.hasScreens()) return sink;
        return sinks.isEmpty() ? null : sinks.get(0);
    }

    private void retarget() {
        sourceTarget.accept(target());
    }

    // How large the source makes its one picture: for every member's displays together.
    public PictureSize.Target target() {
        Set<PictureSize.Display> displays = new LinkedHashSet<>();
        boolean known = false;
        for (Member member : members) {
            PictureSize.Target target = member.target;
            if (target == null || !target.known()) continue;
            known = true;
            displays.addAll(target.displays());
        }
        return known ? PictureSize.Target.of(List.copyOf(displays)) : PictureSize.Target.UNKNOWN;
    }

    // The member that held the source's place went: the next one asks for it, so the one copy keeps a place.
    private void handOver() {
        PicturePressure.Wish wish = placeWish;
        VideoSink next = lead();
        if (wish == null || next == null) return;
        if (next.askPicturePlace(wish).admitted()) hold(next, wish);
    }

    // The one copy holds one place: a member that takes it over lets the last holder's place go.
    private void hold(VideoSink sink, PicturePressure.Wish wish) {
        VideoSink was;
        synchronized (this) {
            was = holder;
            holder = sink;
            placeWish = wish;
        }
        if (was != null && was != sink) was.releasePicturePlace();
    }

    @Override
    public synchronized void begin(int generation, long startMillis) {
        this.generation = generation;
        this.startMillis = startMillis;
        abandoned = null;
        for (Member member : members) {
            member.begun = NONE;
            open(member);
        }
    }

    @Override
    public void accept(int generation, long ptsMillis, VideoAccessUnit unit) {
        boolean heldPlace = false;
        synchronized (this) {
            if (generation != this.generation) return;
            for (Member member : members) {
                // A receiver whose picture was turned off is told so once, and shown it again when it is back on.
                if (member.begun == generation && !member.sink.wantsPicture()) {
                    heldPlace |= member.sink == holder;
                    if (member.sink == holder) holder = null;
                    member.sink.abandon(NoPictureReason.NONE);
                    member.begun = NONE;
                    continue;
                }
                open(member);
                if (member.begun == generation) member.sink.accept(generation, ptsMillis + member.offsetMillis, unit);
            }
        }
        if (heldPlace) handOver();
    }

    @Override
    public synchronized void end(int generation) {
        for (Member member : members) {
            if (member.begun == generation && member.sink != null) member.sink.end(generation);
            member.begun = NONE;
        }
        if (generation == this.generation) this.generation = NONE;
    }

    @Override
    public Passthrough.Decision passthrough(MediaProbe probe, boolean outsideTs) {
        Passthrough.Decision passed = null;
        Passthrough.Decision copied = null;
        for (VideoSink sink : sinks()) {
            Passthrough.Decision decision = sink.passthrough(probe, outsideTs);
            if (!decision.pass() && copied == null) copied = decision;
            if (decision.pass() && passed == null) passed = decision;
        }
        if (copied != null) return copied;
        return passed != null ? passed : VideoSink.super.passthrough(probe, outsideTs);
    }

    @Override
    public synchronized void passingThrough(@Nullable VideoStream stream, int width, int height) {
        form = sink -> sink.passingThrough(stream, width, height);
        for (Member member : members) if (member.sink != null) member.sink.passingThrough(stream, width, height);
    }

    @Override
    public synchronized void parked(boolean value) {
        parked = value;
        for (Member member : members) if (member.sink != null) member.sink.parked(value);
    }

    @Override
    public synchronized void copying(VideoStream stream, int width, int height) {
        form = sink -> sink.copying(stream, width, height);
        for (Member member : members) if (member.sink != null) member.sink.copying(stream, width, height);
    }

    @Override
    public long bandwidthKbps() {
        long least = 0;
        for (VideoSink sink : sinks()) {
            long kbps = sink.bandwidthKbps();
            if (kbps > 0 && (least == 0 || kbps < least)) least = kbps;
        }
        return least;
    }

    @Override
    public Set<VideoCodec> watchersShow(int width, int height) {
        Set<VideoCodec> shown = EnumSet.allOf(VideoCodec.class);
        for (VideoSink sink : sinks()) shown.retainAll(sink.watchersShow(width, height));
        return shown;
    }

    @Override
    public boolean watchersShow(VideoStream stream, int width, int height) {
        for (VideoSink sink : sinks()) if (!sink.watchersShow(stream, width, height)) return false;
        return true;
    }

    @Override
    public boolean watchersPlaySmoothly(VideoCodec codec, int width, int height, double fps) {
        for (VideoSink sink : sinks()) if (!sink.watchersPlaySmoothly(codec, width, height, fps)) return false;
        return true;
    }

    @Override
    public void abandon() {
        abandon(NoPictureReason.NONE);
    }

    @Override
    public synchronized void abandon(NoPictureReason reason) {
        abandoned = reason;
        placeWish = null;
        holder = null;
        for (Member member : members) if (member.sink != null) member.sink.abandon(reason);
    }

    @Override
    public boolean paused() {
        return paused.getAsBoolean();
    }

    @Override
    public long panelKey() {
        VideoSink lead = lead();
        return lead == null ? VideoSink.super.panelKey() : lead.panelKey();
    }

    @Override
    public Object panelOwner() {
        VideoSink lead = lead();
        return lead == null ? VideoSink.super.panelOwner() : lead.panelOwner();
    }

    @Override
    public String panelTitle() {
        VideoSink lead = lead();
        return lead == null ? VideoSink.super.panelTitle() : lead.panelTitle();
    }

    @Override
    public boolean hasScreens() {
        for (VideoSink sink : sinks()) if (sink.hasScreens()) return true;
        return false;
    }

    @Override
    public boolean wantsPicture() {
        for (VideoSink sink : sinks()) if (sink.wantsPicture()) return true;
        return false;
    }

    // The one copy stops only when no member receiver's displays are watched.
    @Override
    public boolean unwatched() {
        List<VideoSink> sinks = sinks();
        for (VideoSink sink : sinks) if (!sink.unwatched()) return false;
        return !sinks.isEmpty();
    }

    @Override
    public boolean watched() {
        for (VideoSink sink : sinks()) if (sink.watched()) return true;
        return false;
    }

    // The one copy takes one place, the first member's, as one receiver's copy would.
    @Override
    public PictureAdmission.Answer askPicturePlace(PicturePressure.Wish wish) {
        VideoSink lead = lead();
        if (lead == null) return new PictureAdmission.Answer(PictureAdmission.Kind.GONE, null);
        PictureAdmission.Answer answer = lead.askPicturePlace(wish);
        if (answer.admitted()) hold(lead, wish);
        return answer;
    }

    @Override
    public synchronized long pictureAdmittedNanos() {
        return holder == null ? 0 : holder.pictureAdmittedNanos();
    }

    @Override
    public void releasePicturePlace() {
        VideoSink held;
        synchronized (this) {
            held = holder;
            holder = null;
            placeWish = null;
        }
        if (held != null) held.releasePicturePlace();
    }

    @Override
    public int rememberedStep() {
        VideoSink lead = lead();
        return lead == null ? VideoSink.super.rememberedStep() : lead.rememberedStep();
    }

    @Override
    public void stepped(int height) {
        VideoSink lead = lead();
        if (lead != null) lead.stepped(height);
    }

    @Override
    public SlowRetry pictureRetry() {
        VideoSink lead = lead();
        return lead == null ? VideoSink.super.pictureRetry() : lead.pictureRetry();
    }

    // A broadcast's sound is stereo: its members play the packets it made, so none reads 5.1 from the source.
    @Override
    public SurroundBuffer surround() {
        return null;
    }

    @Override
    public synchronized void subtitleSource(SubtitleSource source) {
        subtitles = source;
        for (Member member : members) if (member.sink != null) member.sink.subtitleSource(source);
    }
}
