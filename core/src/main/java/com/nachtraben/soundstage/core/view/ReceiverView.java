package com.nachtraben.soundstage.core.view;

import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.LockRule;
import com.nachtraben.soundstage.core.PlayState;
import com.nachtraben.soundstage.core.dsp.SpeakerCrossovers;
import com.nachtraben.soundstage.core.video.AudioChoice;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

// What a receiver's page shows, as the server last sent it: in parts, so a change sends only the parts it moved.
public record ReceiverView(Controls controls, Track track, List<QueueRow> queue, List<Member> members,
                           Displays displays) {
    public static final int CONTROLS = 1;
    public static final int TRACK = 2;
    public static final int QUEUE = 4;
    public static final int MEMBERS = 8;
    public static final int DISPLAYS = 16;
    public static final int ALL = CONTROLS | TRACK | QUEUE | MEMBERS | DISPLAYS;
    // A playing track's position moves on by itself and the page runs it on; only a step past this is a change.
    public static final long DRIFT_MILLIS = 1500;

    public static final ReceiverView EMPTY = new ReceiverView(Controls.DEFAULT, Track.NONE, List.of(), List.of(),
            Displays.NONE);

    public ReceiverView {
        controls = Objects.requireNonNull(controls);
        track = Objects.requireNonNull(track);
        queue = List.copyOf(queue);
        members = List.copyOf(members);
        displays = Objects.requireNonNull(displays);
    }

    // browse is whether the Library can be opened, playing the receiver's own latch the remote shows; a receiver
    // nobody placed has no one it belongs to.
    public record Controls(int volume, int loopMode, boolean shuffle, boolean locked, UUID owner, boolean picture,
                           boolean levelling, int crossoverHz, boolean browse, boolean playing) {
        public static final Controls DEFAULT = new Controls(50, 0, false, false, null, true, false,
                SpeakerCrossovers.DEFAULT_HZ, true, false);

        public boolean mayControl(UUID player, boolean operator) {
            return LockRule.mayControl(locked, owner, player, operator);
        }

        public boolean mayToggleLock(UUID player, boolean operator) {
            return LockRule.mayToggle(owner, player, operator);
        }

        public boolean owns(UUID player) {
            return owner != null && owner.equals(player);
        }
    }

    // position and duration in milliseconds, a duration of 0 or less being a live stream; seeks counts the seeks taken.
    public record Track(String title, String artist, String thumbnail, PlayState state, long position, long duration,
                        int seeks, AudioChoice.Offer audio) {
        public static final Track NONE = new Track("", "", "", PlayState.PAUSED, 0, 0, 0, null);

        public Track {
            title = title == null ? "" : title;
            artist = artist == null ? "" : artist;
            thumbnail = thumbnail == null ? "" : thumbnail;
            state = state == null ? PlayState.PAUSED : state;
        }

        // Where it is heard elapsed milliseconds after this was taken, as the page runs it on.
        public long positionAfter(long elapsedMillis) {
            long at = position + (state == PlayState.PLAYING ? Math.max(0, elapsedMillis) : 0);
            return duration > 0 ? Math.min(at, duration) : at;
        }

        public boolean sameAs(Track now, long elapsedMillis) {
            return title.equals(now.title) && artist.equals(now.artist) && thumbnail.equals(now.thumbnail)
                    && state == now.state && duration == now.duration && seeks == now.seeks
                    && Objects.equals(audio, now.audio)
                    && Math.abs(now.position - positionAfter(elapsedMillis)) <= DRIFT_MILLIS;
        }
    }

    // One queued track as the page lists it.
    public record QueueRow(long id, String title, String artist, long durationMillis) {
        public QueueRow {
            title = title == null ? "" : title;
            artist = artist == null ? "" : artist;
        }
    }

    // A linked speaker by its packed block position; kind is its kind's name, empty while the server has not read it.
    public record Member(long pos, String kind, ChannelMode channel) {
        public Member {
            kind = kind == null ? "" : kind;
            channel = channel == null ? ChannelMode.MONO : channel;
        }
    }

    // A display by its anchor's packed position, its size in screens, the way it faces and whether it fills.
    public record Wall(long anchor, int width, int height, int facing, boolean fill) {
        // The game's own order of directions, which the facing indexes.
        public static final List<String> FACINGS = List.of("down", "up", "north", "south", "west", "east");

        public String facingName() {
            return facing >= 0 && facing < FACINGS.size() ? FACINGS.get(facing) : FACINGS.get(2);
        }
    }

    // unloaded counts the linked screens the server could not lay out, their chunks not being loaded.
    public record Displays(List<Wall> walls, int unloaded) {
        public static final Displays NONE = new Displays(List.of(), 0);

        public Displays {
            walls = List.copyOf(walls);
        }
    }

    // This view with the given parts taken from another.
    public ReceiverView with(int sections, ReceiverView from) {
        if ((sections & ALL) == 0) return this;
        return new ReceiverView(
                (sections & CONTROLS) != 0 ? from.controls : controls,
                (sections & TRACK) != 0 ? from.track : track,
                (sections & QUEUE) != 0 ? from.queue : queue,
                (sections & MEMBERS) != 0 ? from.members : members,
                (sections & DISPLAYS) != 0 ? from.displays : displays);
    }

    // The parts of now that differ from sent; the track is sent elapsedMillis ago and judged as the page runs it on.
    public static int changed(ReceiverView sent, ReceiverView now, long elapsedMillis) {
        int out = 0;
        if (!sent.controls.equals(now.controls)) out |= CONTROLS;
        if (!sent.track.sameAs(now.track, elapsedMillis)) out |= TRACK;
        if (!sent.queue.equals(now.queue)) out |= QUEUE;
        if (!sent.members.equals(now.members)) out |= MEMBERS;
        if (!sent.displays.equals(now.displays)) out |= DISPLAYS;
        return out;
    }
}
