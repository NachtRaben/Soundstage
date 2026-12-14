package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;
import com.nachtraben.soundstage.core.video.StationCard;
import com.nachtraben.soundstage.hive365.armaweave.HivePopups;
import dev.armadeus.armalib.ui.ArtworkCache;
import dev.armadeus.armalib.ui.StreamingTexture;
import dev.armadeus.armalib.ui.surface.WorldSurface;
import lombok.Getter;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.nachtraben.soundstage.client.video.PageCss.px;

// A featured station's look on a now-playing card as an ArmaWeave page in the station app's TV units, laid over the
// card's GPU scene (background and spectrum) by the compose pass. It is published only when what it shows changes.
public final class StationCardPage {
    private static final String PAGE = "station-card.html";
    private final Model model = new Model();
    private final PageTexture page = new PageTexture("station_card_page");
    private int width, height;
    // What the page was last filled from; a step that brings the same is not published again.
    private @Nullable StationCard.Shown shown;
    private String coverUrl = "";
    private String back = "";
    private int arts;
    static final String BARE_BACKGROUND = "background: #0e0e0e;";

    public record Tile(String style, String textWidth, String label, String title, String artist, String art) {}

    @Getter
    public static final class Model {
        String back = "";
        String colours = "";
        String tv = "";
        String station = "";
        String avatar = "";
        String onAir = "";
        String nameTop = "";
        boolean sub;
        boolean live;
        String autoDj = "";
        String show = "";
        String djftw = "";
        String cover = "";
        String logoAt = "";
        String stationAt = "";
        String onairAt = "";
        String nameW = "";
        String fit = "";
        String beeFit = "";
        String titleWidth = "";
        String poonAt = "";
        String choonAt = "";
        String artAt = "";
        String colAt = "";
        String title = "";
        String artist = "";
        String elapsed = "";
        String total = "";
        String poon = "";
        String choon = "";
        List<Tile> tiles = List.of();
    }

    void show(StationCard.Shown shown, String coverUrl, int width, int height) {
        StationNowPlaying np = shown.np();
        if (page.surface() == null || width != this.width || height != this.height) {
            float u = StationCard.layout(width, height, np).u();
            close();
            page.open(PAGE, model, width / u, height / u, u, !GpuCompose.available());
            this.width = width;
            this.height = height;
        }
        String back = GpuCompose.available() ? "" : BARE_BACKGROUND;
        StationNowPlaying.Played last = np.history().isEmpty() ? null : np.history().get(0);
        boolean next = !np.live() && !np.nextTitle().isEmpty();
        // Which pictures the artwork cache holds, so one arriving later draws the page again.
        int arts = (!np.placeholderArt() && hasArt(coverUrl) ? 1 : 0) | (np.live() && hasArt(np.djArt()) ? 2 : 0)
                | (last != null && hasArt(last.art()) ? 4 : 0) | (next && hasArt(np.nextArt()) ? 8 : 0);
        if (shown.equals(this.shown) && coverUrl.equals(this.coverUrl) && back.equals(this.back) && arts == this.arts) {
            return;
        }
        this.shown = shown;
        this.coverUrl = coverUrl;
        this.back = back;
        this.arts = arts;
        String played = last == null ? "" : last.art();
        fill(model, shown, art(arts, 1, coverUrl), art(arts, 2, np.djArt()), art(arts, 4, played),
                art(arts, 8, np.nextArt()), back, width, height);
        WorldSurface surface = page.surface();
        surface.publish();
        surface.repaint();
    }

