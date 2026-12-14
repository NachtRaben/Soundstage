package com.nachtraben.soundstage.core.hive365;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

// This player's own votes, by song and by DJ, held in memory only: what the vote buttons show for them.
public final class VoteBook {
    public static final int MAX_MARKS = 64;

    public enum State {
        IDLE,
        SENDING,
        VOTED,
        // Nothing more can be sent here: the other button of a voted song, or a vote the station already had.
        LOCKED
    }

    public record Mark(StationVote vote, State state, long at) {}

    // The station's own song list may lag this game's feed by a moment after a change.
    public static final long CHANGE_GRACE_MILLIS = 20_000;

    private String lastDjKey;
    private String lastSongKey;
    private long songChangedAt;

    private final Map<String, Mark> marks = new LinkedHashMap<>(16, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Mark> eldest) {
            return size() > MAX_MARKS;
        }
    };

    public static String key(StationNowPlaying np, StationVote vote) {
        if (np == null || vote == null) return null;
        if (vote.forSong()) {
            String song = !np.songId().isEmpty() ? np.songId()
                    : np.title().isEmpty() ? "" : np.title() + "\n" + np.artist();
            return song.isEmpty() ? null : np.stationId() + "|song|" + song;
        }
        // The station rates whoever is on air, AutoDJ's character included, so a live flag does not gate this.
        return np.dj().isEmpty() ? null : np.stationId() + "|dj|" + np.dj().toLowerCase(Locale.ROOT);
    }

    // The station takes one rating per streamer, so a streamer coming back after another starts clean.
    private void observe(StationNowPlaying np) {
        String now = key(np, StationVote.DJFTW);
        if (now == null || now.equals(lastDjKey)) return;
        if (lastDjKey != null) marks.remove(lastDjKey);
        lastDjKey = now;
    }

    private void observeSong(StationNowPlaying np, long now) {
        String song = key(np, StationVote.CHOON);
        if (song == null || song.equals(lastSongKey)) return;
        if (lastSongKey != null) songChangedAt = now;
        lastSongKey = song;
    }

    // A song takes one vote, Choon or Poon, so a cast one leaves the other with nothing to send.
    public synchronized boolean mayPress(StationNowPlaying np, StationVote vote, long now) {
        observe(np);
        observeSong(np, now);
        return key(np, vote) != null && !marks.containsKey(key(np, vote));
    }

    public synchronized String sending(StationNowPlaying np, StationVote vote, long now) {
        observe(np);
        observeSong(np, now);
        String key = key(np, vote);
        if (key == null) return null;
        marks.put(key, new Mark(vote, State.SENDING, now));
        return key;
    }

    public synchronized void answered(String key, VoteOutcome outcome, long now) {
        Mark m = key == null ? null : marks.get(key);
        if (m == null || m.state() != State.SENDING) return;
        switch (outcome) {
            case VOTED -> marks.put(key, new Mark(m.vote(), State.VOTED, now));
            // A 429 just after the song changed may be the station still holding the last song's list: stay pressable.
            case COUNTED -> {
                if (key.equals(lastSongKey) && songChangedAt > 0 && now - songChangedAt < CHANGE_GRACE_MILLIS) {
                    marks.remove(key);
                } else {
                    marks.put(key, new Mark(m.vote(), State.LOCKED, now));
                }
            }
            default -> marks.remove(key);
        }
    }

    // What one button shows. A failed or uncounted vote leaves no mark, so the button is plain again at once.
    public synchronized State look(StationNowPlaying np, StationVote vote, long now) {
        observe(np);
        observeSong(np, now);
        String key = key(np, vote);
        Mark m = key == null ? null : marks.get(key);
        if (m == null) return State.IDLE;
        return m.vote() != vote ? State.LOCKED : m.state();
    }

    public synchronized Mark mark(StationNowPlaying np, StationVote vote) {
        String key = key(np, vote);
        return key == null ? null : marks.get(key);
    }

    public synchronized void clear() {
        marks.clear();
    }
}
