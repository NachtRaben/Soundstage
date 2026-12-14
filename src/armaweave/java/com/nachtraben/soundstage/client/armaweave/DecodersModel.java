package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.block.ReceiverBlockEntity;
import com.nachtraben.soundstage.client.video.ClientDisplayInfo;
import com.nachtraben.soundstage.core.video.DecodeMetrics;
import com.nachtraben.soundstage.core.video.backend.ServerVideoStats;
import com.nachtraben.soundstage.network.ServerSettingsRows;
import dev.armadeus.armalib.ui.UiLinks;
import dev.armadeus.armaweave.bind.UiAction;
import dev.armadeus.armaweave.media.widgets.MediaPanel;
import lombok.AccessLevel;
import lombok.Setter;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// How an operator's server turns video into pictures, one line per decoder; this computer's decoders are ArmaLib's
// media page, which the computer view opens.
public class DecodersModel {
    private static final int[] COLOURS = {0xFF4A90E2, 0xFFFF9800, 0xFF4CAF50, 0xFF9E9E9E};
    // A switch just flipped stays as flipped until the server's next second agrees, or a few seconds pass.
    private static final long HOLD_NANOS = 4_000_000_000L;
    private static final String KEY = "gui.soundstage.page.decoders.";

    // One line of the list: its name, a short codec line, its switch and one status word. `id` is the provider's.
    public record Decoder(String id, String label, String codecs, String colour, boolean enabled, boolean switchable,
                          int rank, String status, String statusKind, boolean open) {
    }

    // What the opened line adds; an empty field is not shown. skippedWhy is the engine's own message, shown only as
    // a tooltip.
    public record Details(String decodes, String speed, String skipped, String skippedWhy, String problem,
                          String stopped, String caughtUp, String copy, String reopened,
                          List<ComputerDecoders.Figure> figures) {
    }

    private record Held(boolean value, long untilNanos) {}

    private final PagePos receiver;
    @Setter
    private PageHost host = PageHost.GAME;
    private final Map<String, Held> held = new HashMap<>();
    private Shown view;
    private boolean serverView;
    private boolean subscribed;
    private String opened;
    private final ComputerDecoders computer = new ComputerDecoders();
    private final DecodeChart chart = new DecodeChart(this::chartBars);
    private DecodeMetrics.Snapshot metrics;
    private long metricsAt;
    // A page that holds Stats itself switches to it in place instead of opening the receiver's page.
    @Setter(AccessLevel.PACKAGE)
    private Runnable statsInPage;

    private final PageWorld game;

    public DecodersModel(PageWorld game, PagePos receiver) {
        this.game = game;
        this.receiver = receiver;
    }

    // decoders-part.html reads everything through "dec", so one part serves the receiver's topic and the display's tab.
    public DecodersModel getDec() { return this; }

    // The server's view is an operator's alone, and the server sends its figures to operators alone.
    public boolean isServerOffered() { return receiver != null && game.operator(); }
    public boolean isServer() { return serverView && isServerOffered(); }

    @UiAction
    public void view(String which) {
        boolean server = "server".equals(which) && isServerOffered();
        if (server == serverView) return;
        serverView = server;
        opened = null;
        if (server) subscribe();
        else unsubscribe();
    }

    private void subscribe() {
        if (subscribed || receiver == null) return;
        subscribed = true;
        game.openServerStats(receiver);
    }

    private void unsubscribe() {
        if (!subscribed) return;
        subscribed = false;
        game.closeServerStats(receiver);
    }

    // What the lines show: the server's, or null while it has not answered yet. This computer has no lines here.
    public ServerVideoStats getStats() {
        return isServer() ? game.serverStats() : null;
    }

    // This computer's figures, read at most twice a second however often the page asks.
    private DecodeMetrics.Snapshot metrics() {
        long now = System.nanoTime();
        if (metrics == null || now - metricsAt > 500_000_000L) {
            metrics = game.decodeMetrics();
            metricsAt = now;
        }
        return metrics;
    }

    // Why this computer's decoders are not listed, when they could not start.
    public String getProblem() {
        return isServer() || computer.panel() != null || computer.problem() == null ? "" : computer.problem();
    }

    // The chart is this computer's; the server's pictures are counted on its Stats tab.
    public boolean isChartShown() {
        return !isServer() && computer.panel() != null;
    }

    private List<MediaPanel.Line> providers() {
        MediaPanel panel = isServer() ? null : computer.panel();
        return panel == null ? List.of() : panel.getProviders();
    }

    private DecodeChart.Bars chartBars() {
        return isServer() ? DecodeChart.Bars.NONE : DecodeChart.computer(metrics(), providers());
    }

