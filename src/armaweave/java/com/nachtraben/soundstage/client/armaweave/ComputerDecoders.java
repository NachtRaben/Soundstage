package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.core.video.DecodeMetrics;
import com.nachtraben.soundstage.core.video.ProviderReasons;
import dev.armadeus.armalib.media.ArmaMedia;
import dev.armadeus.armaweave.media.Codec;
import dev.armadeus.armaweave.media.ProviderAttempt;
import dev.armadeus.armaweave.media.widgets.MediaPanel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// This computer's decoders on Soundstage's own page: the media module's settings model, its lines put in the page's
// rows, with this computer's own decoding figures on the decoder in use.
public final class ComputerDecoders {

    private static final int[] COLOURS = {0x4A90E2, 0xFF9800, 0x4CAF50, 0x9C27B0, 0x00BCD4, 0xE91E63, 0xFFC107,
            0x8BC34A};
    private static final int NO_DECODER = 0x9E9E9E;
    private static final String DASH = "–";
    private static final Map<String, Codec> NAMES = names();

    // One optional download: its name and what it adds in the engine's words, size and state, its licence line, links
    // and one button. Its decoders are switched in the list.
    public record Pack(String id, String title, String adds, String detail, boolean failed, String licenceLine,
                       String release, boolean installed, boolean busy, boolean agreeAgain) {
    }

    private volatile MediaPanel panel;
    private volatile String problem;
    private boolean asked;

    // Starts this computer's decoders if they have not started, off the game's thread.
    MediaPanel panel() {
        if (!asked) {
            asked = true;
            ArmaMedia.ready().whenComplete((host, failure) -> {
                if (failure != null) {
                    problem = String.valueOf(failure.getMessage());
                    return;
                }
                try {
                    panel = new MediaPanel(host.settings(), () -> { });
                } catch (Exception e) {
                    problem = String.valueOf(e.getMessage());
                }
            });
        }
        return panel;
    }

    String problem() {
        return problem;
    }

    // One figure of the decoder in use, for its opened line.
    public record Figure(String label, String value) {
    }

    // How the decoder in use is doing, in a word: nothing to say while no picture plays, else smooth or dropping.
    public enum Health {
        NONE("", ""), SMOOTH("health_smooth", "good"), DROPPING("health_dropping", "warn");

        public final String key;
        public final String kind;

        Health(String key, String kind) {
            this.key = key;
            this.kind = kind;
        }
    }

    public static Health health(DecodeMetrics.Snapshot m) {
        if (m == null || m.provider() == null || m.shown() == 0 && Double.isNaN(m.filmRate())) return Health.NONE;
        return m.missed() > 0 ? Health.DROPPING : Health.SMOOTH;
    }

    // Each line's chip follows the decoder in use and the attempts that passed the others over, as the snapshot holds
    // them now.
    public static List<DecodersModel.Decoder> lines(List<MediaPanel.Line> providers, DecodeMetrics.Snapshot m,
                                                    String opened, DecodersModel.Words words) {
        List<DecodersModel.Decoder> out = new ArrayList<>();
        String inUse = m == null ? null : m.provider();
        for (int i = 0; i < providers.size(); i++) {
            MediaPanel.Line line = providers.get(i);
            boolean on = line.enabled();
            Chip chip;
            if (!on) chip = Chip.OFF;
            else if (line.id().equals(inUse)) chip = Chip.IN_USE;
            else if (passedOver(providers, m, line.id()) != null) chip = Chip.SKIPPED;
            else if (line.state() != null && !line.state().isEmpty()) chip = Chip.FAILED;
            else chip = Chip.READY;
            out.add(new DecodersModel.Decoder(line.id(), line.title(), "", hex(providers, line.id()),
                    on, true, i + 1, words.text(chip.key), chip.kind, line.id().equals(opened)));
        }
        return out;
    }

