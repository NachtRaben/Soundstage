package com.nachtraben.soundstage.core.acoustics;

import com.nachtraben.soundstage.core.acoustics.AcousticsPlanner.Speaker;

// Which declared speakers of every receiver heard hold a sound-engine voice: at least one per receiver in reach, the
// rest to the loudest margin over hearing, taken from a quieter one only after beating it as the rules say.
public final class VoiceBudget {
    private final VoiceRules rules;
    private int[] order = new int[0];
    private int[] voicesOf = new int[0];
    private boolean[] lacking = new boolean[0];

    public VoiceBudget(VoiceRules rules) {
        this.rules = rules;
    }

    // frozen[r]: no new voice, as its group plays and the engine can't start one in step. whole[r]: voices are chosen
    // as the group starts. idle[r] (or null): it plays nothing, so it holds no voice and its speakers aren't ranked.
    public void choose(Speaker[] speakers, int count, boolean[] frozen, boolean[] whole, boolean[] idle, int receivers,
                       int slots) {
        ensure(count, receivers);
        int used = release(speakers, count, whole, idle, receivers);
        int candidates = rank(speakers, count, frozen, whole, idle);
        used = guarantee(speakers, count, candidates, receivers, used, slots);
        used = fill(speakers, candidates, used, slots);
        if (used >= slots) challenge(speakers, count, candidates);
    }

    private void ensure(int count, int receivers) {
        if (order.length < count) order = new int[Math.max(count, order.length * 2)];
        if (voicesOf.length < receivers) {
            int size = Math.max(receivers, voicesOf.length * 2);
            voicesOf = new int[size];
            lacking = new boolean[size];
        }
    }

    // Fades run down, and a speaker past its reach lets its voice go at once: its fade has silenced it there.
    // A whole-group receiver keeps it, since the fade already silences that speaker.
    private int release(Speaker[] speakers, int count, boolean[] whole, boolean[] idle, int receivers) {
        for (int r = 0; r < receivers; r++) {
            voicesOf[r] = 0;
            lacking[r] = false;
        }
        int used = 0;
        for (int i = 0; i < count; i++) {
            Speaker s = speakers[i];
            if (isIdle(idle, s.receiver)) {
                if (s.voiced) s.voicedBeforeIdle = true;
                s.voiced = false;
                s.fadeTicks = 0;
                continue;
            }
            if (s.fadeTicks > 0 && --s.fadeTicks == 0) s.voiced = false;
            if (s.voiced && s.fadeTicks == 0 && !s.inReach && !whole[s.receiver]) s.voiced = false;
            if (!s.voiced) continue;
            used++;
            if (s.fadeTicks == 0) voicesOf[s.receiver]++;
        }
        for (int i = 0; i < count; i++) {
            Speaker s = speakers[i];
            if (!s.voiced && (s.inReach || whole[s.receiver]) && voicesOf[s.receiver] == 0
                    && !isIdle(idle, s.receiver)) {
                lacking[s.receiver] = true;
            }
        }
        return used;
    }

    private static boolean isIdle(boolean[] idle, int receiver) {
        return idle != null && idle[receiver];
    }

    // The unvoiced speakers in reach (any, for a whole-group receiver) that may take a voice, loudest first.
    private int rank(Speaker[] speakers, int count, boolean[] frozen, boolean[] whole, boolean[] idle) {
        int n = 0;
        for (int i = 0; i < count; i++) {
            Speaker s = speakers[i];
            // A voice let go while idle is no new one: the voices kept for the packets name it, and they may already
            // have started its group again, which would freeze it out and stop that group a tick after it started.
            boolean returning = s.voicedBeforeIdle;
            if (!isIdle(idle, s.receiver)) s.voicedBeforeIdle = false;
            if (s.voiced || !(s.inReach || whole[s.receiver]) || (frozen[s.receiver] && !returning)
                    || isIdle(idle, s.receiver)) {
                s.challengeTicks = 0;
                continue;
            }
            order[n++] = i;
        }
        for (int gap = n / 2; gap > 0; gap /= 2) {
            for (int i = gap; i < n; i++) {
                int held = order[i];
                float level = speakers[held].heard;
                int j = i;
                while (j >= gap && speakers[order[j - gap]].heard < level) {
                    order[j] = order[j - gap];
                    j -= gap;
                }
                order[j] = held;
            }
        }
        return n;
    }

    // A receiver with nothing voiced, heard well enough, gets its loudest speaker: a free slot, or one fading out of a
    // richer receiver.
    private int guarantee(Speaker[] speakers, int count, int candidates, int receivers, int used, int slots) {
        int fading = 0;
        for (int i = 0; i < count; i++) {
            if (speakers[i].voiced && speakers[i].fadeTicks > 0) fading++;
        }
        for (int c = 0; c < candidates; c++) {
            Speaker s = speakers[order[c]];
            if (!lacking[s.receiver] || s.voiced || !rules.assures(s.heard)) continue;
            lacking[s.receiver] = false;
            if (used < slots) {
                voice(s);
                used++;
            } else if (fading-- <= 0) {
                Speaker victim = quietestVoiced(speakers, count, -1);
                if (victim != null) fade(victim);
            }
        }
        return used;
    }

    private int fill(Speaker[] speakers, int candidates, int used, int slots) {
        for (int c = 0; c < candidates && used < slots; c++) {
            Speaker s = speakers[order[c]];
            if (s.voiced) continue;
            voice(s);
            used++;
        }
        return used;
    }

    // The loudest speaker left without a voice against the quietest holding one.
    private void challenge(Speaker[] speakers, int count, int candidates) {
        Speaker challenger = null;
        for (int c = 0; c < candidates; c++) {
            Speaker s = speakers[order[c]];
            if (s.voiced) continue;
            if (challenger == null) challenger = s;
            else s.challengeTicks = 0;
        }
        if (challenger == null) return;
        Speaker victim = quietestVoiced(speakers, count, challenger.receiver);
        if (victim == null || challenger.heard < victim.heard + rules.stealMarginDb()) {
            challenger.challengeTicks = 0;
            return;
        }
        if (++challenger.challengeTicks < rules.stealTicks()) return;
        challenger.challengeTicks = 0;
        fade(victim);
    }

    // Never a receiver's last voice, unless the speaker taking it plays for the same receiver.
    private Speaker quietestVoiced(Speaker[] speakers, int count, int sameReceiver) {
        Speaker quietest = null;
        for (int i = 0; i < count; i++) {
            Speaker s = speakers[i];
            if (!s.voiced || s.fadeTicks > 0) continue;
            if (voicesOf[s.receiver] < 2 && s.receiver != sameReceiver) continue;
            if (quietest == null || s.heard < quietest.heard) quietest = s;
        }
        return quietest;
    }

    private void voice(Speaker s) {
        s.voiced = true;
        s.fadeTicks = 0;
        s.challengeTicks = 0;
        voicesOf[s.receiver]++;
    }

    private void fade(Speaker s) {
        s.fadeTicks = rules.fadeTicks();
        voicesOf[s.receiver]--;
    }
}
