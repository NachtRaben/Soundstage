package com.nachtraben.soundstage.core.hive365;

public final class StationPalette {
    public record Tokens(int background, int card, int tonal, int accent, int onAccent, int onAirCard, int text,
                        int textSecondary, int textTertiary, int idle, int live, int chip, int nav, int navBorder,
                        int outline, int outlineStrong, int accentContainer) {}

    public static final Tokens HIVE_NIGHT = new Tokens(0xFF0E0E0E, 0xFF181818, 0xFF1E1E1E, 0xFFFFD100,
            0xFF131313, 0xFF1A1708, 0xFFF4F4F4, 0xFFB9B9B9, 0xFF8F8F8F, 0xFF3A3A3A, 0xFFFF4500, 0xFF1C1C1C, 0xFF151515,
            0xFF222222, 0xFF2E2E2E, 0xFF3A3A3A, 0xFF3A3208);

    public static final float MIN_SATURATION = 0.25f;
    public static final int SAMPLE = 48;
    private static final int BINS = 24;

    private StationPalette() {}

    // Pixels of the cover scaled to about SAMPLE x SAMPLE; null when it has no usable hue.
    public static Tokens derive(int[] pixels) {
        float[] hist = new float[BINS];
        float[] hsls = new float[pixels.length * 3];
        int n = 0;
        for (int p : pixels) {
            if ((p >>> 24) < 128) continue;
            float[] hsl = rgbToHsl(p);
            if (hsl[2] < 0.10f || hsl[2] > 0.95f || hsl[1] < 0.05f) continue;
            hsls[n * 3] = hsl[0];
            hsls[n * 3 + 1] = hsl[1];
            hsls[n * 3 + 2] = hsl[2];
            n++;
            hist[bin(hsl[0])] += 1f;
        }
        if (n == 0 || n < pixels.length / 20) return null;
        int best = 0;
        float bestW = -1f;
        for (int b = 0; b < BINS; b++) {
            float w = hist[b] + hist[(b + 1) % BINS] * 0.5f + hist[(b + BINS - 1) % BINS] * 0.5f;
            if (w > bestW) {
                bestW = w;
                best = b;
            }
        }
        double sx = 0, sy = 0, sSat = 0;
        int count = 0;
        for (int i = 0; i < n; i++) {
            float h = hsls[i * 3];
            int bin = bin(h);
            int d = Math.min((bin - best + BINS) % BINS, (best - bin + BINS) % BINS);
            if (d > 1) continue;
            double r = Math.toRadians(h);
            sx += Math.cos(r);
            sy += Math.sin(r);
            sSat += hsls[i * 3 + 1];
            count++;
        }
        if (count == 0) return null;
        float sat = (float) (sSat / count);
        if (sat < MIN_SATURATION) return null;
        float hue = (float) ((Math.toDegrees(Math.atan2(sy, sx)) + 360) % 360);
        return build(hue, sat);
    }

    static Tokens build(float hue, float sat) {
        float tint = clamp(sat, 0.18f, 0.35f);
        float accentSat = clamp(sat, 0.45f, 0.75f);
        int bg = hslToRgb(hue, tint, 0.09f);
        int accent = contrast(hue, accentSat, 0.80f, bg, 4.5, true);
        int onAccent = contrast(hue, 0.5f, 0.12f, accent, 4.5, false);
        int text = contrast(hue, 0.3f, 0.96f, bg, 7.0, true);
        int second = contrast(hue, 0.14f, 0.82f, bg, 4.5, true);
        int third = contrast(hue, 0.10f, 0.70f, bg, 4.5, true);
        return new Tokens(bg, hslToRgb(hue, tint, 0.14f), hslToRgb(hue, tint, 0.19f), accent, onAccent,
                hslToRgb(hue, 0.35f, 0.12f), text, second, third, hslToRgb(hue, tint, 0.27f), 0xFFFF4500,
                hslToRgb(hue, tint, 0.165f), hslToRgb(hue, tint, 0.115f), hslToRgb(hue, tint, 0.17f),
                hslToRgb(hue, tint, 0.21f), hslToRgb(hue, tint, 0.27f), hslToRgb(hue, 0.35f, 0.20f));
    }

    private static int contrast(float hue, float s, float l, int against, double ratio, boolean lighten) {
        int colour = hslToRgb(hue, s, l);
        for (int guard = 0; contrast(colour, against) < ratio && guard < 100; guard++) {
            l = lighten ? Math.min(1f, l + 0.01f) : Math.max(0f, l - 0.01f);
            colour = hslToRgb(hue, s, l);
        }
        return colour;
    }

    private static int bin(float h) {
        return Math.max(0, Math.min(BINS - 1, (int) (h / 360f * BINS)));
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    public static double luminance(int argb) {
        return 0.2126 * channel((argb >> 16) & 0xFF) + 0.7152 * channel((argb >> 8) & 0xFF)
                + 0.0722 * channel(argb & 0xFF);
    }

    private static double channel(int v) {
        double s = v / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    public static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    public static float[] rgbToHsl(int argb) {
        float r = ((argb >> 16) & 0xFF) / 255f, g = ((argb >> 8) & 0xFF) / 255f, b = (argb & 0xFF) / 255f;
        float mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
        float l = (mx + mn) / 2f;
        float d = mx - mn;
        if (d == 0f) return new float[]{0f, 0f, l};
        float s = d / (1f - Math.abs(2f * l - 1f));
        float h;
        if (mx == r) h = ((g - b) / d) % 6f;
        else if (mx == g) h = (b - r) / d + 2f;
        else h = (r - g) / d + 4f;
        h *= 60f;
        return new float[]{(h + 360f) % 360f, clamp(s, 0f, 1f), l};
    }

    public static int hslToRgb(float h, float s, float l) {
        float c = (1f - Math.abs(2f * l - 1f)) * s;
        float x = c * (1f - Math.abs((h / 60f) % 2f - 1f));
        float m = l - c / 2f;
        float r, g, b;
        if (h < 60f) { r = c; g = x; b = 0; }
        else if (h < 120f) { r = x; g = c; b = 0; }
        else if (h < 180f) { r = 0; g = c; b = x; }
        else if (h < 240f) { r = 0; g = x; b = c; }
        else if (h < 300f) { r = x; g = 0; b = c; }
        else { r = c; g = 0; b = x; }
        return 0xFF000000 | q(r + m) << 16 | q(g + m) << 8 | q(b + m);
    }

    private static int q(float v) {
        return Math.max(0, Math.min(255, (int) (v * 255f + 0.5f)));
    }
}
