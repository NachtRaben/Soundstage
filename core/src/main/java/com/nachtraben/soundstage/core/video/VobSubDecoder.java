package com.nachtraben.soundstage.core.video;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static com.nachtraben.soundstage.core.video.PictureLimits.*;

// DVD picture subtitles (VobSub): one packet a sample, two bits a pixel drawn in two interlaced fields, four colours
// chosen from the sixteen the track's private data lists.
public final class VobSubDecoder implements CueDecoder {

    private static final int FORCED_START = 0x00;
    private static final int START = 0x01;
    private static final int STOP = 0x02;
    private static final int COLOURS = 0x03;
    private static final int ALPHAS = 0x04;
    private static final int AREA = 0x05;
    private static final int FIELDS = 0x06;
    private static final int CHANGE_COLOURS = 0x07;
    private static final int SEQUENCE_END = 0xff;

    private static final class Packet {
        long startDelay = -1;
        long stopDelay = -1;
        int colours = -1;
        int alphas = -1;
        int x1 = -1;
        int x2;
        int y1;
        int y2;
        int top = -1;
        int bottom;
    }

    private final DecodeProblems problems;
    private final int[] colours;
    private final int canvasWidth;
    private final int canvasHeight;
    private long lastStartMs = Long.MIN_VALUE;
    private long rateSecond = Long.MIN_VALUE;
    private int rateCount;
    private long pixels;
    private long allocated;
    private boolean decodedOne;
    private int badSamples;

    private VobSubDecoder(DecodeProblems problems, int[] colours, int canvasWidth, int canvasHeight) {
        this.problems = problems;
        this.colours = colours;
        this.canvasWidth = canvasWidth;
        this.canvasHeight = canvasHeight;
    }

    // Null when the private data gives no palette, or no canvas and the film's picture has no size either.
    public static VobSubDecoder of(byte[] privateData, int videoWidth, int videoHeight, DecodeProblems problems) {
        int[] palette = new int[16];
        int[] size = {videoWidth, videoHeight};
        if (privateData == null || !readPrivate(privateData, palette, size)) {
            problems.count("a DVD subtitle track without its palette");
            return null;
        }
        if (size[0] < MIN_CANVAS || size[1] < MIN_CANVAS || size[0] > MAX_CANVAS_WIDTH
                || size[1] > MAX_CANVAS_HEIGHT) {
            problems.count("a canvas outside the sizes this mod draws");
            return null;
        }
        return new VobSubDecoder(problems, palette, size[0], size[1]);
    }

    // Reads "size: WxH" and "palette: rrggbb, ..." line by line
    // from the first few KiB; true when the palette was there.
    static boolean readPrivate(byte[] data, int[] palette, int[] size) {
        String text = new String(data, 0, Math.min(data.length, MAX_PRIVATE_BYTES), StandardCharsets.ISO_8859_1);
        boolean found = false;
        int at = 0;
        while (at < text.length()) {
            int end = at;
            while (end < text.length() && text.charAt(end) != '\n' && text.charAt(end) != '\r') end++;
            String line = text.substring(at, end).strip();
            if (line.startsWith("size:")) readSize(line.substring(5), size);
            if (line.startsWith("palette:")) found = readPalette(line.substring(8), palette);
            at = end + 1;
        }
        return found;
    }

    private static void readSize(String value, int[] size) {
        int x = value.indexOf('x');
        if (x < 0) return;
        int width = number(value.substring(0, x).strip(), 10);
        int height = number(value.substring(x + 1).strip(), 10);
        if (width > 0 && height > 0) {
            size[0] = width;
            size[1] = height;
        }
    }

    private static boolean readPalette(String value, int[] palette) {
        int filled = 0;
        int at = 0;
        while (filled < 16 && at < value.length()) {
            int comma = value.indexOf(',', at);
            int end = comma < 0 ? value.length() : comma;
            int rgb = number(value.substring(at, end).strip(), 16);
            if (rgb < 0) return false;
            palette[filled++] = rgb;
            at = end + 1;
        }
        return filled == 16;
    }