    // What is decoding now, over the chart: the decoder in use, or that every decoder is off or none has decoded yet.
    public String getNowLine() {
        return switch (now()) {
            case OFF -> t("chart_off");
            case NONE_YET -> t("now_none");
            case IN_USE -> game.decoderTitle(metrics().provider());
        };
    }

    private ComputerDecoders.Now now() {
        MediaPanel panel = isServer() ? null : computer.panel();
        return panel == null ? ComputerDecoders.Now.NONE_YET : ComputerDecoders.now(panel.getProviders(), metrics());
    }

    public boolean isNowInUse() {
        return now() == ComputerDecoders.Now.IN_USE;
    }

    public String getNowColour() {
        return isNowInUse() ? ComputerDecoders.hex(providers(), metrics().provider()) : "";
    }

    private ComputerDecoders.Health health() {
        return isNowInUse() ? ComputerDecoders.health(metrics()) : ComputerDecoders.Health.NONE;
    }

    // Smooth or dropping pictures, in a word over the chart; the figures are in the decoder's opened line.
    public String getHealth() {
        ComputerDecoders.Health h = health();
        return h.key.isEmpty() ? "" : t(h.key);
    }

    public String getHealthKind() {
        return health().kind;
    }

    public String getPassLine() {
        return isServer() ? t("pass_short") : "";
    }

    // Where the server opens FFmpeg's libraries: the operators' folder, or the system's.
    public String getFolderLine() {
        ServerVideoStats stats = isServer() ? getStats() : null;
        if (stats == null) return "";
        return stats.folder().isEmpty() ? t("folder_system") : game.text(KEY + "folder_set", stats.folder());
    }

    public boolean isPacksOffered() {
        MediaPanel panel = isServer() ? null : computer.panel();
        return panel != null && panel.isPacksOffered();
    }

    public List<ComputerDecoders.Pack> getPacks() {
        MediaPanel panel = isServer() ? null : computer.panel();
        return panel == null ? List.of() : ComputerDecoders.packs(panel.getPacks());
    }

    public MediaPanel.Licence getLicence() {
        MediaPanel panel = isServer() ? null : computer.panel();
        return panel == null ? null : panel.getLicence();
    }

    // Pressing Download is the player's choice, recorded by the module as their consent to the pack's licence.
    @UiAction
    public void downloadPack(String id) {
        MediaPanel panel = computer.panel();
        if (panel != null && !isServer()) panel.download(id);
    }

    @UiAction
    public void updatePack(String id) {
        MediaPanel panel = computer.panel();
        if (panel != null && !isServer()) panel.update(id);
    }

    @UiAction
    public void removePack(String id) {
        MediaPanel panel = computer.panel();
        if (panel != null && !isServer()) panel.remove(id);
    }

    @UiAction
    public void showLicence(String id) {
        MediaPanel panel = computer.panel();
        if (panel != null && !isServer()) panel.showLicence(id);
    }

    @UiAction
    public void closeLicence() {
        MediaPanel panel = computer.panel();
        if (panel != null) panel.closeLicence();
    }

    @UiAction
    public void release(String url) {
        if (url != null && url.startsWith("https://")) ArmaWeaveScreens.ask(() -> UiLinks.confirm(URI.create(url)));
    }

    @UiAction
    public void checkLine(String id) {
        MediaPanel panel = computer.panel();
        if (panel != null && !isServer()) panel.check(id);
    }

    public String getIntro() {
        if (!isServer()) {
            MediaPanel panel = computer.panel();
            if (panel == null) return "";
            return panel.getProviders().isEmpty() ? t("intro_none") : t("intro_order");
        }
        return getStats() == null ? t("server_waiting") : t("intro_server_line");
    }

    private boolean held(String key, boolean actual) {
        Held was = held.get(key);
        if (was == null) return actual;
        if (was.value() == actual || System.nanoTime() > was.untilNanos()) {
            held.remove(key);
            return actual;
        }
        return was.value();
    }

    public List<Decoder> getDecoders() {
        if (!isServer()) {
            MediaPanel panel = computer.panel();
            return panel == null ? List.of()
                    : ComputerDecoders.lines(panel.getProviders(), metrics(), opened, keyWords);
        }
        ServerVideoStats stats = getStats();
        return stats == null ? List.of() : serverLines(stats.providers(), opened, keyWords);
    }

