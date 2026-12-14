package com.nachtraben.soundstage.core;

import dev.armadeus.armalib.core.ui.ArtworkDecoder;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

public final class RelayedArtwork {
    public static final String PREFIX = "soundstage-art:";
    public static final String SMALL_SUFFIX = "/s";
    public static final int SMALL_SIDE = 160;
    public static final int LARGE_SIDE = 512;
    public static final int MAX_SOURCE_BYTES = 2 * 1024 * 1024;
    public static final int MAX_SOURCE_SIDE = 8192;
    public static final long MAX_SOURCE_PIXELS = 40_000_000L;
    public static final int MAX_ENCODED_BYTES = 900_000;
    public static final int TOKEN_LENGTH = 32;

    private static final Pattern TOKEN = Pattern.compile("[0-9a-f]{" + TOKEN_LENGTH + "}");

    public record Sizes(byte[] small, byte[] large) {
        public int bytes() {
            return small.length + large.length;
        }
    }

    private RelayedArtwork() {}

    public static String token(String url) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, TOKEN_LENGTH / 2);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // Library pictures come through the server, so the outside-sites switch does not hide them.
    public static boolean shown(String url, boolean outsideArtOn) {
        return url != null && !url.isBlank() && (outsideArtOn || url.startsWith(PREFIX));
    }

    public static boolean isToken(String token) {
        return token != null && TOKEN.matcher(token).matches();
    }

    public static String key(String token, boolean large) {
        return PREFIX + token + (large ? "" : SMALL_SUFFIX);
    }

    public static String tokenOfKey(String key) {
        if (key == null || !key.startsWith(PREFIX)) return null;
        String rest = key.substring(PREFIX.length());
        if (rest.endsWith(SMALL_SUFFIX)) rest = rest.substring(0, rest.length() - SMALL_SUFFIX.length());
        return isToken(rest) ? rest : null;
    }

    public static boolean isLargeKey(String key) {
        return key != null && !key.endsWith(SMALL_SUFFIX);
    }

    public static Sizes shrink(byte[] raw) throws IOException {
        BufferedImage image = decode(raw);
        return new Sizes(encode(scaled(image, SMALL_SIDE)), encode(scaled(image, LARGE_SIDE)));
    }

    // About twice the large size, read at every nth pixel: a full 40-megapixel read is 160 MB or more.
    private static final ArtworkDecoder.Limits LIMITS =
            new ArtworkDecoder.Limits(MAX_SOURCE_SIDE, MAX_SOURCE_PIXELS, 2 * LARGE_SIDE);

    static BufferedImage decode(byte[] raw) throws IOException {
        if (raw == null || raw.length == 0 || raw.length > MAX_SOURCE_BYTES) throw new IOException("no image");
        return ArtworkDecoder.readSubsampled(raw, LIMITS);
    }

    static BufferedImage scaled(BufferedImage image, int maxSide) {
        int w = image.getWidth(), h = image.getHeight();
        double factor = Math.min(1.0, (double) maxSide / Math.max(w, h));
        int tw = Math.max(1, (int) Math.round(w * factor)), th = Math.max(1, (int) Math.round(h * factor));
        BufferedImage current = image;
        int cw = w, ch = h;
        do {
            cw = Math.max(tw, cw / 2 < tw ? tw : cw / 2);
            ch = Math.max(th, ch / 2 < th ? th : ch / 2);
            BufferedImage next = new BufferedImage(cw, ch, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = next.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(current, 0, 0, cw, ch, null);
            } finally {
                g.dispose();
            }
            current = next;
        } while (cw != tw || ch != th);
        return current;
    }

    static byte[] encode(BufferedImage image) throws IOException {
        BufferedImage current = image;
        while (true) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(current, "png", out)) throw new IOException("could not write PNG");
            if (out.size() <= MAX_ENCODED_BYTES || current.getWidth() <= 16) return out.toByteArray();
            current = scaled(current, Math.max(current.getWidth(), current.getHeight()) * 3 / 4);
        }
    }
}
