package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.container.ByteSource;
import dev.armadeus.armaweave.media.container.CuePoint;
import dev.armadeus.armaweave.media.container.EbmlReader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// What a Matroska file's Cues say about one track: where each of its blocks sits, so a far file's subtitle track can be
// fetched block by block. Every position comes from the file and is checked before it is used.
public final class MatroskaCues {

    static final long ID_SEGMENT = 0x18538067L;
    static final long ID_CLUSTER = 0x1F43B675L;
    static final long ID_GROUP = 0xA0;
    static final long ID_BLOCK = 0xA1;
    static final long ID_SIMPLE = 0xA3;
    // The longest an element's head is: four bytes of id and eight of size.
    public static final int ELEMENT_HEAD_BYTES = 12;
    // A scale past a second a unit, or times past a century, are not a film's.
    static final long MAX_SCALE = 1_000_000_000L;
    static final long MAX_NANOS = 100L * 365 * 24 * 3600 * 1_000_000_000L;

    // One track's blocks by time: where each block's cluster starts and where the block sits in it.
    public record Table(long[] startNanos, long[] durationNanos, long[] cluster, long[] relative) {
        public int count() {
            return startNanos.length;
        }
    }

    private MatroskaCues() {
    }

    // The points for one track, in time order, each block once. Points outside [segmentBody, fileLength) are dropped
    // here, so no read is ever asked for them; past maxEntries the rest are dropped too.
    public static Table table(List<CuePoint> cues, long track, long segmentBody, long fileLength, int maxEntries) {
        List<long[]> rows = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (CuePoint point : cues) {
            if (rows.size() >= maxEntries) break;
            long time = point.timeNanos();
            long cluster = point.clusterPosition();
            long relative = point.relativePosition();
            if (point.track() != track || time < 0 || time > MAX_NANOS) continue;
            if (cluster < 0 || relative < 0 || cluster > fileLength || relative > fileLength) continue;
            long clusterAt = segmentBody + cluster;
            if (clusterAt >= fileLength || clusterAt + relative >= fileLength) continue;
            if (!seen.add(clusterAt + relative)) continue;
            long duration = point.durationNanos() > 0 && point.durationNanos() <= MAX_NANOS ? point.durationNanos() : 0;
            rows.add(new long[] {time, duration, clusterAt, relative});
        }
        rows.sort(Comparator.comparingLong(row -> row[0]));
        int n = rows.size();
        Table table = new Table(new long[n], new long[n], new long[n], new long[n]);
        for (int i = 0; i < n; i++) {
            long[] row = rows.get(i);
            table.startNanos()[i] = row[0];
            table.durationNanos()[i] = row[1];
            table.cluster()[i] = row[2];
            table.relative()[i] = row[3];
        }
        return table;
    }

    // Where a cluster's body begins, or -1 when no cluster starts at clusterAt.
    public static long clusterBody(EbmlReader reader, long clusterAt) {
        EbmlReader.Element h = reader.element(clusterAt);
        return h == null || h.id() != ID_CLUSTER ? -1 : h.bodyPosition();
    }

    // The frame of a SimpleBlock or BlockGroup read whole, as stored; damaged, laced or another track's is refused.
    public static byte[] frame(byte[] element, long track) {
        EbmlReader reader = new EbmlReader(new ByteSource.Memory(element));
        EbmlReader.Element block = reader.element(0, element.length);
        if (block == null || block.end() < 0) throw new IllegalArgumentException("a block cut short");
        if (block.id() == ID_GROUP) {
            EbmlReader.Element group = block;
            block = null;
            for (EbmlReader.Element child : reader.children(group)) {
                if (child.id() == ID_BLOCK && child.end() >= 0) {
                    block = child;
                    break;
                }
            }
            if (block == null) throw new IllegalArgumentException("a block group with no block");
        } else if (block.id() != ID_SIMPLE) {
            throw new IllegalArgumentException("not a block");
        }
        int start = (int) block.bodyPosition();
        int end = (int) block.end();
        int numberLength = start < end ? vintLength(element[start]) : 0;
        if (numberLength == 0 || start + numberLength + 3 > end) {
            throw new IllegalArgumentException("a block cut short");
        }
        long number = element[start] & (0xFF >> numberLength);
        for (int i = 1; i < numberLength; i++) number = number << 8 | (element[start + i] & 0xFF);
        if (number != track) throw new IllegalArgumentException("a block of another track");
        int flags = element[start + numberLength + 2] & 0xFF;
        if ((flags & 0x06) != 0) throw new IllegalArgumentException("a laced subtitle block");
        int data = start + numberLength + 3;
        byte[] frame = new byte[end - data];
        System.arraycopy(element, data, frame, 0, frame.length);
        return frame;
    }

    static int vintLength(byte first) {
        int n = Integer.numberOfLeadingZeros(first & 0xFF) - 23;
        return n < 1 || n > 8 ? 0 : n;
    }
}
