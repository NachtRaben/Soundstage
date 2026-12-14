package com.nachtraben.soundstage.core.video.backend;

import com.nachtraben.soundstage.core.video.CopyCodec;
import com.nachtraben.soundstage.core.video.HardwareCopy;
import com.nachtraben.soundstage.core.video.MediaProbe;
import com.nachtraben.soundstage.core.video.Passthrough;
import com.nachtraben.soundstage.core.video.PictureSize;
import com.nachtraben.soundstage.core.video.VideoCodec;
import com.nachtraben.soundstage.core.video.VideoStream;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// What the server does with one picture: pass it, copy it in the room's stream `copy` (on the graphics card when
// `cardEncode`), or neither.
public record Plan(Kind kind, boolean cardDecode, VideoStream copy, boolean cardEncode, Why why, String detail) {

    public Plan(Kind kind, boolean cardDecode, VideoStream copy, Why why, String detail) {
        this(kind, cardDecode, copy, kind == Kind.COPY, why, detail);
    }

    public enum Kind {
        PASS,
        COPY,
        NONE
    }

    public enum Why {
        PASSED_ON,
        COPIED,
        NEEDS_CARD,
        NO_ENCODER,
        CHECKING
    }

    // Copies whose encoder refused to open for one track: a codec at a depth, on the card or on the processor.
    public record Refused(List<Choice> choices) {
        public static final Refused NONE = new Refused(List.of());

        public record Choice(VideoCodec codec, int bitDepth, boolean card) {}

        public Refused {
            choices = List.copyOf(choices);
        }

        public boolean refuses(VideoStream stream, boolean card) {
            for (Choice choice : choices) {
                if (choice.codec() == stream.codec() && choice.bitDepth() == stream.bitDepth()
                        && choice.card() == card) {
                    return true;
                }
            }
            return false;
        }

        public Refused and(VideoStream stream, boolean card) {
            if (refuses(stream, card)) return this;
            List<Choice> more = new ArrayList<>(choices);
            more.add(new Choice(stream.codec(), stream.bitDepth(), card));
            return new Refused(more);
        }

        public boolean isEmpty() {
            return choices.isEmpty();
        }
    }

