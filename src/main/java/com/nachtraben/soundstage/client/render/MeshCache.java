package com.nachtraben.soundstage.client.render;

import com.nachtraben.soundstage.core.BakeRetention;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Bakes by key, each with variants by light, form and the pack's vertex format; every table's variants are kept by
// one retention, swept once a frame after the queued draws, so no queued draw names a closed bake. Render thread only.
final class MeshCache {

    private static final BakeRetention RETENTION = new BakeRetention();
    private static final List<BakeRetention.Entry> CLOSING = new ArrayList<>();
    private static boolean overLimitLogged;

    private static final class Variant extends BakeRetention.Entry {
        private final MeshCache table;
        private final Object key;
        private final int light;
        private final StaticMesh.Form form;
        private final boolean extended;
        private final StaticMesh.Baked baked;
        private Variant next;

        private Variant(MeshCache table, Object key, int light, StaticMesh.Form form, boolean extended,
                        StaticMesh.Baked baked) {
            this.table = table;
            this.key = key;
            this.light = light;
            this.form = form;
            this.extended = extended;
            this.baked = baked;
        }
    }

    private final Map<Object, Variant> variants = new HashMap<>();

    StaticMesh.Baked find(Object key, int light, StaticMesh.Form form, boolean extended) {
        for (Variant variant = variants.get(key); variant != null; variant = variant.next) {
            if (variant.light == light && variant.form == form && variant.extended == extended) {
                RETENTION.drawn(variant);
                return variant.baked;
            }
        }
        return null;
    }

    StaticMesh.Baked keep(Object key, int light, StaticMesh.Form form, boolean extended, StaticMesh.Baked baked) {
        Variant variant = new Variant(this, key, light, form, extended, baked);
        variant.next = variants.put(key, variant);
        RETENTION.add(variant, baked.bytes());
        baked.weighedBy = variant;
        return baked;
    }

    // A kept bake that made buffers after it was kept, a moving part's, weighs them too.
    static void reweigh(StaticMesh.Baked baked) {
        if (baked.weighedBy != null) RETENTION.resize(baked.weighedBy, baked.bytes());
    }

    static void sweep() {
        RETENTION.sweep(System.nanoTime(), CLOSING);
        closeAll(CLOSING);
        if (RETENTION.inViewOverLimit() && !overLimitLogged) {
            overLimitLogged = true;
            StaticMesh.LOGGER.info("Soundstage: the models in view take {} MB, over the {} MB it keeps; "
                    + "it keeps every model while it is drawn", RETENTION.bytes() >> 20,
                    BakeRetention.BYTE_LIMIT >> 20);
        }
    }

    static void closeAll() {
        RETENTION.removeAll(CLOSING);
        closeAll(CLOSING);
    }

    private static void closeAll(List<BakeRetention.Entry> closing) {
        for (int i = 0, n = closing.size(); i < n; i++) {
            Variant variant = (Variant) closing.get(i);
            variant.table.unlink(variant);
            variant.baked.close();
        }
        closing.clear();
    }

    private void unlink(Variant variant) {
        Variant head = variants.get(variant.key);
        if (head == variant) {
            if (variant.next == null) {
                variants.remove(variant.key);
            } else {
                variants.put(variant.key, variant.next);
            }
            return;
        }
        for (Variant before = head; before != null; before = before.next) {
            if (before.next == variant) {
                before.next = variant.next;
                return;
            }
        }
    }
}
