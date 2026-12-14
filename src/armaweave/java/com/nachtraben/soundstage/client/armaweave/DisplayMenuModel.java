package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.network.DisplayUnlinkC2SPacket;
import com.nachtraben.soundstage.network.ScreenFitModeC2SPacket;
import dev.armadeus.armaweave.bind.UiAction;
import lombok.Getter;
import lombok.Setter;

import java.util.Set;

// The menu a display opens on use: what the display stores for everyone, then what is only this computer's.
public class DisplayMenuModel {
    private static final long HELD_NANOS = 4_000_000_000L;
    private static final Set<String> TABS = Set.of("display", "visualizer", "subtitles", "decoders");
    // The tab last used reopens for the rest of the session, as the receiver's does.
    private static String lastTab = "display";

    private final ScreenBlockEntity screen;
    private final VisualizerTiles tiles;
    @Getter
    private final ViewerChoices you;
    @Getter
    private DecodersModel dec;
    @Getter
    private String tab = lastTab;
    @Setter
    private PageHost host = PageHost.GAME;
    // A pressed fit is shown until the server agrees, or for four seconds if it never does (a refusal).
    private Boolean fillSent;
    private long fillSentAt;

    private final PageWorld game;

    public DisplayMenuModel(PageWorld game, ScreenBlockEntity screen) {
        this.game = game;
        this.screen = screen;
        this.tiles = new VisualizerTiles(game);
        this.you = new ViewerChoices(game, this::receiver, () -> game.posOf(screen), game::send, () ->
                ArmaWeaveScreens.openCaptionStyle(host, display().anchor(), () -> ArmaWeaveScreens.openDisplay(host,
                        screen)));
    }

    public ScreenBlockEntity screen() { return screen; }

    private PagePos receiver() { return game.receiverOf(screen); }
    private PageWorld.Display display() { return game.displayOf(screen); }

    public int getWidth() { return display().width(); }
    public int getHeight() { return display().height(); }
    public boolean isLinked() { return receiver() != null; }

    public String getLink() {
        PagePos pos = receiver();
        return pos == null ? game.text("gui.soundstage.speaker.not_linked")
                : game.text("gui.soundstage.speaker.linked_to", pos.x(), pos.y(), pos.z());
    }

    public boolean isEditable() {
        PagePos pos = receiver();
        return pos != null && game.mayControl(game.receiver(pos));
    }

    public String getFit() {
        boolean fill = display().fill();
        if (fillSent != null && fillSent != fill && System.nanoTime() - fillSentAt < HELD_NANOS) fill = fillSent;
        else fillSent = null;
        return fill ? "Fill" : "Fit";
    }

    public String getDecoder() {
        return game.decoderName(receiver());
    }

    public boolean isSetupNeeded() { return game.needsSetup(receiver()); }

    public boolean isStopped() { return game.pictureStopped(receiver()); }

    // A game screen is hooked again on each surface it comes back with; the decoders part made for the last one goes.
    public void attached(Shown view) {
        view.paint("visualizer-tiles", tiles);
        if (tab.equals("visualizer")) you.holdCards();
        if (dec != null) dec.release();
        dec = new DecodersModel(game, receiver());
        dec.setHost(host);
        dec.attached(view);
    }

    public void closed() {
        you.releaseCards();
        if (dec != null) dec.release();
    }

    // The server's figures are asked for only while the tab that shows them is open.
    @UiAction
    public void tab(String tab) {
        if (!TABS.contains(tab)) return;
        if (!tab.equals("decoders") && dec != null) dec.view("computer");
        this.tab = tab;
        lastTab = tab;
        if (tab.equals("visualizer")) you.holdCards();
        else you.releaseCards();
    }

    @UiAction
    public void openReceiver() {
        PagePos pos = receiver();
        if (pos == null) return;
        host.leave(null);
        ArmaWeaveScreens.openReceiver(pos, false);
    }

    @UiAction
    public void fit(String mode) {
        if (!isEditable()) return;
        fillSent = "Fill".equals(mode);
        fillSentAt = System.nanoTime();
        game.send(new ScreenFitModeC2SPacket(PageGame.block(game.posOf(screen)), PageGame.fitOrdinal(fillSent)));
    }

    @UiAction
    public void unlink() {
        if (!isEditable()) return;
        game.send(new DisplayUnlinkC2SPacket(PageGame.block(game.posOf(screen))));
        close();
    }

    @UiAction
    public void close() { host.leave(game::closeScreen); }
}