    // `single` is a file of one size, `screenLines` its screens' size and `width` its own (0 where not known), `room`
    // what its watchers decode, `made` its copy's size (null where not known) and `refused` what its encoders refused.
    public record Source(int lines, VideoCodec codec, boolean tenBit, VideoStream.Transfer transfer, boolean single,
                         int screenLines, CopyCodec.Room room, int width, PictureSize.Copy made, Refused refused) {
        public Source {
            transfer = transfer == null ? VideoStream.Transfer.SDR : transfer;
            room = room == null ? CopyCodec.Room.ANY : room;
            refused = refused == null ? Refused.NONE : refused;
        }

        public Source(int lines, VideoCodec codec, boolean tenBit, VideoStream.Transfer transfer, boolean single,
                      int screenLines, CopyCodec.Room room, int width, PictureSize.Copy made) {
            this(lines, codec, tenBit, transfer, single, screenLines, room, width, made, Refused.NONE);
        }

        public Source(int lines, VideoCodec codec, boolean tenBit, VideoStream.Transfer transfer) {
            this(lines, codec, tenBit, transfer, false, 0, CopyCodec.Room.ANY, 0, null);
        }

        // A file's or stream's picture as the media module reads it; `single` for a file of one size.
        public static Source of(MediaProbe probe, boolean single) {
            if (probe == null || !probe.hasVideo()) {
                return new Source(0, null, false, VideoStream.Transfer.SDR, single, 0, null, 0, null);
            }
            return new Source(probe.videoHeight(), probe.videoCodec(), deep(probe.format().pixelFormat()),
                    Passthrough.transfer(probe.colour()), single, 0, null, probe.videoWidth(), null);
        }

        // The bits a pixel format's name states after its last `p` (yuv420p10le is 10); yuv410p is 8-bit 4:1:0.
        static boolean deep(String pixels) {
            if (pixels == null) return false;
            int at = pixels.lastIndexOf('p') + 1;
            int bits = 0;
            while (at > 0 && at < pixels.length() && Character.isDigit(pixels.charAt(at))) {
                bits = bits * 10 + pixels.charAt(at++) - '0';
            }
            return bits >= 10;
        }

        // On screens of `lines`, where its copy is made at `made`: the size the copy itself is given.
        public Source onScreens(int lines, PictureSize.Copy made) {
            return new Source(this.lines, codec, tenBit, transfer, single, lines, room, width, made, refused);
        }

        public Source watchedBy(CopyCodec.Room room) {
            return new Source(lines, codec, tenBit, transfer, single, screenLines, room, width, made, refused);
        }

        public Source refusing(Refused refused) {
            return new Source(lines, codec, tenBit, transfer, single, screenLines, room, width, made, refused);
        }

        // What the card and the processor are taken to encode for this track: what they claim, less what refused.
        CopyCodec.Encodes card(EncoderFacts facts) {
            return (stream, w, h) -> !refused.refuses(stream, true) && facts.cardEncodes(stream, w, h);
        }

        CopyCodec.Encodes processor(EncoderFacts facts) {
            return (stream, w, h) -> !refused.refuses(stream, false) && facts.softwareEncodes(stream, w, h);
        }

        // The size a copy is judged at: the size it is made at, else the picture's own.
        PictureSize.Copy copySize() {
            return made != null ? made : new PictureSize.Copy(widthAt(lines), lines, 0);
        }

        // The picture's width at a height, in its own shape where it is known, else 16:9's; always even.
        int widthAt(int atLines) {
            int wide = width > 0 && lines > 0
                    ? (int) Math.round((double) width * atLines / lines) : Plan.width(atLines);
            return (wide + 1) & ~1;
        }

        public boolean hdr() {
            return transfer != VideoStream.Transfer.SDR;
        }

        // The source's picture as a decoder is told of it, or null when its codec is not known.
        public VideoStream stream() {
            return codec == null ? null : new VideoStream(codec, tenBit || hdr() ? 10 : 8, transfer);
        }

        public boolean overScreens() {
            return single && screenLines > 0 && lines > screenLines;
        }
    }

    public record Server(EncoderFacts facts) {
        public Server {
            facts = facts == null ? EncoderFacts.NONE : facts;
        }
    }

    // Cores per megapixel of copy a second, from what each path was measured to cost, about twice over.
    public static final double PROCESSOR_SEED = 0.025;
    public static final double CARD_SEED = 0.006;

    public double seed() {
        return kind == Kind.COPY && cardEncode ? CARD_SEED : PROCESSOR_SEED;
    }

    public boolean copies() {
        return kind == Kind.COPY;
    }

    // A refusal decided before the server's check has finished is not one: the picture waits for the check instead.
    public Plan awaitingCheck() {
        if (why != Why.NEEDS_CARD && why != Why.NO_ENCODER) return this;
        return new Plan(Kind.NONE, false, null, Why.CHECKING,
                "the server is still checking how it can make pictures");
    }

    public static Plan decide(Passthrough.Decision pass, Source source, Server server) {
        String because = pass == null ? "its picture can't be sent as it is" : pass.detail();
        if (pass != null && pass.pass()) {
            Plan screenSized = screenSized(source, server);
            if (screenSized != null) return screenSized;
            return new Plan(Kind.PASS, false, null, Why.PASSED_ON, pass.detail());
        }
        return copy(because, source, server);
    }

