package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.core.video.CopyPace;
import com.nachtraben.soundstage.core.video.NoPictureReason;
import com.nachtraben.soundstage.core.video.backend.ReceiverStats;
import com.nachtraben.soundstage.core.video.backend.ServerActivity;
import com.nachtraben.soundstage.core.video.backend.ServerVideoStats;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

// The receiver's Stats tab, for operators: this receiver's picture and audience, then the whole server's. The server
// sends these figures to operators alone, once a second while a Stats tab or the Video Decoders page asks for them.
public class StatsModel {
    private static final String KEY = "gui.soundstage.page.stats.";
    private static final String DECODERS = "gui.soundstage.page.decoders.";
    private static final String COMMON = "gui.soundstage.page.common.";
    private static final String DASH = "–";

    public record Tile(String label, String value, String detail) {}

    public record Copy(String key, String place, String title, String way, String wayKind, String detail,
                       String pace, String cores, String state, String stateKind, String reason) {
    }

    private final PagePos pos;
    private final BooleanSupplier loaded;
    private final Supplier<String> audio;
    private final Supplier<String> subtitles;
    private boolean subscribed;

    private final PageWorld game;

    StatsModel(PageWorld game, PagePos pos, BooleanSupplier loaded, Supplier<String> audio,
               Supplier<String> subtitles) {
        this.game = game;
        this.pos = pos;
        this.loaded = loaded;
        this.audio = audio;
        this.subtitles = subtitles;
    }

    // Only an operator asks; the server answers nobody else, so a tab opened by anyone else would only wait.
    void open() {
        if (subscribed || !game.operator()) return;
        subscribed = true;
        game.openServerStats(pos);
    }

    void close() {
        if (!subscribed) return;
        subscribed = false;
        game.closeServerStats(pos);
    }

    public boolean isWaiting() { return game.serverStats() == null; }

    private ReceiverStats receiver() { return game.receiverStats(pos); }

    // The figures change once a second and the page polls far more often, so each list is made again only when what
    // it shows has changed.
    private record Seen(Object stats, boolean playing, String audio, String subtitles, Object language) {
        // The client keeps the server's last figures until newer
        // ones arrive, so the same object means the same figures.
        boolean same(Seen o) {
            return o != null && o.stats == stats && o.playing == playing && Objects.equals(o.audio, audio)
                    && Objects.equals(o.subtitles, subtitles) && o.language == language;
        }
    }

    private Seen receiverSeen, nowSeen, memorySeen, sinceSeen, copiesSeen;
    private List<Tile> receiverShown = List.of(), nowShown = List.of(), memoryShown = List.of(), sinceShown = List.of();
    private List<Copy> copiesShown = List.of();

    public List<Tile> getReceiver() {
        ReceiverStats r = receiver();
        boolean playing = loaded.getAsBoolean();
        Seen seen = new Seen(r, playing, audio.get(), subtitles.get(), game.language());
        if (!seen.same(receiverSeen)) {
            receiverSeen = seen;
            receiverShown = receiverTiles(r);
        }
        return receiverShown;
    }

    public List<Tile> getNow() {
        ServerVideoStats stats = game.serverStats();
        Seen seen = new Seen(stats, false, "", "", game.language());
        if (!seen.same(nowSeen)) {
            nowSeen = seen;
            nowShown = nowTiles(stats);
        }
        return nowShown;
    }

    // How much memory the server's picture queues and 5.1 buffers hold now, folded with the totals.
    public List<Tile> getMemory() {
        ServerVideoStats stats = game.serverStats();
        Seen seen = new Seen(stats, false, "", "", game.language());
        if (!seen.same(memorySeen)) {
            memorySeen = seen;
            memoryShown = stats == null ? List.of() : List.of(
                    new Tile(d("act_relay_queues"), bytes(stats.activity().memory().relayBytes()), ""),
                    new Tile(d("act_surround_buffers"), bytes(stats.activity().memory().surroundBytes()), ""));
        }
        return memoryShown;
    }

    public List<Tile> getSince() {
        ServerVideoStats stats = game.serverStats();
        Seen seen = new Seen(stats, false, "", "", game.language());
        if (!seen.same(sinceSeen)) {
            sinceSeen = seen;
            sinceShown = sinceTiles(stats);
        }
        return sinceShown;
    }

    private List<Tile> receiverTiles(ReceiverStats r) {
        if (r == null) return List.of();
        ServerVideoStats.Row row = r.picture();
        boolean playing = loaded.getAsBoolean();
        List<Tile> out = new ArrayList<>();
        out.add(picture(r, row, playing));
        out.add(size(r, row));
        out.add(ahead(row));
        out.add(new Tile(t("watching"), Integer.toString(r.watching()), ""));
        out.add(new Tile(t("hearing"), Integer.toString(r.hearing()), ""));
        out.add(row == null ? new Tile(t("processor"), DASH, "")
                : new Tile(t("processor"), String.format(Locale.ROOT, "%.2f", row.milliCores() / 1000.0),
                t("of_one_core")));
        String track = audio.get();
        // A named track already says its channels ("English 5.1"), so the layout is shown only for an unnamed one.
        out.add(new Tile(t("sound"), !playing ? DASH
                : track == null || track.isEmpty() ? t(r.surround() ? "surround" : "stereo") : track, ""));
        out.add(new Tile(t("subtitles"), playing ? subtitles.get() : DASH, ""));
        return out;
    }