    // The engine lists every decoder that can't take the stream, wherever it stands in the order; one was passed over
    // only if it stands before the decoder in use, or nothing is in use, since the chain never reached the later ones.
    static ProviderAttempt passedOver(List<MediaPanel.Line> providers, DecodeMetrics.Snapshot m, String id) {
        ProviderAttempt attempt = ProviderReasons.of(m == null ? null : m.skipped(), id);
        if (attempt == null || m.provider() == null) return attempt;
        for (MediaPanel.Line line : providers) {
            if (line.id().equals(id)) return attempt;
            if (line.id().equals(m.provider())) return null;
        }
        return attempt;
    }

    // A computer decoder's state, and the chip the page shows for it.
    enum Chip {
        IN_USE("chip_in_use", "accent"), READY("chip_ready", "good"), SKIPPED("chip_skipped", "warn"),
        OFF("chip_off", "muted"), FAILED("chip_failed", "warn");

        final String key;
        final String kind;

        Chip(String key, String kind) {
            this.key = key;
            this.kind = kind;
        }
    }

    // What the box over the list says is decoding: nothing while every listed decoder is off, the decoder of the last
    // pictures while it is on (or, unlisted, still shows pictures), else nothing yet.
    public enum Now { OFF, NONE_YET, IN_USE }

    public static Now now(List<MediaPanel.Line> providers, DecodeMetrics.Snapshot m) {
        boolean anyOn = false;
        for (MediaPanel.Line line : providers) anyOn |= line.enabled();
        if (!anyOn) return Now.OFF;
        if (m == null || m.provider() == null) return Now.NONE_YET;
        MediaPanel.Line used = line(providers, m.provider());
        return (used == null ? m.shown() > 0 : used.enabled()) ? Now.IN_USE : Now.NONE_YET;
    }

    public static MediaPanel.Line line(List<MediaPanel.Line> providers, String id) {
        for (MediaPanel.Line line : providers) if (line.id().equals(id)) return line;
        return null;
    }

    // The opened line: what it decodes and where, its speed check, why it was passed over, why it is not working,
    // and the figures only the decoder in use has.
    public static DecodersModel.Details details(List<MediaPanel.Line> providers, MediaPanel.Line line,
                                                DecodeMetrics.Snapshot m, DecodersModel.Words words) {
        boolean inUse = m != null && line.id().equals(m.provider());
        String decodes = codecs(line.decodes());
        if (line.where() != null && !line.where().isEmpty()) decodes = decodes.isEmpty() ? line.where()
                : decodes + " · " + line.where();
        ProviderAttempt skipped = passedOver(providers, m, line.id());
        String problem = line.state() == null ? "" : line.state();
        String why = skipped == null ? "" : skipped.message();
        if (!inUse) {
            return new DecodersModel.Details(decodes, nonNull(line.speed()), skipped(skipped, words), why, problem,
                    "", "", "", "", List.of());
        }
        return new DecodersModel.Details(decodes, nonNull(line.speed()), skipped(skipped, words), why, problem,
                Long.toString(m.stops()), Long.toString(m.caughtUp()), measured(m.copyMs(), m.frameMs(), words),
                Long.toString(m.reopened()), figures(m, words));
    }

    private static String measured(double valueMs, double frameMs, DecodersModel.Words words) {
        return Double.isNaN(valueMs) ? "" : ofFrame(valueMs, frameMs, words);
    }

    // The engine's outcome in the player's words; its own message is only the line's tooltip.
    static String skipped(ProviderAttempt a, DecodersModel.Words words) {
        if (a == null) return "";
        return words.text(switch (a.outcome()) {
            case NOT_AVAILABLE -> "skip_not_available";
            case DECLINED_FORMAT -> "skip_declined";
            case FAILED_TO_OPEN -> "skip_failed_open";
            case FAILED_MID_STREAM -> "skip_failed_mid";
        });
    }