    // A file taller than its screens is copied at their size only where graphics hardware decodes, scales and encodes
    // it; elsewhere it passes as it is, and the viewer's own frame budget protects the game.
    private static Plan screenSized(Source source, Server server) {
        if (!source.overScreens()
                || !server.facts().cardScales(source.stream(), source.widthAt(source.lines()), source.lines())) {
            return null;
        }
        Plan copy = copy("", source, server);
        if (copy.kind() != Kind.COPY || !copy.cardDecode() || !copy.cardEncode()) return null;
        return new Plan(Kind.COPY, true, copy.copy(), Why.COPIED,
                String.format(Locale.ROOT, "its picture is %d lines and its screens show %d, so the graphics card "
                        + "makes a copy of their size (%s)", source.lines(), source.screenLines(), copy.detail()));
    }

    // The card decodes a copy where it can and encodes it where it can; else the processor encodes 1080 lines or fewer.
    // An HDR film is copied only where the card decoding it makes it 8-bit SDR itself; elsewhere the copy is refused.
    private static Plan copy(String because, Source source, Server server) {
        VideoCodec codec = source.codec();
        if (source.hdr()) return hdrCopy(because, source, server);
        PictureSize.Copy size = source.copySize();
        VideoStream in = source.stream();
        EncoderFacts facts = server.facts();
        boolean cardDecode = in != null && facts.cardDecodes(in, source.widthAt(source.lines()), source.lines());
        VideoStream out = CopyCodec.onCard(in, source.room(), source.card(facts), size.width(), size.height());
        boolean large = HardwareCopy.needsHardware(source.lines());
        if (large && (out == null || !cardDecode)) {
            return new Plan(Kind.NONE, false, null, Why.NEEDS_CARD,
                    "its picture is " + source.lines() + " lines, and this server has no graphics card that decodes "
                            + (codec == null ? "it" : codec.label()) + " and encodes the copy");
        }
        String decoded = cardDecode ? "graphics card" : "processor";
        if (out != null) {
            return new Plan(Kind.COPY, cardDecode, out, true, Why.COPIED, String.format(Locale.ROOT,
                    "%s %d-bit, decoded on the %s and encoded on the graphics card", out.codec().label(),
                    out.bitDepth(), decoded));
        }
        VideoStream soft = CopyCodec.onProcessor(source.room(), source.processor(facts), size.width(), size.height());
        if (soft != null) {
            return new Plan(Kind.COPY, cardDecode, soft, false, Why.COPIED, String.format(Locale.ROOT,
                    "%s 8-bit, decoded on the %s and encoded on the processor", soft.codec().label(), decoded));
        }
        return new Plan(Kind.NONE, false, null, Why.NO_ENCODER, because + (in != null && in.deep()
                ? ", and no graphics card here makes a 10-bit copy that every viewer shows,"
                        + " nor its processor an 8-bit one"
                : ", and this server has no encoder, on a graphics card or its processor,"
                        + " for a copy its viewers decode") + refusedText(source));
    }

    private static Plan hdrCopy(String because, Source source, Server server) {
        PictureSize.Copy size = source.copySize();
        VideoStream in = source.stream();
        EncoderFacts facts = server.facts();
        boolean converts = in != null && facts.cardDecodes(in, source.widthAt(source.lines()), source.lines())
                && facts.cardConverts(in, source.widthAt(source.lines()), source.lines());
        VideoStream out = converts
                ? CopyCodec.onCard(null, source.room(), source.card(facts), size.width(), size.height()) : null;
        if (out == null) {
            return new Plan(Kind.NONE, false, null, Why.NO_ENCODER, (because.isEmpty() ? "its picture is HDR" : because)
                    + ", and an HDR film is copied only where the graphics card decoding it makes it SDR, which no "
                    + "card here does" + refusedText(source));
        }
        return new Plan(Kind.COPY, true, out, true, Why.COPIED, String.format(Locale.ROOT,
                "%s 8-bit SDR, tone mapped from HDR and encoded on the graphics card", out.codec().label()));
    }

    private static String refusedText(Source source) {
        return source.refused().isEmpty() ? "" : " (the encoders tried for it refused to start)";
    }

    // Plans know a source's lines; its width is taken as 16:9's, which only a codec's largest size could turn on.
    static int width(int lines) {
        return (lines * 16 + 8) / 9;
    }
}
