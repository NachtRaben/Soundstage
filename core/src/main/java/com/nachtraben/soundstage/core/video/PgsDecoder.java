package com.nachtraben.soundstage.core.video;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.nachtraben.soundstage.core.video.PictureLimits.*;

// Blu-ray picture subtitles (PGS): display sets of segments, each a composition of up to two objects, kept as indexed
// pictures. Objects and palettes last for an epoch; a display set may span several samples.
public final class PgsDecoder implements CueDecoder {

    static final int PALETTE = 0x14;
    static final int OBJECT = 0x15;
    static final int COMPOSITION = 0x16;
    static final int WINDOWS = 0x17;
    static final int END = 0x80;

    private static final int EPOCH_START = 0x80;
    private static final int FIRST_FRAGMENT = 0x80;
    private static final int LAST_FRAGMENT = 0x40;
    private static final int CROPPED = 0x80;

    private record Placement(int objectId, int x, int y, boolean cropped, int cropX, int cropY, int cropW, int cropH) {}

    private record Composition(int width, int height, boolean paletteUpdate, int paletteId, List<Placement> placed) {}

    private static final class PgsObject {
        int width;
        int height;
        int expected;
        // The most it may come to hold: its stated data and its pixels, counted when it starts.
        long reserved;
        byte[] data;
        int filled;
        byte[] pixels;

        long bytes() {
            return (data == null ? 0 : data.length) + (pixels == null ? 0 : pixels.length);
        }
    }

    private final DecodeProblems problems;
    private final Map<Integer, PgsObject> objects = new HashMap<>();
    private final int[][] palettes = new int[MAX_PALETTES][];
    private long epochBytes;
    private long epochReserved;
    private Composition composition;
    private long setStartMs;
    private int segments;
    private boolean dropping;
    private SubtitlePicture shown;
    private long shownStartMs;
    private long lastStartMs = Long.MIN_VALUE;
    private long rateSecond = Long.MIN_VALUE;
    private int rateCount;
    private long pixels;
    private long allocated;
    private boolean decodedOne;
    private boolean sampleDropped;
    private int badSamples;

    public PgsDecoder(DecodeProblems problems) {
        this.problems = problems;
    }

    @Override
    public int maxSampleBytes() {
        return PGS_SAMPLE_BYTES;
    }

    @Override
    public SubtitleCue decode(byte[] data, long startMs, long endMs) {
        if (startMs < lastStartMs) reset();
        lastStartMs = startMs;
        sampleDropped = false;
        SubtitleCue out = null;
        int at = 0;
        while (at < data.length) {
            if (data.length - at < 3) {
                drop("a segment cut short");
                break;
            }
            int type = data[at] & 0xff;
            int size = u16(data, at + 1);
            int body = at + 3;
            if (size > data.length - body) {
                drop("a segment longer than its sample");
                break;
            }
            if (type != COMPOSITION && ++segments > MAX_SEGMENTS_PER_SET) drop("too many segments in a display set");
            SubtitleCue cue = segment(type, data, body, size, startMs, endMs);
            if (cue != null) out = cue;
            if (type != COMPOSITION && type != WINDOWS && type != PALETTE && type != OBJECT && type != END) break;
            at = body + size;
        }
        if (sampleDropped && !decodedOne) badSamples++;
        return out;
    }

    private SubtitleCue segment(int type, byte[] data, int body, int size, long startMs, long endMs) {
        switch (type) {
            case COMPOSITION -> composition(data, body, size, startMs);
            case WINDOWS -> windows(data, body, size);
            case PALETTE -> palette(data, body, size);
            case OBJECT -> object(data, body, size);
            case END -> {
                return finish(endMs);
            }
            default -> drop("not a picture subtitle segment");
        }
        return null;
    }

