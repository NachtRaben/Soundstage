package com.nachtraben.soundstage.client.armaweave;

import dev.armadeus.armaweave.bind.Actions;
import dev.armadeus.armaweave.bind.UiAction;
import dev.armadeus.armaweave.data.Open;
import dev.armadeus.armaweave.embed.AppPage;
import dev.armadeus.armaweave.embed.ElementBox;
import dev.armadeus.armaweave.embed.ElementHit;
import dev.armadeus.armaweave.embed.View;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

// Short messages over whatever is open in one window: a toast layer, which stands apart from the dialog stack, so a
// toast shows over any dialog and closing a dialog leaves it. Clicks pass through all but the toasts themselves.
public final class PageToasts {
    public static final long SHOW_NANOS = 5_000_000_000L;
    // An Undo stays a little longer, and still well inside the server's own keep.
    public static final long ACTION_NANOS = 8_000_000_000L;
    static final int MAX = 3;
    // The layer is closed from tick when its last message ends, long before the engine would end it.
    private static final float LAYER_SECONDS = 3600f;

    // kind is info, warn or refused; action is the button's words, or "" for none.
    public record Toast(int id, String text, String kind, String action) {}

    private record Held(Toast toast, Runnable action, long until) {}

    private final Supplier<View> surfaces;
    private final Function<String, String> address;
    private final LongSupplier clock;
    private final List<Held> held = new ArrayList<>();
    private List<Toast> shown = List.of();
    private int nextId = 1;
    private View on;
    private int layer = -1;
    private boolean changed;
    // Where the toasts sit, as the toast page's own style: the panel the player is looking at, or "" for the window.
    private String frame = "";

    public PageToasts(Supplier<View> surfaces) {
        this(surfaces, page -> ArmaWeaveScreens.resources().address(page), System::nanoTime);
    }

    // address finds the toast page where the window's own pages are read from.
    PageToasts(Supplier<View> surfaces, Function<String, String> address, LongSupplier clock) {
        this.surfaces = surfaces;
        this.address = address;
        this.clock = clock;
    }

    public void show(String text, String kind) {
        offer(text, kind, "", null);
    }

    // The same words again restart their toast instead of stacking; past MAX the oldest goes.
    public void offer(String text, String kind, String actionLabel, Runnable action) {
        if (text == null || text.isBlank()) return;
        held.removeIf(h -> h.toast.text().equals(text));
        while (held.size() >= MAX) held.remove(0);
        boolean acts = action != null && !actionLabel.isEmpty();
        held.add(new Held(new Toast(nextId++, text, kind, acts ? actionLabel : ""), acts ? action : null,
                clock.getAsLong() + (acts ? ACTION_NANOS : SHOW_NANOS)));
        changed = true;
        if (layer >= 0 && on != null) frame = frameOf(on);
        tick();
    }

    public List<Toast> getToasts() {
        if (changed) {
            List<Toast> out = new ArrayList<>(held.size());
            for (Held h : held) out.add(h.toast);
            shown = StableList.frozen(out);
            changed = false;
        }
        return shown;
    }

    @UiAction
    public void act(int id) {
        for (Held h : held) {
            if (h.toast.id() != id) continue;
            held.remove(h);
            changed = true;
            if (h.action != null) h.action.run();
            tick();
            return;
        }
    }

    @UiAction
    public void dismiss(int id) {
        if (held.removeIf(h -> h.toast.id() == id)) {
            changed = true;
            tick();
        }
    }

    // A toast belongs to the window it was shown in: one that closed or showed another page takes its toasts with it.
    public void tick() {
        View surface = surfaces.get();
        if (surface != null && surface.closed()) surface = null;
        if (surface != on) {
            close();
            View was = on;
            on = surface;
            if (was != null && !held.isEmpty()) {
                held.clear();
                changed = true;
            }
        }
        long now = clock.getAsLong();
        if (held.removeIf(h -> now - h.until >= 0)) changed = true;
        if (on == null) return;
        if (held.isEmpty()) {
            close();
            return;
        }
        if (layer < 0) open();
        else if (changed) on.publish(layer, this);
    }

    // Layers stack in the order they open, so a dialog opened after the toasts covers them: this opens them
    // again above it. A toast layer stands apart from the stack, so closing it never takes the dialog with it.
    public void raise() {
        if (layer < 0) return;
        close();
        tick();
    }

    // The next tick puts the toasts back if the layer was closed from outside while any are left.
    public void layerClosed(int id) {
        if (id == layer) layer = -1;
    }

    public String getFrame() { return frame; }

    // The topmost panel at the window's centre (an open dialog, else the page's own), up to its player bar if any.
    private static String frameOf(View view) {
        List<ElementHit> corner = view.elementsFromPoint(1, 1);
        if (corner.isEmpty()) return "";
        ElementBox all = corner.get(corner.size() - 1).box();
        float cx = all.x() + all.width() / 2;
        ElementBox panel = null;
        for (ElementHit hit : view.elementsFromPoint(cx, all.y() + all.height() / 2)) {
            if (hit.hasClass("panel")) {
                panel = hit.box();
                break;
            }
        }
        if (panel == null) return "";
        float bottom = panel.y() + panel.height();
        for (ElementHit hit : view.elementsFromPoint(cx, bottom - 2)) {
            if (hit.hasClass("panel")) break;
            if ("footer".equals(hit.tag())) bottom = Math.min(bottom, hit.box().y());
        }
        return String.format(Locale.ROOT, "left:%.0fpx;top:%.0fpx;width:%.0fpx;height:%.0fpx",
                panel.x(), panel.y(), panel.width(), Math.max(0, bottom - panel.y()));
    }

    private void open() {
        frame = frameOf(on);
        try {
            layer = on.openLayer(Open.toast(LAYER_SECONDS),
                    AppPage.of(address.apply("toast.html"), this)
                            .withActions(new Actions().from(this)));
        } catch (Exception e) {
            layer = -1;
            held.clear();
            changed = true;
            LoggerFactory.getLogger("Soundstage").debug("Could not show a message over the page", e);
        }
    }

    private void close() {
        if (layer < 0) return;
        int id = layer;
        layer = -1;
        if (on != null && !on.closed()) on.closeLayer(id);
    }
}