    static void fill(Model m, StationCard.Shown shown, String cover, String avatar, String playedArt, String nextArt,
                     String back, int width, int height) {
        StationNowPlaying np = shown.np();
        StationCard.Labels labels = shown.labels();
        StationCard.Layout lay = StationCard.layout(width, height, np);
        float u = lay.u();
        StationNowPlaying.Played last = np.history().isEmpty() ? null : np.history().get(0);
        boolean next = !np.live() && !np.nextTitle().isEmpty();
        m.back = back;
        m.colours = HivePopups.colours(shown.tokens());
        boolean tall = lay.portrait();
        m.logoAt = tall ? "left: 24px;" : "";
        m.stationAt = tall ? "left: 65px;" : "";
        m.onairAt = tall ? "left: 24px; width: 492px;" : "";
        m.nameW = "width: " + (tall ? "330px;" : "654px;");
        m.tv = "left: " + px((width / u - lay.w()) / 2) + "; top: " + px((height / u - lay.h()) / 2) + "; width: "
                + px(lay.w()) + "; height: " + px(lay.h()) + ";";
        m.titleWidth = "width: " + px(lay.colW() - 48) + ";";
        m.poonAt = "left: " + px(lay.portrait() ? 150 : 118) + ";";
        m.choonAt = "left: " + px(lay.portrait() ? 270 : 238) + ";";
        m.station = labels.station();
        m.avatar = avatar;
        m.onAir = np.onAirName();
        m.sub = !np.live() || !np.show().isEmpty();
        m.nameTop = "top: " + (m.sub ? "10px" : "19px") + ";";
        m.live = np.live();
        m.autoDj = labels.autoDj();
        m.show = np.show();
        m.djftw = labels.djftw();
        m.cover = cover;
        float side = lay.artSide();
        m.artAt = "left: " + px(lay.artX()) + "; top: " + px(lay.artY()) + "; width: " + px(side) + "; height: "
                + px(side)
                + ";";
        m.fit = "width: " + px(side) + "; height: " + px(side) + ";";
        m.beeFit = "width: " + px(side / 2) + "; height: " + px(side * 0.42f) + ";";
        m.colAt = "left: " + px(lay.colX()) + "; top: " + px(lay.colTop()) + "; width: " + px(lay.colW()) + ";";
        m.title = np.title();
        m.artist = np.artist();
        String time = shown.time();
        int split = time.indexOf('|');
        m.elapsed = split < 0 ? time : time.substring(0, split);
        m.total = split < 0 ? "" : time.substring(split + 1);
        m.poon = labels.poon();
        m.choon = labels.choon();
        int count = (last != null ? 1 : 0) + (next ? 1 : 0);
        float tileW = count == 0 ? 0 : (lay.colW() - 32 - 12 * (count - 1)) / count;
        String textWidth = "width: " + px(tileW - 76) + ";";
        List<Tile> tiles = new ArrayList<>();
        float tx = 16;
        if (last != null) {
            tiles.add(new Tile(tile(tx, tileW), textWidth, labels.justPlayed().toUpperCase(Locale.ROOT), last.title(),
                    last.artist(), playedArt));
            tx += tileW + 12;
        }
        if (next) {
            tiles.add(new Tile(tile(tx, tileW), textWidth, labels.upNext().toUpperCase(Locale.ROOT), np.nextTitle(),
                    np.nextArtist(), nextArt));
        }
        m.tiles = List.copyOf(tiles);
    }

    // The page's picture once it has drawn, for the compose pass to lay over the scene; null until then.
    @Nullable StreamingTexture texture() {
        return page.texture();
    }

    void seen() {
        page.seen(width * (float) height);
    }

    long composites() {
        return page.composites();
    }

    // The page drawn on its own, where pictures cannot be drawn on the GPU.
    @Nullable ClientVideoReceivers.Frame frame() {
        seen();
        ResourceLocation id = page.id();
        return id == null ? null : new ClientVideoReceivers.Frame(id, width, height, Long.MIN_VALUE);
    }

    void close() {
        page.close();
        shown = null;
    }

    // Whether the artwork cache holds the picture and covers are shown at all.
    private static boolean hasArt(String url) {
        return url != null && !url.isEmpty() && SoundstageAppearance.get().trackChangeToastArtwork()
                && ArtworkCache.get(url) != null;
    }

    // A host texture from the artwork cache, where its bit says the picture is shown.
    private static String art(int arts, int bit, String url) {
        return (arts & bit) == 0 ? "" : "mc:art:" + url;
    }

    private static String tile(float x, float w) {
        return "left: " + px(x) + "; width: " + px(w) + ";";
    }
}