    // The decoder in use and its figures; a figure not measured is left out.
    public static List<Figure> figures(DecodeMetrics.Snapshot m, DecodersModel.Words words) {
        List<Figure> out = new ArrayList<>();
        if (m == null || m.provider() == null) return out;
        // Nothing shown and no film's rate in the last second: no picture is playing, so there is nothing to count.
        if (m.shown() > 0 || !Double.isNaN(m.filmRate())) {
            out.add(new Figure(words.text("col_shown"), shown(m, words)));
            out.add(new Figure(words.text("col_missed"), Long.toString(m.missed())));
        }
        if (!Double.isNaN(m.longestHoldMs())) out.add(new Figure(words.text("col_hold"), hold(m, words)));
        if (!Double.isNaN(m.readyAheadMs())) {
            out.add(new Figure(words.text("col_ready"), signedMs(m.readyAheadMs(), words)));
        }
        if (!Double.isNaN(m.decodeMs())) {
            out.add(new Figure(words.text("col_decode"), ofFrame(m.decodeMs(), m.frameMs(), words)));
        }
        return out;
    }

    static String codecs(String decodes) {
        return String.join(", ", ordered(decodes));
    }

    private static List<String> ordered(String decodes) {
        List<String> video = new ArrayList<>();
        List<String> rest = new ArrayList<>();
        if (decodes == null || decodes.isBlank()) return video;
        for (String name : decodes.split(",")) {
            String n = name.trim();
            if (n.isEmpty()) continue;
            Codec codec = NAMES.get(n);
            (codec != null && codec.isVideo() ? video : rest).add(n);
        }
        video.addAll(rest);
        return video;
    }

    private static Map<String, Codec> names() {
        Map<String, Codec> out = new HashMap<>();
        for (Codec c : Codec.values()) out.put(c.name(), c);
        out.put("H.264", Codec.AVC);
        out.put("H.265", Codec.HEVC);
        return Map.copyOf(out);
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }

    public static List<Pack> packs(List<MediaPanel.PackLine> lines) {
        List<Pack> out = new ArrayList<>();
        for (MediaPanel.PackLine k : lines) {
            out.add(new Pack(k.id(), k.title(), nonNull(k.detail()), k.size() + " · " + k.status(), k.failed(),
                    nonNull(k.attribution()), nonNull(k.release()), k.installed(), k.busy(), k.agreeAgain()));
        }
        return out;
    }

    // Each decoder keeps its colour in the list and the chart, whatever its place in the order: colours follow the
    // decoders' ids sorted, so no two of this computer's decoders share one while there are colours enough.
    static int rgb(List<MediaPanel.Line> providers, String id) {
        if (id == null) return NO_DECODER;
        int place = 0;
        boolean listed = false;
        for (MediaPanel.Line line : providers) {
            int order = line.id().compareTo(id);
            if (order == 0) listed = true;
            else if (order < 0) place++;
        }
        return COLOURS[listed ? place % COLOURS.length : Math.floorMod(id.hashCode(), COLOURS.length)];
    }

    static String hex(List<MediaPanel.Line> providers, String id) {
        return String.format(Locale.ROOT, "#%06X", rgb(providers, id));
    }

    // Pictures shown in the last second against the film's own rate: "20 of 24".
    static String shown(DecodeMetrics.Snapshot m, DecodersModel.Words words) {
        double rate = m.filmRate();
        if (Double.isNaN(rate)) return Integer.toString(m.shown());
        return words.text("shown_of", m.shown(), Math.round(rate));
    }

    // The longest any picture stayed up in the last second, beside the film's own frame time.
    static String hold(DecodeMetrics.Snapshot m, DecodersModel.Words words) {
        if (Double.isNaN(m.longestHoldMs())) return DASH;
        if (Double.isNaN(m.frameMs())) return words.text("ms", Math.round(m.longestHoldMs()));
        return words.text("hold_of", Math.round(m.longestHoldMs()), Math.round(m.frameMs()));
    }

    // A time beside the film's frame time: "15 ms of 42 ms".
    static String ofFrame(double valueMs, double frameMs, DecodersModel.Words words) {
        if (Double.isNaN(valueMs)) return DASH;
        String value = words.text("ms", String.format(Locale.ROOT, valueMs >= 10 ? "%.0f" : "%.1f", valueMs));
        return Double.isNaN(frameMs) ? value : words.text("copy_of", value, Math.round(frameMs));
    }

    static String signedMs(double value, DecodersModel.Words words) {
        return Double.isNaN(value) ? DASH : words.text("ms", String.format(Locale.ROOT, "%+.0f", value));
    }
}
