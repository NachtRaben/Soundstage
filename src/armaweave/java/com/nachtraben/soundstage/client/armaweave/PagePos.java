package com.nachtraben.soundstage.client.armaweave;

// A block's place as the pages hold it; PageGame turns it into the game's own and back.
public record PagePos(int x, int y, int z) {
    public String id() { return x + "," + y + "," + z; }

    // The inverse of id(); null for an empty or malformed id.
    public static PagePos of(String id) {
        int a = id.indexOf(',');
        int b = a < 0 ? -1 : id.indexOf(',', a + 1);
        if (b < 0) return null;
        try {
            return new PagePos(Integer.parseInt(id, 0, a, 10), Integer.parseInt(id, a + 1, b, 10),
                    Integer.parseInt(id, b + 1, id.length(), 10));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public double distance(PagePos other) {
        double dx = x - other.x, dy = y - other.y, dz = z - other.z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    @Override
    public String toString() { return x + ", " + y + ", " + z; }
}