    private Tile picture(ReceiverStats r, ServerVideoStats.Row row, boolean playing) {
        String label = t("picture");
        if (!playing) return new Tile(label, t("nothing_playing"), "");
        if (row == null) {
            if (r.passing()) return new Tile(label, t("picture_sent"), t("by_nothing"));
            if (r.noPicture() != NoPictureReason.NONE) {
                return new Tile(label, t("picture_sound_only"), game.text(r.noPicture().key()));
            }
            return new Tile(label, t("picture_none"), "");
        }
        if (row.state() != ServerVideoStats.State.RUNNING) {
            return new Tile(label, state(row.state()), game.decoded(row.reason()));
        }
        return switch (row.way()) {
            case PASSED_THROUGH -> new Tile(label, t("picture_sent"), t("by_nothing"));
            case PROVIDER -> new Tile(label, t("picture_sent"), t("by_addon"));
            case CARD -> new Tile(label, t("picture_converted"), t("by_card"));
            case PROCESSOR -> new Tile(label, t("picture_converted"), t("by_processor"));
            case SOUND_ONLY -> new Tile(label, t("picture_sound_only"),
                    r.noPicture() == NoPictureReason.NONE ? "" : game.text(r.noPicture().key()));
        };
    }

    private Tile size(ReceiverStats r, ServerVideoStats.Row row) {
        String label = t("size");
        String rate = r.frameRateTenths() <= 0 ? ""
                : game.text(KEY + "rate", String.format(Locale.ROOT, "%.1f", r.frameRateTenths() / 10.0)
                .replaceFirst("\\.0$", ""));
        if (row == null || row.way() == ServerVideoStats.Way.SOUND_ONLY) return new Tile(label, DASH, "");
        String step = row.stepLines() > 0 ? game.text(DECODERS + "step", row.stepLines()) : "";
        String detail = rate.isEmpty() ? step : step.isEmpty() ? rate : rate + " · " + step;
        if (row.width() > 0 && row.height() > 0) {
            return new Tile(label, row.width() + " × " + row.height(), detail);
        }
        return row.sourceHeight() > 0 ? new Tile(label, game.text(KEY + "lines", row.sourceHeight()), detail)
                : new Tile(label, DASH, detail);
    }

    private Tile ahead(ServerVideoStats.Row row) {
        String label = t("ahead");
        if (row == null) return new Tile(label, DASH, "");
        String seconds = game.text(KEY + "seconds", String.format(Locale.ROOT, "%.1f", row.aheadMillis() / 1000.0));
        // The server's own marks: a copy this far ahead waits on its reader, and one this fast is closing the gap.
        String pace = row.aheadMillis() >= CopyPace.FULL_AHEAD_MILLIS ? t("keeping_up")
                : row.paceTenths() <= 0 ? "" : row.paceTenths() >= CopyPace.KEEP_UP_SPEED * 10 ? t("catching_up")
                : t("falling_behind");
        return new Tile(label, seconds, pace);
    }

    private String state(ServerVideoStats.State state) {
        return game.text(DECODERS + "state_" + state.name().toLowerCase(Locale.ROOT));
    }

    public List<Copy> getCopies() {
        ServerVideoStats stats = game.serverStats();
        Seen seen = new Seen(stats, false, "", "", game.language());
        if (!seen.same(copiesSeen)) {
            copiesSeen = seen;
            copiesShown = StableList.frozen(copies(stats));
        }
        return copiesShown;
    }

    // A copy waiting on playback is not timed, and a picture sent as it is never is: they show no speed, not 0.
    private List<Copy> copies(ServerVideoStats stats) {
        if (stats == null) return List.of();
        List<Copy> out = new ArrayList<>();
        for (int i = 0; i < stats.rows().size(); i++) {
            ServerVideoStats.Row row = stats.rows().get(i);
            ServerVideoStats.Way way = row.way();
            String detail = "";
            if (way == ServerVideoStats.Way.PASSED_THROUGH || way == ServerVideoStats.Way.PROVIDER) {
                detail = game.text(DECODERS + "size_unchanged", row.sourceHeight());
            } else if (way != ServerVideoStats.Way.SOUND_ONLY) {
                detail = game.text(DECODERS + "size_copy", row.sourceHeight(), row.width(), row.height());
            }
            if (row.stepLines() > 0) {
                detail += (detail.isEmpty() ? "" : " · ") + game.text(DECODERS + "step", row.stepLines());
            }
            String pace = way == ServerVideoStats.Way.SOUND_ONLY || row.paceTenths() <= 0 ? ""
                    : game.text(KEY + "pace", String.format(Locale.ROOT, "%.1f", row.paceTenths() / 10.0),
                    String.format(Locale.ROOT, "%.0f", row.aheadMillis() / 1000.0));
            String wayKind = switch (way) {
                case PASSED_THROUGH, PROVIDER -> "good";
                case CARD -> "accent";
                case PROCESSOR -> "warn";
                case SOUND_ONLY -> "muted";
            };
            boolean running = row.state() == ServerVideoStats.State.RUNNING;
            out.add(new Copy(row.position() + ":" + i, PageGame.unpack(row.position()).toString(), row.title(),
                    game.text(DECODERS + "way_" + way.name().toLowerCase(Locale.ROOT)), wayKind, detail, pace,
                    String.format(Locale.ROOT, "%.2f", row.milliCores() / 1000.0), state(row.state()),
                    running ? "good" : "warn", running ? "" : game.decoded(row.reason())));
        }
        return out;
    }

