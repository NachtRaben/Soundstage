package com.nachtraben.soundstage.core.hive365;

// The station pages' size on a card: a 960 by 540 box turned to the card's orientation, so a display turned on its side
// keeps the same text size, and a tall card is laid out tall, as the app is on a device held upright.
public final class StationTvSize {
    public static final float LONG = 960, SHORT = 540;

    private StationTvSize() {
    }

    // Card pixels per page pixel.
    public static float scale(float cardWidth, float cardHeight) {
        if (cardHeight > cardWidth) return Math.min(cardWidth / SHORT, cardHeight / LONG);
        return Math.min(cardWidth / LONG, cardHeight / SHORT);
    }
}