    // The server's decoders and downloads: name, codec line or agreement, one status word, nothing to switch here.
    public static List<Decoder> serverLines(List<ServerVideoStats.Provider> providers, String opened,
                                            Words words) {
        List<Decoder> out = new ArrayList<>();
        int k = 0;
        for (ServerVideoStats.Provider p : providers) {
            String colour = String.format(Locale.ROOT, "#%06X", COLOURS[k++ % COLOURS.length] & 0xFFFFFF);
            Chip chip = !p.pack() && !p.on() ? Chip.OFF : Chip.of(p.state());
            String line = p.pack() ? agreed(p.agreement(), words) : "";
            out.add(new Decoder(p.id(), p.title(), line, colour, p.on(), false, 0, words.text(chip.key), chip.kind,
                    p.id().equals(opened)));
        }
        return out;
    }

    // A server decoder's or download's state, as the server names it, and the chip the page shows for it.
    enum Chip {
        READY("chip_ready", "good"), DOWNLOADING("chip_downloading", "muted"),
        NOT_DOWNLOADED("chip_not_downloaded", "muted"), UNAVAILABLE("chip_unavailable", "muted"),
        OFF("chip_off", "muted"), FAILED("chip_failed", "danger"), UNKNOWN("chip_not_found", "warn");

        final String key;
        final String kind;

        Chip(String key, String kind) {
            this.key = key;
            this.kind = kind;
        }

        static Chip of(String state) {
            if (state.startsWith("failed:")) return FAILED;
            return switch (state) {
                case "ready" -> READY;
                case "downloading" -> DOWNLOADING;
                case "not_installed" -> NOT_DOWNLOADED;
                case "unavailable" -> UNAVAILABLE;
                case "off" -> OFF;
                default -> UNKNOWN;
            };
        }
    }

    // A download's agreement as the page says it: carried over from an earlier download, or who agreed and when.
    static String agreed(String agreement, Words words) {
        String[] parts = agreement.split("\\|", -1);
        if (parts.length < 3 || parts[0].isEmpty()) return words.text("not_agreed");
        if (!parts[2].isEmpty()) return words.text("agreed_carried", parts[2], parts[1]);
        return words.text("agreed_by", parts[0], parts[1]);
    }

    // The opened line's details, or null when none is open.
    public Details getDetails() {
        if (!isServer()) return computerDetails();
        ServerVideoStats stats = getStats();
        if (stats == null || opened == null) return null;
        for (ServerVideoStats.Provider p : stats.providers()) {
            if (!p.id().equals(opened)) continue;
            String problem = p.state().startsWith("failed:") ? p.state().substring("failed:".length()) : "";
            String decodes = p.pack() ? "" : ComputerDecoders.codecs(p.decodes());
            return new Details(decodes, "", "", "", problem, "", "", "", "", List.of());
        }
        return null;
    }

    private Details computerDetails() {
        MediaPanel panel = computer.panel();
        if (panel == null || opened == null) return null;
        MediaPanel.Line line = ComputerDecoders.line(panel.getProviders(), opened);
        return line == null ? null : ComputerDecoders.details(panel.getProviders(), line, metrics(), keyWords);
    }

    // How many lines the order holds: the last of them can move no later.
    public int getRanked() {
        if (!isServer()) {
            MediaPanel panel = computer.panel();
            return panel == null ? 0 : panel.getProviders().size();
        }
        return 0;
    }

    // An encoder of the server, the processor's or the graphics card's: one status word, its failure on a line of its
    // own, and a switch only where switching it here acts.
    public record Encoder(String id, String label, String codecs, String reason, String status, String statusKind,
                          boolean on, boolean switchable) {}

    public List<Encoder> getEncoders() {
        ServerVideoStats stats = isServer() ? getStats() : null;
        if (stats == null) return List.of();
        List<Encoder> out = new ArrayList<>();
        for (ServerVideoStats.Encoder e : stats.encoders()) {
            out.add(encoder(e, held("encoder:" + e.id(), e.on()), keyWords));
        }
        return out;
    }

    public static Encoder encoder(ServerVideoStats.Encoder e, boolean on, Words words) {
        String key;
        String kind;
        switch (e.state()) {
            case READY -> {
                key = on ? "chip_in_use" : "chip_off";
                kind = on ? "accent" : "muted";
            }
            case NEEDS_AGREEMENT -> {
                key = "chip_needs_agreement";
                kind = "muted";
            }
            case SWITCHED_OFF -> {
                key = "chip_off";
                kind = "muted";
            }
            default -> {
                key = "chip_failed";
                kind = "warn";
            }
        }
        // Every encoder has its switch but a pack's waiting for the operators' agreement, which the media page gives.
        boolean acts = e.state() != ServerVideoStats.EncoderState.NEEDS_AGREEMENT;
        String reason = e.state() == ServerVideoStats.EncoderState.FAILED ? e.reason() : "";
        String label = e.card() ? "encoder_card" : e.pack() ? "encoder_pack" : "encoder_system";
        return new Encoder(e.id(), words.text(label), e.codecs(), reason, words.text(key), kind, on, acts);
    }