    private Tile figure(String key, long value) { return new Tile(d(key), Long.toString(value), ""); }

    private Tile rate(String key, long now, long peak) {
        return new Tile(d(key), game.text(DECODERS + "act_rate", bytes(now), bytes(peak)), "");
    }

    private String bytes(long bytes) {
        if (bytes < 1000) return game.text(COMMON + "bytes", bytes);
        if (bytes < 1_000_000) return game.text(COMMON + "kilobytes", String.format(Locale.ROOT, "%.1f", bytes / 1e3));
        return game.text(COMMON + "megabytes", String.format(Locale.ROOT, "%.1f", bytes / 1e6));
    }

    private String perSecond(long bytes) {
        return game.text(COMMON + "per_second", bytes(bytes));
    }

    // The whole server now: what was the Video Decoders page's strip and activity, and everything it sends in all. A
    // reason a picture waits is a figure of its own while any picture waits for it, and gone once none does.
    private List<Tile> nowTiles(ServerVideoStats stats) {
        if (stats == null) return List.of();
        ServerVideoStats.Strip strip = stats.strip();
        ServerVideoStats.Activity a = stats.activity();
        ServerVideoStats.Pictures p = a.pictures();
        String change = strip.change().isEmpty() ? DASH : game.text(strip.change())
                + (strip.settling() ? " · " + d("settling") : strip.resting() ? " · " + d("resting") : "");
        List<Tile> out = new ArrayList<>();
        out.add(new Tile(d("strip_load"), strip.load() < 0 ? DASH : game.text(COMMON + "percent", strip.load()), ""));
        out.add(new Tile(d("strip_places"), strip.ceiling() > 0 ? strip.places() + " / " + strip.ceiling()
                : Integer.toString(strip.places()), ""));
        out.add(new Tile(d("strip_change"), change, ""));
        out.add(new Tile(d("strip_sessions"), strip.sessions() < 0 ? DASH : Integer.toString(strip.sessions()), ""));
        out.add(figure("act_on_processor", p.onProcessor()));
        out.add(figure("act_on_card", p.onCard()));
        out.add(figure("act_by_addon", p.byAddon()));
        out.add(figure("act_passed", p.passedOn()));
        for (ServerVideoStats.Waiting waiting : p.waiting()) {
            String words = state(waiting.state());
            String reason = waiting.reason().isEmpty() ? "" : game.decoded(waiting.reason());
            out.add(new Tile(words, Integer.toString(waiting.count()), reason));
        }
        out.add(figure("act_receivers_playing", a.receiversPlaying()));
        out.add(figure("act_sending_sound", a.sound().sending()));
        out.add(figure("act_sound_only", a.sound().soundOnly()));
        out.add(figure("act_surround", a.sound().surround()));
        out.add(figure("act_watching", a.audience().watching()));
        out.add(figure("act_hearing", a.audience().hearing()));
        ServerActivity.Rates sent = a.sent();
        out.add(rate("act_picture_data", sent.pictureBytesPerSecond(), sent.pictureBytesPeak()));
        out.add(rate("act_sound_data", sent.soundBytesPerSecond(), sent.soundBytesPeak()));
        out.add(new Tile(t("all_sent"), perSecond(sent.pictureBytesPerSecond() + sent.soundBytesPerSecond()), ""));
        out.add(new Tile(t("upload_cap"), sent.capBytesPerSecond() > 0
                ? perSecond(sent.capBytesPerSecond()) : t("upload_cap_none"), ""));
        return out;
    }

    private List<Tile> sinceTiles(ServerVideoStats stats) {
        if (stats == null) return List.of();
        ServerActivity.Totals since = stats.activity().since();
        return List.of(figure("act_conversions", since.conversions()), figure("act_passed", since.passes()),
                figure("act_steps_down", since.stepsDown()), figure("act_held_out", since.heldOut()),
                figure("act_given_up", since.givenUp()), figure("act_failed", since.failed()),
                figure("act_most", since.mostAtOnce()));
    }

    private String t(String key) { return game.text(KEY + key); }
    private String d(String key) { return game.text(DECODERS + key); }
}
