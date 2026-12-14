package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.client.gui.ClientArtwork;
import dev.armadeus.armalib.ui.ArtworkCache;
import dev.armadeus.armalib.ui.UiGraphics;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

// One Library page's pictures: each name gets its own texture before the picture arrives and its pixels later; a
// texture no row or tab names any more is let go, so a page holds only what it shows.
final class BrowseArt {
    // A picture that never arrives stops being asked for after this long.
    private static final long GIVE_UP_NANOS = 30_000_000_000L;
    private static int next;
    private final Map<String, String> ids = new HashMap<>();
    private final Map<String, Long> pending = new LinkedHashMap<>();

    String src(String token) {
        String key = ClientArtwork.rowKey(token);
        if (key == null) return null;
        String id = ids.get(key);
        if (id == null) {
            id = "soundstage:browse_art/" + next++;
            ids.put(key, id);
            UiGraphics.putTexture(id, 1, 1, new int[]{0}, false);
            pending.put(key, System.nanoTime());
            ArtworkCache.get(key);
        }
        return "mc:" + id;
    }

    // The names of the textures whose pixels arrived this tick.
    Set<String> tick(Set<String> into) {
        if (pending.isEmpty()) return into;
        long now = System.nanoTime();
        for (Iterator<Map.Entry<String, Long>> it = pending.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Long> asked = it.next();
            String key = asked.getKey();
            if (ArtworkCache.get(key) == null) {
                if (now - asked.getValue() > GIVE_UP_NANOS) it.remove();
                continue;
            }
            it.remove();
            BufferedImage image = ArtworkCache.copyImage(key);
            String id = ids.get(key);
            if (image == null || id == null) continue;
            UiGraphics.putTexture(id, image.getWidth(), image.getHeight(), pixels(image), false);
            into.add("mc:" + id);
        }
        return into;
    }

    // copyImage makes a fresh ARGB image each call, so its own pixels go up without a third copy.
    static int[] pixels(BufferedImage image) {
        if (image.getType() != BufferedImage.TYPE_INT_ARGB) {
            throw new IllegalStateException("The artwork cache gave a Library picture of image type "
                    + image.getType() + ", not ARGB");
        }
        return ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    }

    // Lets go of every texture whose name is not in shown.
    void keep(Set<String> shown) {
        for (Iterator<Map.Entry<String, String>> it = ids.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, String> held = it.next();
            if (shown.contains("mc:" + held.getValue())) continue;
            UiGraphics.releaseTexture(held.getValue());
            pending.remove(held.getKey());
            it.remove();
        }
    }

    void release() {
        for (String id : ids.values()) UiGraphics.releaseTexture(id);
        ids.clear();
        pending.clear();
    }
}