    // The codec pack's encoders come only with the operators' agreement on the media page, so the page says where.
    public String getPackLine() {
        ServerVideoStats stats = isServer() ? getStats() : null;
        if (stats == null) return "";
        for (ServerVideoStats.Encoder e : stats.encoders()) {
            if (e.pack() && e.state() != ServerVideoStats.EncoderState.NEEDS_AGREEMENT) return "";
        }
        return t("encoder_pack_line");
    }

    // The server keeps the names switched off, so the whole list is sent with this one changed.
    @UiAction
    public void encoder(String id, boolean on) {
        ServerVideoStats stats = isServer() ? getStats() : null;
        if (stats == null) return;
        List<String> off = new ArrayList<>();
        for (ServerVideoStats.Encoder e : stats.encoders()) {
            if (!(e.id().equals(id) ? on : held("encoder:" + e.id(), e.on()))) off.add(e.id());
        }
        held.put("encoder:" + id, new Held(on, System.nanoTime() + HOLD_NANOS));
        game.serverSetting(ServerSettingsRows.ENCODERS_OFF, off);
    }

    public String getNotice() {
        ServerVideoStats stats = isServer() ? getStats() : null;
        return stats == null || stats.notices().isEmpty() ? "" : game.decoded(stats.notices().get(0));
    }

    public boolean isStopped() { return !isServer() && game.pictureStopped(receiver); }

    // Why there are no pictures to decode when the decoders are not at fault; empty when there is no such reason.
    public String getNoVideo() {
        IAudioReceiver block = isServer() || receiver == null ? null : game.receiver(receiver);
        if (block == null) return "";
        if (!block.isPlaying()) return t("no_video_nothing_playing");
        ClientDisplayInfo.Info info = game.displayInfo(receiver);
        boolean switchedOff = block instanceof ReceiverBlockEntity entity && !entity.isPictureEnabled();
        return switchedOff || info != null && !info.pictureExpected() ? t("no_video_no_picture") : "";
    }

    // A tap on a line opens its details, and a second tap closes them.
    @UiAction
    public void open(String id) {
        opened = id == null || id.equals(opened) ? null : id;
    }

    @UiAction
    public void enable(String id, boolean on) {
        if (isServer()) return;
        MediaPanel panel = computer.panel();
        MediaPanel.Line line = panel == null ? null : ComputerDecoders.line(panel.getProviders(), id);
        if (line != null && line.enabled() != on) panel.toggle(id);
    }

    // Earlier (-1) or later (1) in this computer's order, which the media panel keeps.
    @UiAction
    public void move(String id, int by) {
        if (isServer()) return;
        MediaPanel panel = computer.panel();
        for (int i = 0; panel != null && i < Math.abs(by); i++) {
            if (by < 0) panel.up(id);
            else panel.down(id);
        }
    }

    // A line dragged onto another takes its place in the order; lines that are off have no place to take.
    @UiAction
    public void moveTo(int fromRank, int toRank) {
        if (fromRank <= 0 || toRank <= 0 || fromRank == toRank) return;
        for (Decoder d : getDecoders()) {
            if (d.rank() == fromRank) {
                move(d.id(), toRank - fromRank);
                return;
            }
        }
    }

    @UiAction
    public void check() {
        if (isServer()) {
            action(ServerSettingsRows.CHECK_VIDEO);
            return;
        }
        MediaPanel panel = computer.panel();
        if (panel != null) panel.checkAll();
    }

    private void action(String action) {
        game.serverSettingAction(ServerSettingsRows.DECODERS, action);
    }

    // The receiver's Stats tab, where what each receiver is playing and sending is shown to operators.
    public boolean isStatsOffered() { return isServer(); }

    @UiAction
    public void openStats() {
        if (!isServerOffered()) return;
        if (statsInPage != null) {
            statsInPage.run();
            return;
        }
        PagePos pos = receiver;
        release();
        host.leave(null);
        ArmaWeaveScreens.openReceiverTab(pos, "stats");
    }

    // The page is going: the server stops sending its figures once no page asks for them.
    public void release() {
        serverView = false;
        unsubscribe();
    }

    public void attached(Shown view) {
        this.view = view;
        view.paint("decodechart", chart);
    }

    private String t(String key) { return game.text(KEY + key); }

    private String words(String key, Object... args) { return game.text(KEY + key, args); }

    private final Words keyWords = this::words;

    // The decoders' words by their key's last part, formatted as every other line of the page is.
    @FunctionalInterface
    public interface Words {
        String text(String key, Object... args);
    }
}
