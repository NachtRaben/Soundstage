package com.nachtraben.soundstage.core.video;

import java.util.Collection;
import java.util.Locale;
import java.util.Set;

public final class Passthrough {

    // `why` names the plain reason a copy is made (a key under Why); `fallback` is what is sent when a copy made for
    // one viewer can't be, and `fitHeight` the tallest copy within the bandwidth.
    public record Decision(boolean pass, String detail, VideoStream stream, String why, String picture,
                           int cantShow, Decision fallback, int fitHeight) {
        public Decision {
            why = why == null ? "" : why;
            picture = picture == null ? "" : picture;
        }

        public Decision(boolean pass, String detail, VideoStream stream, String why, String picture, int cantShow) {
            this(pass, detail, stream, why, picture, cantShow, null, 0);
        }

        public Decision withFallback(Decision passing) {
            return new Decision(pass, detail, stream, why, picture, cantShow, passing, fitHeight);
        }

        // What is sent as it is: this decision when it passes, else the pass it falls back to, or null.
        public Decision passed() {
            return pass ? this : fallback;
        }

        public boolean forBandwidth() {
            return Why.BANDWIDTH.equals(why);
        }

        public Decision(boolean pass, String detail) {
            this(pass, detail, pass ? VideoStream.H264 : null);
        }

        public Decision(boolean pass, String detail, VideoStream stream) {
            this(pass, detail, stream, pass ? "" : Why.FORMAT, "", 0);
        }

        public static Decision copy(String reason) {
            return copy(Why.FORMAT, reason, "");
        }

        public static Decision copy(String why, String reason, String picture) {
            return new Decision(false, reason, null, why, picture, 0);
        }
    }

    // The plain reasons a picture is copied rather than sent as it is, as the Status section words them.
    public static final class Why {
        public static final String FORMAT = "format";
        public static final String SOURCE = "source";
        public static final String COLOURS = "colours";
        public static final String FRAME_RATE = "frame_rate";
        public static final String TOO_LARGE = "too_large";
        public static final String NO_VIEWER = "no_viewer";
        public static final String SOME_VIEWERS = "some_viewers";
        public static final String PACKET = "packet";
        public static final String BANDWIDTH = "bandwidth";

        private Why() {
        }
    }

    private static final Set<String> EIGHT_BIT_420 = Set.of("yuv420p", "yuvj420p");
    private static final Set<String> TEN_BIT_420 = Set.of("yuv420p10le", "yuv420p10be", "yuv420p10");
    private static final Set<String> HDR_MATRICES = Set.of("bt2020nc");
    private static final Set<String> WIDE_MATRICES = Set.of("bt2020nc", "bt2020c");

    private Passthrough() {
    }

    // What each viewer may be sent of one picture, in bits a second (0 for no limit); `capped` when the server's own
    // upload cap set it, which refuses a picture no copy fits rather than sending the smallest.
    public record Budget(long bitsPerViewer, boolean capped) {
        public static final Budget NONE = new Budget(0, false);

        public boolean limits() {
            return bitsPerViewer > 0;
        }
    }

    public static Decision decide(MediaProbe probe, Collection<VideoCapabilities> viewers, boolean outsideTs) {
        return decide(probe, viewers, outsideTs, Budget.NONE);
    }

    // A picture sent as it is that the server's cap held back lately is converted to fit, whatever its file says.
    public static Decision overTheCap(Decision passing, Budget budget) {
        if (!passing.pass() || !budget.limits()) return passing;
        return new Decision(false, String.format(Locale.ROOT, "its picture sent as it is went over the %.1f Mbit/s "
                + "each viewer may be sent", budget.bitsPerViewer() / 1e6), null, Why.BANDWIDTH, passing.picture(), 0,
                null, BandwidthRule.capHeight(budget.bitsPerViewer() / 1000));
    }

    // A source that is never converted, a live stream's rendition, sends its picture as it is whatever was decided; a
    // viewer who can't show it sees the set-up line.
    public static Decision asIs(Decision decided, MediaProbe probe) {
        if (decided == null || decided.pass() || !probe.hasVideo() || probe.videoCodec() == null) return decided;
        String pixels = probe.format().pixelFormat();
        int depth = pixels != null && TEN_BIT_420.contains(pixels) ? 10 : 8;
        VideoStream stream = new VideoStream(probe.videoCodec(), depth, transfer(probe.colour()));
        String picture = decided.picture().isEmpty() ? stream.describe() : decided.picture();
        return new Decision(true, picture + ", sent as it is although " + decided.detail(), stream, "", picture,
                decided.cantShow());
    }