    private void composition(byte[] data, int body, int size, long startMs) {
        if (composition != null && !dropping) problems.count("a display set without its end");
        composition = null;
        dropping = false;
        segments = 1;
        setStartMs = startMs;
        if (size < 11) {
            drop("a composition cut short");
            return;
        }
        int width = u16(data, body);
        int height = u16(data, body + 2);
        if (width < MIN_CANVAS || height < MIN_CANVAS || width > MAX_CANVAS_WIDTH || height > MAX_CANVAS_HEIGHT) {
            drop("a canvas outside the sizes this mod draws");
            return;
        }
        int count = data[body + 10] & 0xff;
        if (count > MAX_OBJECTS_SHOWN) {
            drop("more objects shown at once than the format allows");
            return;
        }
        if ((data[body + 7] & EPOCH_START) != 0) clearEpoch();
        List<Placement> placed = placements(data, body + 11, body + size, count);
        if (placed == null) {
            drop("a composition cut short");
            return;
        }
        composition = new Composition(width, height, (data[body + 8] & 0x80) != 0, data[body + 9] & 0xff, placed);
    }

    private static List<Placement> placements(byte[] data, int at, int end, int count) {
        List<Placement> placed = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            if (end - at < 8) return null;
            boolean cropped = (data[at + 3] & CROPPED) != 0;
            if (cropped && end - at < 16) return null;
            placed.add(new Placement(u16(data, at), u16(data, at + 4), u16(data, at + 6), cropped,
                    cropped ? u16(data, at + 8) : 0, cropped ? u16(data, at + 10) : 0,
                    cropped ? u16(data, at + 12) : 0, cropped ? u16(data, at + 14) : 0));
            at += cropped ? 16 : 8;
        }
        return placed;
    }

    private void windows(byte[] data, int body, int size) {
        if (!inSet()) return;
        if (size < 1 || (data[body] & 0xff) > MAX_WINDOWS) drop("more windows than the format allows");
    }

    private void palette(byte[] data, int body, int size) {
        if (!inSet()) return;
        if (size < 2 || (size - 2) % 5 != 0) {
            drop("a palette cut short");
            return;
        }
        int id = data[body] & 0xff;
        if (id >= MAX_PALETTES) {
            drop("a palette number past the format's");
            return;
        }
        if ((size - 2) / 5 > MAX_PALETTE_ENTRIES) {
            drop("more palette entries than the format allows");
            return;
        }
        if (palettes[id] == null) {
            palettes[id] = new int[MAX_PALETTE_ENTRIES];
            allocated += 4L * MAX_PALETTE_ENTRIES;
        }
        boolean hd = composition.height > 576;
        for (int at = body + 2; at < body + size; at += 5) {
            palettes[id][data[at] & 0xff] = argb(data[at + 1] & 0xff, data[at + 2] & 0xff, data[at + 3] & 0xff,
                    data[at + 4] & 0xff, hd);
        }
    }

    private void object(byte[] data, int body, int size) {
        if (!inSet()) return;
        if (size < 4) {
            drop("an object cut short");
            return;
        }
        int id = u16(data, body);
        int sequence = data[body + 3] & 0xff;
        int from = body + 4;
        PgsObject object;
        if ((sequence & FIRST_FRAGMENT) != 0) {
            object = start(id, data, body, size);
            if (object == null) return;
            from = body + 11;
        } else {
            object = objects.get(id);
            if (object == null || object.data == null) {
                drop("an object continued without its start");
                return;
            }
        }
        if (!append(object, data, from, body + size - from)) return;
        if ((sequence & LAST_FRAGMENT) != 0) expand(object);
    }

    private PgsObject start(int id, byte[] data, int body, int size) {
        if (size < 11) {
            drop("an object cut short");
            return null;
        }
        int length = u24(data, body + 4) - 4;
        int width = u16(data, body + 7);
        int height = u16(data, body + 9);
        if (width < 1 || height < 1 || width > MAX_CANVAS_WIDTH || height > MAX_CANVAS_HEIGHT
                || (long) width * height > MAX_OBJECT_PIXELS) {
            drop("an object larger than this mod draws");
            return null;
        }
        if (length < 0 || length > MAX_OBJECT_DATA) {
            drop("an object's data longer than this mod reads");
            return null;
        }
        PgsObject old = objects.get(id);
        if (old == null && objects.size() >= MAX_OBJECTS_PER_EPOCH) {
            drop("more objects in an epoch than the format allows");
            return null;
        }
        long reserve = length + (long) width * height;
        // What each object may grow to is counted as it starts, so objects filled later never pass the bound.
        if (epochReserved - (old == null ? 0 : old.reserved) + reserve > MAX_EPOCH_BYTES) {
            drop("an epoch larger than this mod keeps");
            return null;
        }
        if (old != null) {
            epochBytes -= old.bytes();
            epochReserved -= old.reserved;
        }
        PgsObject object = new PgsObject();
        object.width = width;
        object.height = height;
        object.expected = length;
        object.reserved = reserve;
        epochReserved += reserve;
        object.data = new byte[0];
        objects.put(id, object);
        return object;
    }

    // The buffer grows only as bytes arrive, never past what the object said it holds.
    private boolean append(PgsObject object, byte[] data, int from, int length) {
        if (length > object.expected - object.filled) {
            drop("an object longer than it said");
            epochBytes -= object.data.length;
            object.data = null;
            return false;
        }
        if (object.filled + length > object.data.length) {
            int grown = (int) Math.min(object.expected, Math.max(object.filled + length, 2L * object.data.length));
            epochBytes += grown - object.data.length;
            allocated += grown;
            object.data = Arrays.copyOf(object.data, grown);
        }
        System.arraycopy(data, from, object.data, object.filled, length);
        object.filled += length;
        return true;
    }

    private void expand(PgsObject object) {
        byte[] out = new byte[object.width * object.height];
        allocated += out.length;
        pixels += out.length;
        boolean whole = expandRuns(object.data, object.filled, out, object.width, object.height);
        epochBytes += out.length - object.data.length;
        object.data = null;
        if (!whole) {
            epochBytes -= out.length;
            drop("an object's picture data ends early");
            return;
        }
        object.pixels = out;
    }

    // Each run is cut to what is left of its line, lines past the height are ignored, and the input bounds the work.
    static boolean expandRuns(byte[] in, int length, byte[] out, int width, int height) {
        int x = 0;
        int y = 0;
        int i = 0;
        while (i < length && y < height) {
            int run = 1;
            int colour = in[i++] & 0xff;
            if (colour == 0) {
                if (i >= length) break;
                int flags = in[i++] & 0xff;
                if (flags == 0) {
                    x = 0;
                    y++;
                    continue;
                }
                run = flags & 0x3f;
                if ((flags & 0x40) != 0) {
                    if (i >= length) break;
                    run = run << 8 | in[i++] & 0xff;
                }
                if ((flags & 0x80) != 0) {
                    if (i >= length) break;
                    colour = in[i++] & 0xff;
                }
            }
            int n = Math.min(run, width - x);
            if (n > 0 && colour != 0) Arrays.fill(out, y * width + x, y * width + x + n, (byte) colour);
            x += n;
        }
        return y >= height || y == height - 1 && x >= width;
    }

    private SubtitleCue finish(long endMs) {
        if (composition == null) {
            if (!dropping) drop("an end without its composition");
            dropping = false;
            return null;
        }
        Composition shownSet = composition;
        boolean bad = dropping;
        composition = null;
        dropping = false;
        if (bad) return null;
        decodedOne = true;
        long second = Math.floorDiv(setStartMs, 1000);
        if (second != rateSecond) {
            rateSecond = second;
            rateCount = 0;
        }
        if (++rateCount > MAX_SETS_PER_SECOND) {
            problems.count("more display sets a second than a film shows");
            return null;
        }
        SubtitlePicture picture = picture(shownSet);
        if (picture == null) return null;
        long end = Math.min(endMs, setStartMs + MAX_PICTURE_MILLIS);
        if (end - setStartMs < MIN_PICTURE_MILLIS) {
            problems.count("a picture shown too briefly to see");
            return null;
        }
        return SubtitleCue.picture(setStartMs, end, picture);
    }

    private SubtitlePicture picture(Composition set) {
        if (set.placed.isEmpty()) {
            shown = null;
            return null;
        }
        int[] palette = set.paletteId < MAX_PALETTES ? palettes[set.paletteId] : null;
        if (palette == null) {
            problems.count("a composition naming a palette it never defined");
            shown = null;
            return null;
        }
        palette = PictureLimits.trim(palette);
        if (set.paletteUpdate && shown != null) return paletteOnly(set, palette);
        List<SubtitlePicture.Part> parts = new ArrayList<>(set.placed.size());
        for (Placement placement : set.placed) {
            PgsObject object = objects.get(placement.objectId);
            if (object == null || object.pixels == null) {
                problems.count("a composition naming an object it never defined");
                shown = null;
                return null;
            }
            SubtitlePicture.Part part = place(placement, object, palette, set);
            if (part != null) parts.add(part);
        }
        if (parts.isEmpty()) {
            shown = null;
            return null;
        }
        shown = SubtitlePicture.of(set.width, set.height, parts, palette, SubtitlePicture.OWN_PIXELS);
        shownStartMs = setStartMs;
        return shown;
    }

    private SubtitlePicture.Part place(Placement placement, PgsObject object, int[] palette, Composition set) {
        int sx = 0;
        int sy = 0;
        int sw = object.width;
        int sh = object.height;
        if (placement.cropped) {
            sx = Math.min(placement.cropX, object.width);
            sy = Math.min(placement.cropY, object.height);
            sw = Math.min(placement.cropW, object.width - sx);
            sh = Math.min(placement.cropH, object.height - sy);
        }
        pixels += (long) sw * sh;
        SubtitlePicture.Part part = PictureLimits.crop(object.pixels, object.width, sx, sy, sw, sh, placement.x,
                placement.y, palette, set.width, set.height);
        if (part != null) allocated += part.pixels().length;
        return part;
    }

    // A fade: the shown objects again, with the new palette and no pixels of their own.
    private SubtitlePicture paletteOnly(Composition set, int[] palette) {
        if (set.width != shown.canvasWidth() || set.height != shown.canvasHeight()) {
            shown = null;
            return null;
        }
        List<SubtitlePicture.Part> parts = new ArrayList<>(shown.parts().size());
        for (SubtitlePicture.Part part : shown.parts()) {
            parts.add(new SubtitlePicture.Part(part.x(), part.y(), part.width(), part.height(), null));
        }
        long from = shown.paletteOnly() ? shown.pixelsFrom() : shownStartMs;
        // A picture shown from -1 ms has a start a fade can't name: that value means "pixels of its own".
        if (from == SubtitlePicture.OWN_PIXELS) return null;
        return SubtitlePicture.of(set.width, set.height, parts, palette, from);
    }

    private boolean inSet() {
        if (composition != null && !dropping) return true;
        if (!dropping) drop("a segment before its composition");
        sampleDropped = true;
        return false;
    }

    private void drop(String reason) {
        sampleDropped = true;
        if (!dropping) problems.count(reason);
        dropping = true;
    }

    private void clearEpoch() {
        objects.clear();
        Arrays.fill(palettes, null);
        epochBytes = 0;
        epochReserved = 0;
        shown = null;
    }

    @Override
    public void reset() {
        clearEpoch();
        composition = null;
        dropping = false;
        segments = 0;
        lastStartMs = Long.MIN_VALUE;
        rateSecond = Long.MIN_VALUE;
        rateCount = 0;
    }

    @Override
    public long pixels() {
        return pixels;
    }

    @Override
    public long allocated() {
        return allocated;
    }

    @Override
    public boolean refused() {
        return !decodedOne && badSamples >= BAD_SAMPLES_BEFORE_REFUSAL;
    }

    long epochBytes() {
        return epochBytes;
    }

    // Studio levels: BT.709 for high-definition canvases, BT.601 below.
    static int argb(int y, int cr, int cb, int alpha, boolean hd) {
        int c = 298 * (y - 16) + 128;
        int d = cb - 128;
        int e = cr - 128;
        int r = hd ? c + 459 * e : c + 409 * e;
        int g = hd ? c - 55 * d - 136 * e : c - 100 * d - 208 * e;
        int b = hd ? c + 541 * d : c + 516 * d;
        return alpha << 24 | clamp(r >> 8) << 16 | clamp(g >> 8) << 8 | clamp(b >> 8);
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : Math.min(255, v);
    }

    static int u16(byte[] b, int at) {
        return (b[at] & 0xff) << 8 | b[at + 1] & 0xff;
    }

    private static int u24(byte[] b, int at) {
        return (b[at] & 0xff) << 16 | (b[at + 1] & 0xff) << 8 | b[at + 2] & 0xff;
    }
}
