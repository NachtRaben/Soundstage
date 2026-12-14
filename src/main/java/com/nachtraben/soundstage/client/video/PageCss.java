package com.nachtraben.soundstage.client.video;

import java.util.Locale;

// The CSS values the pages drawn over pictures are written in: lengths, colours and opacities.
final class PageCss {
    private PageCss() {
    }

    static String px(float v) {
        return String.format(Locale.ROOT, "%.2fpx", v);
    }

    // An ARGB colour as #rrggbbaa.
    static String colour(int argb) {
        return String.format(Locale.ROOT, "#%06x%02x", argb & 0xFFFFFF, argb >>> 24);
    }

    static String opacity(int alpha) {
        return String.format(Locale.ROOT, "%.3f", alpha / 255f);
    }
}