    // `outsideTs` says whether the run can send AV1 and VP9, which only a run the media module reads can.
    public static Decision decide(MediaProbe probe, Collection<VideoCapabilities> viewers, boolean outsideTs,
                                  Budget budget) {
        if (!probe.hasVideo()) return Decision.copy("it has no picture");
        VideoCodec codec = probe.videoCodec();
        MediaProbe.VideoFormat format = probe.format();
        String pixels = format.pixelFormat();
        String picture = picture(codec == null ? format.codecName() == null ? "" : format.codecName()
                .toUpperCase(Locale.ROOT) : codec.label(), pixels, probe.pictureWidth(), probe.videoHeight());
        if (codec == null) {
            return Decision.copy(Why.FORMAT, "its picture is " + (format.codecName() == null ? "of an unknown kind"
                    : format.codecName().toUpperCase(Locale.ROOT)) + ", which is not passed through yet", picture);
        }
        if (codec.outsideTs() && !outsideTs) {
            return Decision.copy(Why.SOURCE, "its picture is " + codec.label()
                    + ", which this source does not pass through yet", picture);
        }
        int depth = pixels == null ? 0 : EIGHT_BIT_420.contains(pixels) ? 8 : TEN_BIT_420.contains(pixels) ? 10 : 0;
        if (depth == 0) {
            return Decision.copy(Why.FORMAT, "its picture is " + (pixels == null ? "of an unknown pixel format"
                    : pixels) + ", not 4:2:0 in 8 or 10 bits", picture);
        }
        VideoColour colour = probe.colour();
        VideoStream.Transfer transfer = transfer(colour);
        if (transfer != VideoStream.Transfer.SDR && depth < 10) {
            return Decision.copy(Why.FORMAT, "its HDR picture has 8 bits", picture);
        }
        VideoStream stream = new VideoStream(codec, depth, transfer);
        String unsuitable = unsuitable(stream, colour);
        if (unsuitable != null) return Decision.copy(Why.COLOURS, unsuitable, picture);
        if (probe.videoFrameRate() > 61) {
            return Decision.copy(Why.FRAME_RATE, "its picture is over 60 frames a second", picture);
        }
        int width = probe.pictureWidth();
        int height = probe.videoHeight();
        if (width > VideoCapabilities.MAX_SIDE || height > VideoCapabilities.MAX_SIDE) {
            return Decision.copy(Why.TOO_LARGE, "its picture is " + width + "x" + height
                    + ", more than a client can take", picture);
        }
        int able = 0;
        int leftOut = 0;
        for (VideoCapabilities viewer : viewers) {
            if (!viewer.counts()) continue;
            if (viewer.decodes(stream, width, height)) {
                able++;
            } else {
                leftOut++;
            }
        }
        String kind = stream.legacy() ? codec.label() : stream.describe();
        long bits = format.bitsPerSecond();
        String rate = bits > 0 ? String.format(Locale.ROOT, ", %.1f Mbit/s", bits / 1e6) : "";
        String others = leftOut == 0 ? "" : ", " + leftOut + " more can't show it";
        String sent = String.format(Locale.ROOT, "%s %dx%d%s", kind, width, height, rate);
        Decision passing = new Decision(true, String.format(Locale.ROOT, "%s, to %d %s%s", sent, able,
                able == 1 ? "viewer" : "viewers", others), stream, "", sent, leftOut);
        if (budget.limits() && bits > budget.bitsPerViewer()) {
            int fit = budget.capped() ? BandwidthRule.capHeight(budget.bitsPerViewer() / 1000)
                    : BandwidthRule.heightFor((int) Math.min(Integer.MAX_VALUE, budget.bitsPerViewer() / 1000));
            return new Decision(false, String.format(Locale.ROOT, "its picture is %.1f Mbit/s, more than the %.1f "
                    + "Mbit/s each viewer may be sent", bits / 1e6, budget.bitsPerViewer() / 1e6), null,
                    Why.BANDWIDTH, picture, 0, null, fit);
        }
        if (leftOut == 0) return passing;
        if (able == 0 && !stream.legacy()) {
            return Decision.copy(Why.NO_VIEWER, "no viewer's computer can decode " + kind + " at " + width + "x"
                    + height, picture);
        }
        // A copy every watcher shows, where the server can make one; where it can't, the others keep the picture as
        // it is and those who can't show it see the card.
        return Decision.copy(able == 0 ? Why.NO_VIEWER : Why.SOME_VIEWERS, leftOut + (leftOut == 1 ? " viewer"
                : " viewers") + " can't decode " + kind + " at " + width + "x" + height, picture).withFallback(passing);
    }

    // The source's picture as an operator who has to fix the file reads it: its kind, pixel format and size.
    private static String picture(String kind, String pixels, int width, int height) {
        StringBuilder out = new StringBuilder(kind == null ? "" : kind);
        if (pixels != null && !pixels.isEmpty()) out.append(out.length() > 0 ? " " : "").append(pixels);
        if (width > 0 && height > 0) out.append(out.length() > 0 ? " " : "").append(width).append('x').append(height);
        return out.toString();
    }

    // The picture's HDR transfer as a client's decoder is told of it: HLG, PQ for any other HDR, or SDR.
    public static VideoStream.Transfer transfer(VideoColour colour) {
        if (!colour.isHdr()) return VideoStream.Transfer.SDR;
        return VideoColour.HLG.equals(colour.effectiveTransfer()) ? VideoStream.Transfer.HLG : VideoStream.Transfer.PQ;
    }

    // Why a picture cannot be sent as it is whatever the viewers, or null. A client takes every HDR picture as
    // BT.2020 in limited range, and a picture of a newer kind in the colours its decoder reads from the stream.
    private static String unsuitable(VideoStream stream, VideoColour colour) {
        boolean newer = !stream.legacy();
        String range = stated(colour.range());
        if (stream.hdr()) {
            if (colour.colourWillBeOff()) return "its Dolby Vision profile 5 picture needs Dolby's own colour handling";
            String primaries = stated(colour.primaries());
            String matrix = stated(colour.matrix());
            if (primaries != null && !primaries.equals("bt2020") || matrix != null && !HDR_MATRICES.contains(matrix)) {
                return "its HDR picture is not in the BT.2020 colours a client shows";
            }
        } else if (newer && stated(colour.matrix()) != null && WIDE_MATRICES.contains(stated(colour.matrix()))) {
            return "its SDR picture is in the wide BT.2020 colours, which a client does not show";
        }
        if ((stream.hdr() || newer) && "pc".equals(range)) {
            return "its picture uses the full range of values, which a client does not show";
        }
        return null;
    }

    private static String stated(String value) {
        if (value == null) return null;
        String key = value.strip().toLowerCase(Locale.ROOT);
        return key.isEmpty() || key.equals("unknown") || key.equals("unspecified") ? null : key;
    }
}
