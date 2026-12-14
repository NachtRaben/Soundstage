package com.nachtraben.soundstage.core.link;

import com.nachtraben.soundstage.core.acoustics.VoiceRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// A listener's receivers as its VoiceBudget voices them, each heard alike by all its speakers: one voice to each the
// rules assure, then every speaker loudest first until the slots fill; one already sent ranks the steal margin louder.
public final class Admission<K> {
    private final VoiceRules rules;
    private final int slots;
    private final double stealDb;
    private final List<K> keys = new ArrayList<>();
    private double[] rankDb = new double[16];
    private int[] voices = new int[16];
    private int[] order = new int[16];
    private Set<K> admitted = new HashSet<>();

    // The rules' slots are the voices a listener's engine has for speakers when it gives Soundstage its whole pool.
    public Admission(VoiceRules rules) {
        this.rules = rules;
        this.slots = rules.slots();
        this.stealDb = rules.stealMarginDb();
    }

    // Starts a round of offers.
    public void clear() {
        keys.clear();
    }

    // A receiver this listener could be sent: heardDb over its floors here, and the speakers it would voice.
    public void offer(K key, double heardDb, int voices) {
        if (!(heardDb > Double.NEGATIVE_INFINITY)) return;
        int n = keys.size();
        if (n == rankDb.length) {
            rankDb = Arrays.copyOf(rankDb, 2 * n);
            this.voices = Arrays.copyOf(this.voices, 2 * n);
            order = Arrays.copyOf(order, 2 * n);
        }
        keys.add(key);
        rankDb[n] = heardDb + (admitted.contains(key) ? stealDb : 0.0);
        this.voices[n] = voices;
        order[n] = n;
    }

    // Ranks this round's offers; the receivers admitted, kept for the next round.
    public Set<K> decide() {
        int n = keys.size();
        for (int i = 1; i < n; i++) {
            int held = order[i];
            int j = i;
            while (j > 0 && rankDb[order[j - 1]] < rankDb[held]) {
                order[j] = order[j - 1];
                j--;
            }
            order[j] = held;
        }
        Set<K> next = new HashSet<>();
        int used = 0;
        int i = 0;
        // The assured are the loudest, so they lead the order; their other speakers then fill before any quieter one.
        for (; i < n && i < slots && rules.assures(rankDb[order[i]]); i++) {
            next.add(keys.get(order[i]));
            used += voices[order[i]];
        }
        for (; i < n && used < slots; i++) {
            next.add(keys.get(order[i]));
            used += voices[order[i]];
        }
        admitted = next;
        return next;
    }

    public Set<K> admitted() {
        return admitted;
    }
}
