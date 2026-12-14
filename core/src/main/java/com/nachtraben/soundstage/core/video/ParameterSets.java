package com.nachtraben.soundstage.core.video;

import java.io.ByteArrayOutputStream;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public final class ParameterSets {

    private static final int MAX_SET_BYTES = 4096;
    private static final int MAX_ID = 255;

    // Keyed by NAL type and the set's own id, so a stream using several ids keeps each.
    private final Map<Integer, byte[]> latest = new LinkedHashMap<>();

    public synchronized void clear() {
        latest.clear();
    }

    public synchronized byte[] complete(byte[] annexB, VideoCodec codec, boolean keyframe) {
        // An AV1 or VP9 unit has no start codes to read, and carries its own headers.
        if (codec == VideoCodec.AV1 || codec == VideoCodec.VP9) return annexB;
        Set<Integer> seen = new HashSet<>();
        int start = -1;
        int startType = -1;
        for (int i = 0; i + 3 <= annexB.length; i++) {
            if (annexB[i] != 0 || annexB[i + 1] != 0 || annexB[i + 2] != 1 || i + 3 >= annexB.length) continue;
            if (start >= 0) remember(annexB, start, i, startType, codec, seen);
            start = i + 3;
            startType = type(annexB[start] & 0xff, codec);
            i += 2;
        }
        if (start >= 0) remember(annexB, start, annexB.length, startType, codec, seen);
        if (!keyframe) return annexB;
        int[] needed = codec == VideoCodec.HEVC ? new int[]{32, 33, 34} : new int[]{7, 8};
        ByteArrayOutputStream missing = null;
        for (int type : needed) {
            for (Map.Entry<Integer, byte[]> kept : latest.entrySet()) {
                if ((kept.getKey() >> 16) != type || seen.contains(kept.getKey())) continue;
                if (missing == null) missing = new ByteArrayOutputStream();
                missing.write(0);
                missing.write(0);
                missing.write(0);
                missing.write(1);
                missing.writeBytes(kept.getValue());
            }
        }
        if (missing == null) return annexB;
        missing.writeBytes(annexB);
        return missing.toByteArray();
    }

    private void remember(byte[] annexB, int from, int to, int type, VideoCodec codec, Set<Integer> seen) {
        while (to > from && annexB[to - 1] == 0) to--;
        int index = slot(type, codec);
        if (index < 0) return;
        if (to - from <= 0 || to - from > MAX_SET_BYTES) return;
        byte[] set = new byte[to - from];
        System.arraycopy(annexB, from, set, 0, set.length);
        int id = idOf(set, type, codec);
        if (id < 0 || id > MAX_ID) id = 0;
        int key = (type << 16) | id;
        seen.add(key);
        latest.put(key, set);
    }

    // H.264: an SPS has its id after profile, constraints and level; a PPS first. HEVC: a VPS holds it in four bits,
    // a PPS first, and an SPS after a profile block of fixed size when it has no sub-layers, else id 0 is assumed.
    private static int idOf(byte[] set, int type, VideoCodec codec) {
        if (codec != VideoCodec.HEVC) return type == 7 ? ue(set, 4 * 8) : ue(set, 8);
        if (type == 32) return set.length > 2 ? (set[2] & 0xff) >> 4 : -1;
        if (type == 34) return ue(set, 16);
        boolean noSubLayers = set.length > 2 && (((set[2] & 0xff) >> 1) & 7) == 0;
        // The profile block's zero runs carry escape bytes, which would shift the id's bit offset.
        return noSubLayers ? ue(SpsReader.unescape(set), (2 + 1 + 12) * 8) : 0;
    }

    // The unsigned Exp-Golomb number at a bit offset, or -1 when it runs off the end or is too long to be an id.
    private static int ue(byte[] data, int bit) {
        int zeros = 0;
        while (bit < data.length * 8 && ((data[bit >> 3] >> (7 - (bit & 7))) & 1) == 0) {
            if (++zeros > 16) return -1;
            bit++;
        }
        bit++;
        if (bit + zeros > data.length * 8) return -1;
        int value = 1;
        for (int i = 0; i < zeros; i++, bit++) {
            value = (value << 1) | ((data[bit >> 3] >> (7 - (bit & 7))) & 1);
        }
        return value - 1;
    }

    private static int type(int firstByte, VideoCodec codec) {
        return codec == VideoCodec.HEVC ? (firstByte >> 1) & 0x3f : firstByte & 0x1f;
    }

    private static int slot(int type, VideoCodec codec) {
        if (codec == VideoCodec.HEVC) return type >= 32 && type <= 34 ? type - 32 : -1;
        return type == 7 ? 0 : type == 8 ? 1 : -1;
    }
}