    // A non-negative number of at most six digits, or -1.
    private static int number(String digits, int radix) {
        if (digits.isEmpty() || digits.length() > 6) return -1;
        int value = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = Character.digit(digits.charAt(i), radix);
            if (digit < 0) return -1;
            value = value * radix + digit;
        }
        return value;
    }

    @Override
    public int maxSampleBytes() {
        return VOBSUB_SAMPLE_BYTES;
    }

    @Override
    public SubtitleCue decode(byte[] data, long startMs, long endMs) {
        if (startMs < lastStartMs) reset();
        lastStartMs = startMs;
        SubtitleCue cue = null;
        String bad = check(data);
        Packet packet = bad == null ? control(data) : null;
        if (bad == null && packet == null) bad = "a DVD subtitle packet whose controls do not add up";
        if (bad == null) bad = usable(packet, data);
        if (bad == null) {
            decodedOne = true;
            cue = cue(data, packet, startMs, endMs);
        } else {
            problems.count(bad);
            if (!decodedOne) badSamples++;
        }
        return cue;
    }

    private static String check(byte[] data) {
        if (data.length < 4 || u16(data, 0) != data.length) return "a DVD subtitle packet whose size does not match";
        int control = u16(data, 2);
        if (control < 4 || control > data.length - 4) return "a DVD subtitle packet whose controls lie outside it";
        return null;
    }

    // Sequences move strictly forward inside the packet; the last points at itself; an unknown command ends them.
    private static Packet control(byte[] data) {
        Packet packet = new Packet();
        int at = u16(data, 2);
        for (int count = 0; count < MAX_CONTROL_SEQUENCES; count++) {
            if (at > data.length - 4) return null;
            int next = u16(data, at + 2);
            if (!commands(data, at + 4, u16(data, at), packet)) return packet;
            if (next == at) return packet;
            if (next < at) return null;
            at = next;
        }
        return null;
    }

    // False when a command ends the packet early.
    private static boolean commands(byte[] data, int at, long delay, Packet p) {
        while (at < data.length) {
            int command = data[at++] & 0xff;
            int left = data.length - at;
            switch (command) {
                case FORCED_START, START -> p.startDelay = p.startDelay < 0 ? delay : p.startDelay;
                case STOP -> p.stopDelay = p.stopDelay < 0 ? delay : p.stopDelay;
                case COLOURS, ALPHAS -> {
                    if (left < 2) return false;
                    if (command == COLOURS) p.colours = u16(data, at);
                    else p.alphas = u16(data, at);
                    at += 2;
                }
                case AREA -> {
                    if (left < 6) return false;
                    p.x1 = (data[at] & 0xff) << 4 | (data[at + 1] & 0xff) >> 4;
                    p.x2 = (data[at + 1] & 0x0f) << 8 | data[at + 2] & 0xff;
                    p.y1 = (data[at + 3] & 0xff) << 4 | (data[at + 4] & 0xff) >> 4;
                    p.y2 = (data[at + 4] & 0x0f) << 8 | data[at + 5] & 0xff;
                    at += 6;
                }
                case FIELDS -> {
                    if (left < 4) return false;
                    p.top = u16(data, at);
                    p.bottom = u16(data, at + 2);
                    at += 4;
                }
                case CHANGE_COLOURS -> {
                    if (left < 2 || u16(data, at) < 2 || u16(data, at) > left) return false;
                    at += u16(data, at);
                }
                case SEQUENCE_END -> {
                    return true;
                }
                default -> {
                    return false;
                }
            }
        }
        return true;
    }

    private String usable(Packet p, byte[] data) {
        if (p.x1 < 0 || p.top < 0 || p.colours < 0 || p.alphas < 0) return "a DVD subtitle packet missing its picture";
        int width = p.x2 - p.x1 + 1;
        int height = p.y2 - p.y1 + 1;
        if (width < 1 || height < 1 || (long) width * height > MAX_OBJECT_PIXELS) {
            return "an object larger than this mod draws";
        }
        if (p.x1 >= canvasWidth || p.y1 >= canvasHeight) return "a picture outside its canvas";
        int control = u16(data, 2);
        if (p.top < 4 || p.top >= control || p.bottom < 4 || p.bottom >= control) {
            return "a DVD subtitle packet whose picture lies outside it";
        }
        return null;
    }

    private SubtitleCue cue(byte[] data, Packet p, long startMs, long endMs) {
        long second = Math.floorDiv(startMs, 1000);
        if (second != rateSecond) {
            rateSecond = second;
            rateCount = 0;
        }
        if (++rateCount > MAX_SETS_PER_SECOND) {
            problems.count("more pictures a second than a film shows");
            return null;
        }
        long start = startMs + (p.startDelay < 0 ? 0 : p.startDelay * 1024 / 90);
        long end = p.stopDelay < 0 ? endMs : startMs + p.stopDelay * 1024 / 90;
        end = Math.min(end, start + MAX_PICTURE_MILLIS);
        if (end - start < MIN_PICTURE_MILLIS) {
            problems.count("a picture shown too briefly to see");
            return null;
        }
        int width = p.x2 - p.x1 + 1;
        int height = p.y2 - p.y1 + 1;
        byte[] out = new byte[width * height];
        allocated += out.length;
        pixels += 2L * out.length;
        int control = u16(data, 2);
        field(data, p.top, control, out, width, height, 0);
        field(data, p.bottom, control, out, width, height, 1);
        int[] palette = new int[4];
        for (int v = 0; v < 4; v++) {
            int alpha = p.alphas >> (4 * v) & 0x0f;
            palette[v] = alpha * 17 << 24 | colours[p.colours >> (4 * v) & 0x0f] & 0xffffff;
        }
        SubtitlePicture.Part part = PictureLimits.crop(out, width, 0, 0, width, height, p.x1, p.y1, palette,
                canvasWidth, canvasHeight);
        if (part == null) return null;
        allocated += part.pixels().length;
        return SubtitleCue.picture(start, end, SubtitlePicture.of(canvasWidth, canvasHeight, List.of(part),
                PictureLimits.trim(palette), SubtitlePicture.OWN_PIXELS));
    }

    // One field's lines, every other line from first, read in half bytes until the field's data or the lines run out.
    static void field(byte[] data, int from, int end, byte[] out, int width, int height, int first) {
        int nibble = from * 2;
        int last = end * 2;
        for (int y = first; y < height; y += 2) {
            int x = 0;
            while (x < width) {
                int v = 0;
                int digits = 0;
                while (digits < 4 && (digits == 0 || v < (1 << (2 * digits)))) {
                    if (nibble >= last) return;
                    v = v << 4 | (data[nibble >> 1] >> ((nibble & 1) == 0 ? 4 : 0) & 0x0f);
                    nibble++;
                    digits++;
                }
                int run = v >> 2;
                int n = run == 0 ? width - x : Math.min(run, width - x);
                if ((v & 3) != 0) Arrays.fill(out, y * width + x, y * width + x + n, (byte) (v & 3));
                x += n;
            }
            nibble = (nibble + 1) & ~1;
        }
    }

    @Override
    public void reset() {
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

    private static int u16(byte[] b, int at) {
        return (b[at] & 0xff) << 8 | b[at + 1] & 0xff;
    }
}
