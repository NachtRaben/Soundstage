package com.nachtraben.soundstage.core;

import java.util.ArrayList;
import java.util.List;

public final class ContextAttributes {
    public static final int ALC_HRTF_SOFT = 0x1992;
    public static final int ALC_HRTF_ID_SOFT = 0x1996;
    public static final int ALC_OUTPUT_LIMITER_SOFT = 0x199A;

    private ContextAttributes() {
    }

    // Appends to the game's or another mod's list instead of replacing it, so their entries survive.
    public static int[] merge(int[] incoming, boolean hrtfOffered, boolean hrtf) {
        List<int[]> pairs = new ArrayList<>();
        for (int i = 0; incoming != null && i + 1 < incoming.length && incoming[i] != 0; i += 2) {
            setPair(pairs, incoming[i], incoming[i + 1]);
        }
        if (hrtfOffered) {
            setPair(pairs, ALC_HRTF_SOFT, hrtf ? 1 : 0);
            setPair(pairs, ALC_HRTF_ID_SOFT, 0);
        }
        setPair(pairs, ALC_OUTPUT_LIMITER_SOFT, 1);
        int[] merged = new int[pairs.size() * 2 + 1];
        for (int i = 0; i < pairs.size(); i++) {
            merged[i * 2] = pairs.get(i)[0];
            merged[i * 2 + 1] = pairs.get(i)[1];
        }
        return merged;
    }

    private static void setPair(List<int[]> pairs, int key, int value) {
        for (int[] pair : pairs) {
            if (pair[0] == key) {
                pair[1] = value;
                return;
            }
        }
        pairs.add(new int[] {key, value});
    }
}
