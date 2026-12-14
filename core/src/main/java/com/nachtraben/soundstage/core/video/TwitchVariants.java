package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.hls.HlsVariant;

import java.util.ArrayList;
import java.util.List;

// Which rendition of a Twitch channel or a web playlist is passed to the viewers as it is: never converted, so the room
// decides among what the stream offers.
public final class TwitchVariants {

    private TwitchVariants() {}

    // The tallest within the screens (else the shortest) that fits each share and plays smoothly for every watcher,
    // in a codec they all show while one is offered, else H.264; none smooth: the tallest fitting; none fits: smallest.
    public static HlsVariant choose(List<HlsVariant> variants, int maxHeight, PictureRoom room) {
        List<HlsVariant> pictures = new ArrayList<>();
        List<HlsVariant> shown = new ArrayList<>();
        List<HlsVariant> h264 = new ArrayList<>();
        for (HlsVariant v : variants) {
            VideoCodec codec = VideoCodec.ofCodecs(v.codecs());
            if (v.height() <= 0 || codec == null) continue;
            pictures.add(v);
            if (room.passable().contains(codec)) shown.add(v);
            if (codec == VideoCodec.H264) h264.add(v);
        }
        List<HlsVariant> offered = !shown.isEmpty() ? shown : !h264.isEmpty() ? h264 : pictures;
        if (offered.isEmpty()) return null;
        int shortest = Integer.MAX_VALUE;
        for (HlsVariant v : offered) shortest = Math.min(shortest, v.height());
        int most = Math.max(maxHeight, shortest);
        List<HlsVariant> under = new ArrayList<>();
        for (HlsVariant v : offered) if (v.height() <= most) under.add(v);
        List<HlsVariant> fitting = new ArrayList<>();
        List<HlsVariant> smooth = new ArrayList<>();
        for (HlsVariant v : under) {
            if (!fits(v, room.maxBitsPerSecond())) continue;
            fitting.add(v);
            if (room.smooth().plays(VideoCodec.ofCodecs(v.codecs()), v.width() > 0 ? v.width()
                    : PictureSize.sixteenByNineWidth(v.height()), v.height(), v.frameRate())) {
                smooth.add(v);
            }
        }
        if (fitting.isEmpty()) return smallest(under);
        HlsVariant best = null;
        for (HlsVariant v : smooth.isEmpty() ? fitting : smooth) if (best == null || better(v, best)) best = v;
        return best;
    }

    // For sound alone: the variant that costs least to fetch, one with no picture first where the reader offers one; it
    // leaves those out of a master that offers pictures, as hls.js does.
    public static HlsVariant soundOnly(List<HlsVariant> variants) {
        HlsVariant best = null;
        for (HlsVariant v : variants) {
            boolean bare = VideoCodec.ofCodecs(v.codecs()) == null;
            boolean bestBare = best != null && VideoCodec.ofCodecs(best.codecs()) == null;
            if (best == null || bare && !bestBare || bare == bestBare && v.bandwidth() < best.bandwidth()) best = v;
        }
        return best;
    }

    // Taller first, then the higher rate, then the smaller stream, which is the newer codec where both are offered.
    private static boolean better(HlsVariant v, HlsVariant than) {
        if (v.height() != than.height()) return v.height() > than.height();
        if (v.frameRate() != than.frameRate()) return v.frameRate() > than.frameRate();
        return v.bandwidth() < than.bandwidth();
    }

    private static boolean fits(HlsVariant v, long maxBits) {
        return maxBits <= 0 || v.bandwidth() <= 0 || v.bandwidth() <= maxBits;
    }

    private static HlsVariant smallest(List<HlsVariant> variants) {
        HlsVariant best = null;
        for (HlsVariant v : variants) {
            if (best == null || v.bandwidth() < best.bandwidth()
                    || v.bandwidth() == best.bandwidth() && v.height() < best.height()) {
                best = v;
            }
        }
        return best;
    }
}
