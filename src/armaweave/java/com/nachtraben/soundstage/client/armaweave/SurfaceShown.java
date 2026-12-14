package com.nachtraben.soundstage.client.armaweave;

import dev.armadeus.armaweave.bind.Actions;
import dev.armadeus.armaweave.data.Open;
import dev.armadeus.armaweave.embed.AppPage;
import dev.armadeus.armaweave.embed.ScrollIntoViewOptions;
import dev.armadeus.armaweave.embed.View;
import com.nachtraben.soundstage.client.armaweave.map.NodeMap;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;

// A layer of the game's screen on the new pipeline: the screen itself (layer 0) or a dialog opened over it.
final class SurfaceShown implements Shown {
    private static final ScrollIntoViewOptions INTO_VIEW = ScrollIntoViewOptions.DEFAULT
            .withBlock(ScrollIntoViewOptions.Position.NEAREST).withBehavior(ScrollIntoViewOptions.Behavior.INSTANT);

    private final View surface;
    private final int layer;
    private final Object model;

    SurfaceShown(View surface, int layer, Object model) {
        this.surface = surface;
        this.layer = layer;
        this.model = model;
    }

    View surface() { return surface; }

    int layer() { return layer; }

    Object model() { return model; }

    @Override
    // A model can still refresh as its page closes, clearing a notice; a closed view takes no more calls.
    public void refresh() {
        if (!surface.closed()) surface.publish(layer, model);
    }

    // The publish goes first, so an element the change brings in is on the page when the focus is asked for.
    @Override
    public void focus(String id) {
        if (surface.closed()) return;
        surface.publish(layer, model);
        surface.focusElement(id, true);
    }

    @Override
    public void reveal(String id) {
        if (surface.closed()) return;
        surface.publish(layer, model);
        surface.scrollIntoView(id, INTO_VIEW);
    }

    @Override
    public void paint(String name, Paint paint) {
        if (surface.closed()) return;
        surface.paint(name, (c, x, y, w, h, values) -> paint.paint(c, values, x, y, w, h));
    }

    @Override
    public void map(String name, NodeMap map) {
        if (!surface.closed()) surface.paint(name, MapView.slot(map, () -> { }));
    }

    @Override
    public void menu(String page, PageMenus.Menu model) {
        if (surface.closed()) return;
        try {
            int id = surface.openLayer(Open.menuAtPointer(),
                    AppPage.of(ArmaWeaveScreens.resources().address(page), model)
                    .withActions(new Actions().from(model)));
            model.closer(() -> {
                if (!surface.closed()) surface.closeLayer(id);
            });
        } catch (Exception e) {
            LoggerFactory.getLogger("Soundstage").debug("Could not open the menu {}", page, e);
        }
    }

    // The answer lands on the game's thread, where the model lives, and the page shows it at once.
    @Override
    public <T> void await(CompletableFuture<T> work, BiConsumer<T, Throwable> apply) {
        work.whenComplete((value, error) -> PageGame.GAME.execute(() -> {
            apply.accept(value, error instanceof CompletionException c && c.getCause() != null ? c.getCause() : error);
            refresh();
        }));
    }
}
