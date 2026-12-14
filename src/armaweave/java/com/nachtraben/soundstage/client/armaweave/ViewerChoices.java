package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.network.SubtitleChoiceC2SPacket;
import dev.armadeus.armaweave.bind.UiAction;
import dev.armadeus.armaweave.bind.UiWritable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

// What each viewer chooses for themselves, the same from a display's menu and from the receiver's Displays tab; the
// lock does not apply. receiver may give null, for a display linked to none.
public final class ViewerChoices {
    private final Supplier<PagePos> receiver;
    private final Supplier<PagePos> sentFor;
    private final Consumer<Object> send;
    private final Runnable captionStyle;
    private PagePos held;

    private final PageWorld game;

    // sentFor is the block a subtitle choice names: the display whose menu it is, or the receiver.
    ViewerChoices(PageWorld game, Supplier<PagePos> receiver, Supplier<PagePos> sentFor, Consumer<Object> send,
                  Runnable captionStyle) {
        this.game = game;
        this.receiver = receiver;
        this.sentFor = sentFor;
        this.send = send;
        this.captionStyle = captionStyle;
    }

    public boolean isSubtitles() { return SoundstageAppearance.get().showSubtitles(); }
    @UiWritable
    public void setSubtitles(boolean on) { SoundstageAppearance.get().setShowSubtitles(on); }

    public List<PageWorld.Choice> getSubtitleTracks() { return game.subtitleTracks(receiver.get()); }

    // The chosen track's key, which the page's options carry; empty when no offered row sets it.
    public String getSubtitleTrack() {
        PagePos pos = receiver.get();
        String chosen = game.chosenSubtitleTrack(pos);
        return PageText.offers(game.subtitleTracks(pos), chosen) ? chosen : "";
    }

    public String getSubtitleTrackLabel() {
        PagePos pos = receiver.get();
        return PageText.labelOf(game.subtitleTracks(pos), game.chosenSubtitleTrack(pos));
    }

    @UiAction
    public void subtitleTrack(String key) {
        PagePos pos = receiver.get();
        if (pos == null || !game.subtitlesOffered(pos) || !PageText.offers(game.subtitleTracks(pos), key)) return;
        send.accept(new SubtitleChoiceC2SPacket(PageGame.block(sentFor.get()), key));
        game.rememberSubtitleTrack(pos, key);
    }

    private List<PageWorld.Choice> namesFrom;
    private List<PageWorld.Choice> names = List.of();

    // A frozen list is published as it is, so the rows are copied only when the game's languages change.
    public List<PageWorld.Choice> getSubtitleLanguages() {
        List<PageWorld.Choice> rows = game.subtitleLanguages();
        if (rows != namesFrom) {
            namesFrom = rows;
            names = StableList.frozen(new ArrayList<>(rows));
        }
        return names;
    }

    public String getSubtitleLanguage() {
        String code = SoundstageAppearance.get().subtitleLanguage();
        return PageText.offers(game.subtitleLanguages(), code) ? code : "";
    }

    @UiAction
    public void subtitleLanguage(String code) {
        if (PageText.offers(game.subtitleLanguages(), code)) SoundstageAppearance.get().setSubtitleLanguage(code);
    }

    public String getCaptionLook() { return game.captionLook(SoundstageAppearance.get().captionStyle()); }

    @UiAction
    public void captionStyle() { captionStyle.run(); }

    // The receiver's own card in each style, asked for each tick so the tiles keep stepping.
    public List<VisualizerTiles.Tile> getStyles() { return VisualizerTiles.tiles(game); }

    // The receiver the tiles draw, as the canvas names it; empty for a display linked to none.
    public String getReceiverId() {
        PagePos pos = receiver.get();
        return pos == null ? "" : pos.id();
    }

    // Keeps the receiver's cards while its tiles can show; holding again follows a receiver that changed.
    void holdCards() {
        PagePos pos = receiver.get();
        if (Objects.equals(pos, held)) return;
        releaseCards();
        if (pos == null) return;
        game.holdCards(pos);
        held = pos;
    }

    void releaseCards() {
        if (held == null) return;
        game.releaseCards(held);
        held = null;
    }

    @UiAction
    public void pointAt(String key) { VisualizerTiles.pointAt(key); }

    @UiAction
    public void pointOff(String key) { VisualizerTiles.pointOff(key); }

    @UiAction
    public void visualizer(String key) {
        if (PageText.offers(game.visualizers(), key)) SoundstageAppearance.get().setCardStyle(key);
    }
}
