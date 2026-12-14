package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.core.view.ReceiverView;
import com.nachtraben.soundstage.network.DisplayUnlinkC2SPacket;
import com.nachtraben.soundstage.network.ScreenFitModeC2SPacket;
import dev.armadeus.armaweave.bind.UiAction;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

// The receiver's Displays tab: what its screens show, which everyone near it shares and its lock guards.
public final class DisplaysPart {
    private final Supplier<ReceiverView> server;
    private final Consumer<Object> send;
    private final BooleanSupplier editable;
    private final BooleanSupplier picture;
    private final Runnable togglePicture;
    private final PerChange<Built> built = new PerChange<>(this::build);

    private record Built(List<Wall> walls, int unloaded) {
    }

    private final PageWorld game;

    DisplaysPart(PageWorld game, Supplier<ReceiverView> server, Consumer<Object> send, BooleanSupplier editable,
                 BooleanSupplier picture, Runnable togglePicture) {
        this.game = game;
        this.server = server;
        this.send = send;
        this.editable = editable;
        this.picture = picture;
        this.togglePicture = togglePicture;
    }

    // A display by its anchor, the lowest row's leftmost screen, whose fit mode the whole display follows.
    public record Wall(String id, PagePos anchor, int width, int height, String facing, String position, String fit) {
    }

    private Wall wall(ReceiverView.Wall shown) {
        PagePos anchor = PageGame.unpack(shown.anchor());
        return new Wall(anchor.id(), anchor, shown.width(), shown.height(),
                game.text("gui.soundstage.receiver.facing." + shown.facingName()), anchor.toString(),
                shown.fill() ? "Fill" : "Fit");
    }

    public boolean isVideo() { return picture.getAsBoolean(); }

    public List<Wall> getWalls() { return built().walls(); }
    public int getUnloaded() { return built().unloaded(); }

    private Built built() {
        return built.get(server.get().displays(), game.language());
    }

    // The server lays out the displays; the rows are made again only when it sends a changed layout.
    private Built build() {
        ReceiverView.Displays displays = server.get().displays();
        List<Wall> walls = new ArrayList<>();
        for (ReceiverView.Wall shown : displays.walls()) walls.add(wall(shown));
        return new Built(StableList.frozen(walls), displays.unloaded());
    }

    @UiAction
    public void video(boolean on) { if (on != picture.getAsBoolean() && editable.getAsBoolean()) togglePicture.run(); }

    @UiAction
    public void fit(String wall, String mode) {
        PagePos anchor = anchor(wall);
        if (anchor != null && editable.getAsBoolean()) {
            send.accept(new ScreenFitModeC2SPacket(PageGame.block(anchor), PageGame.fitOrdinal("Fill".equals(mode))));
        }
    }

    @UiAction
    public void unlink(String wall) {
        PagePos anchor = anchor(wall);
        if (anchor != null && editable.getAsBoolean()) send.accept(new DisplayUnlinkC2SPacket(PageGame.block(anchor)));
    }

    private PagePos anchor(String id) {
        for (Wall wall : getWalls()) if (wall.id().equals(id)) return wall.anchor();
        return null;
    }
}
