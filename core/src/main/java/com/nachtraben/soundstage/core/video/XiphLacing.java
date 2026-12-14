package com.nachtraben.soundstage.core.video;

import java.io.IOException;
import java.util.Arrays;

// Matroska's codec private for Vorbis: a count, the laced sizes of all packets but the last, then the packets.
public final class XiphLacing {

    private XiphLacing() {
    }

    public static byte[][] split(byte[] data) throws IOException {
        if (data == null || data.length < 1) throw new IOException("no packets");
        int count = (data[0] & 255) + 1;
        int[] sizes = new int[count];
        int at = 1;
        long total = 0;
        for (int i = 0; i < count - 1; i++) {
            long size = 0;
            int b;
            do {
                if (at >= data.length) throw new IOException("the lacing runs past the end");
                b = data[at++] & 255;
                size += b;
            } while (b == 255);
            total += size;
            if (total > data.length - at) throw new IOException("the packets run past the end");
            sizes[i] = (int) size;
        }
        sizes[count - 1] = (int) (data.length - at - total);
        byte[][] packets = new byte[count][];
        for (int i = 0; i < count; i++) {
            packets[i] = Arrays.copyOfRange(data, at, at + sizes[i]);
            at += sizes[i];
        }
        return packets;
    }
}
