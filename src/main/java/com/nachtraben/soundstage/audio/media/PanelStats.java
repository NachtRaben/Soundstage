package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.audio.AudioEncoder;
import com.nachtraben.soundstage.audio.AudioManager;
import com.nachtraben.soundstage.audio.AudioManagerState;
import com.nachtraben.soundstage.audio.video.VideoRelay;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.video.NoPictureReason;
import com.nachtraben.soundstage.core.video.PicturePressure;
import com.nachtraben.soundstage.core.video.ProcessorLoad;
import com.nachtraben.soundstage.core.video.VideoStream;
import com.nachtraben.soundstage.core.video.backend.Plan;
import com.nachtraben.soundstage.core.video.backend.ReceiverStats;
import com.nachtraben.soundstage.core.video.backend.ServerActivity;
import com.nachtraben.soundstage.core.video.backend.ServerVideoStats;
import dev.armadeus.armalib.media.ArmaMedia;
import dev.armadeus.armalib.media.MediaRuntime;
import dev.armadeus.armaweave.media.DecoderProvider;
import dev.armadeus.armaweave.media.settings.Consent;
import dev.armadeus.armaweave.media.settings.MediaSettings;
import dev.armadeus.armaweave.media.settings.Pack;
import dev.armadeus.armaweave.media.settings.PackState;
import dev.armadeus.armaweave.widgets.SettingsSource;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// What the server tells an operator who has the Video Decoders panel or a receiver's Stats tab open.
public final class PanelStats {

    private static final String PROVIDER = "media.provider.";
    private static final String ENABLED = ".enabled";
    static final String UNAVAILABLE = "unavailable";

    private PanelStats() {
    }

    public static ServerVideoStats build() {
        Plan.Server facts = ServerEncoders.PLANNER.server();
        List<ServerVideoStats.Row> rows = new ArrayList<>();
        int onCard = 0;
        int soundOnly = 0;
        int surround = 0;
        List<CopyRuns> copies = PictureCopies.listed();
        for (CopyRuns runs : copies) {
            CopyRuns.Panel panel = runs.panel();
            if (panel == null) continue;
            if (panel.soundOnly()) soundOnly++;
            if (panel.surround()) surround++;
            ServerVideoStats.Row row = panel.row();
            if (row == null || rows.size() >= ServerVideoStats.MAX_ROWS) continue;
            if (row.way() == ServerVideoStats.Way.CARD) onCard++;
            rows.add(row);
        }
        return new ServerVideoStats(providers(), ArmaMedia.ffmpegFolder(), rows, strip(facts, onCard), notices(facts),
                activity(rows, soundOnly, surround), ServerEncoders.INSTANCE.rows());
    }

    // The server's decoders and downloads as the media module lists them; none until its decoder process is up.
    private static List<ServerVideoStats.Provider> providers() {
        MediaRuntime host = ArmaMedia.host();
        MediaSettings settings = host.settingsIfRunning();
        if (settings == null) return List.of();
        Map<String, DecoderProvider> byId = new HashMap<>();
        for (DecoderProvider p : settings.providers()) byId.put(p.id(), p);
        List<ServerVideoStats.Provider> out = new ArrayList<>();
        for (SettingsSource.Entry e : settings.state().entries()) {
            String path = e.path();
            if (!path.startsWith(PROVIDER) || !path.endsWith(ENABLED)) continue;
            String id = path.substring(PROVIDER.length(), path.length() - ENABLED.length());
            DecoderProvider provider = byId.get(id);
            ServerVideoStats.Provider listed = provider == null ? null
                    : provider(provider, e.title(), ServerDecoders.on(host, Boolean.TRUE.equals(e.value())));
            if (listed != null) out.add(listed);
        }
        for (Pack pack : settings.packs()) {
            PackState state = settings.state(pack.id());
            String shown = switch (state.code()) {
                case READY -> "ready";
                case DOWNLOADING -> "downloading";
                case FAILED -> "failed:" + state.reason();
                default -> "not_installed";
            };
            out.add(new ServerVideoStats.Provider(pack.id(), pack.title(), "", shown,
                    state.code() == PackState.Code.READY, true, agreement(settings.consent(pack.id()))));
        }
        return out;
    }

    // A decoder as the server's page lists it, or null for one that decodes nothing here (another platform's), as
    // the media page leaves it out on this computer.
    public static ServerVideoStats.Provider provider(DecoderProvider p, String title, boolean on) {
        if (p.codecs().isEmpty()) return null;
        return new ServerVideoStats.Provider(p.id(), title, codecLine(p), providerState(p.state()), on, false, "");
    }

    // Its codecs by the names players know, in alphabetical order.
    static String codecLine(DecoderProvider p) {
        List<String> names = new ArrayList<>();
        for (var c : p.codecs()) {
            String name = c.name();
            names.add(name.equals("AVC") ? "H.264" : name.equals("HEVC") ? "H.265" : name);
        }
        names.sort(null);
        return String.join(", ", names);
    }

    // A decoder's state as the page names it.
    static String providerState(DecoderProvider.State state) {
        return switch (state.code()) {
            case READY -> "ready";
            case UNSUPPORTED -> UNAVAILABLE;
            case NEEDS_PACK -> "not_installed";
            case DISABLED -> "off";
            case FAILED -> "failed:" + state.reason();
        };
    }

    // Who agreed to a download's terms and when, as "who|yyyy-mm-dd|carried from"; empty when nobody has.
    static String agreement(Consent consent) {
        if (consent == null) return "";
        String day = consent.when() == null ? "" : consent.when().atZone(ZoneOffset.UTC).toLocalDate().toString();
        String from = consent.carriedFrom() == null ? "" : consent.carriedFrom();
        return consent.who() + "|" + day + "|" + from;
    }

    // A receiver's picture as the panel shows it, and why a run that wanted one plays sound only.
    public record ReceiverPicture(ServerVideoStats.Row row, NoPictureReason noPicture) {
    }

    // Each receiver's picture by the relay that shows it, for the Status section.
    public static Map<Object, ReceiverPicture> picturesByReceiver() {
        Map<Object, ReceiverPicture> rows = new HashMap<>();
        for (CopyRuns runs : PictureCopies.listed()) {
            CopyRuns.Panel panel = runs.panel();
            if (panel != null && panel.row() != null && panel.owner() != null) {
                rows.put(panel.owner(), new ReceiverPicture(panel.row(), panel.noPicture()));
            }
        }
        return rows;
    }

    // One receiver as its Stats tab shows it: how its picture is made, at what rate, and who watches and hears it.
    public static ReceiverStats receiver(ResourceKey<Level> dimension, BlockPos pos) {
        ServerVideoStats.Row row = null;
        NoPictureReason noPicture = NoPictureReason.NONE;
        int rateTenths = 0;
        boolean surround = false;
        for (CopyRuns runs : PictureCopies.listed()) {
            CopyRuns.Panel panel = runs.panel();
            if (panel == null || panel.row() == null || !(panel.owner() instanceof VideoRelay relay)
                    || !relay.position().equals(pos) || !relay.level().dimension().equals(dimension)) {
                continue;
            }
            row = panel.row();
            noPicture = panel.noPicture();
            rateTenths = (int) Math.round(panel.rate() * 10);
            surround = panel.surround();
            break;
        }
        boolean passing = false;
        int watching = 0;
        for (VideoRelay relay : VideoRelay.live()) {
            if (!relay.position().equals(pos) || !relay.level().dimension().equals(dimension)) continue;
            passing = relay.passing();
            watching = relay.watcherIds().size();
            break;
        }
        int hearing = AudioManagerState.created()
                ? AudioManager.get().listeners(dimension, pos, System.nanoTime()).size() : 0;
        return new ReceiverStats(row, passing, noPicture, rateTenths, watching, hearing, surround);
    }

    // Referencing AudioManager builds it, so a server that never played anything is read as playing nothing.
    private static ServerVideoStats.Activity activity(List<ServerVideoStats.Row> rows, int soundOnly, int surround) {
        long now = System.nanoTime();
        int playing = 0;
        int sending = 0;
        Set<UUID> hearing = new HashSet<>();
        if (AudioManagerState.created()) {
            AudioManager manager = AudioManager.get();
            playing = manager.playingReceiverCount();
            for (AudioEncoder encoder : manager.encoders()) {
                List<UUID> listeners = encoder.listeners(now);
                if (listeners.isEmpty()) continue;
                sending++;
                hearing.addAll(listeners);
            }
        }
        Set<UUID> watching = new HashSet<>();
        long relayBytes = 0;
        long surroundBytes = 0;
        for (VideoRelay relay : VideoRelay.live()) {
            watching.addAll(relay.watcherIds());
            relayBytes += relay.heldBytes();
            surroundBytes += relay.surroundBytes();
        }
        return new ServerVideoStats.Activity(playing, ServerVideoStats.Pictures.of(rows),
                new ServerVideoStats.Sound(sending, soundOnly, surround),
                new ServerVideoStats.Audience(watching.size(), hearing.size()), ServerActivity.SERVER.rates(now),
                new ServerVideoStats.Memory(relayBytes, surroundBytes), ServerActivity.SERVER.totals());
    }

    private static ServerVideoStats.Strip strip(Plan.Server facts, int onCard) {
        ProcessorLoad.Reading reading = PictureCopies.lastReading();
        PicturePressure.Status status = PictureCopies.pressure().status(System.nanoTime());
        String change = status.last() == PicturePressure.Change.NONE ? ""
                : "gui.soundstage.page.decoders.change_" + status.last().name().toLowerCase(Locale.ROOT);
        return new ServerVideoStats.Strip(reading.measured() ? (int) Math.round(100 * reading.used()) : -1,
                PictureCopies.pictureCopies(), SoundstageConfig.get().maxPicturesEncoding(), change, status.settling(),
                status.resting(), facts.facts().cardEncodes(VideoStream.H264, 1920, 1080) ? onCard : -1);
    }

    private static List<String> notices(Plan.Server facts) {
        List<String> notices = new ArrayList<>();
        if (!facts.facts().cardEncodes(VideoStream.H264, 3840, 2160)
                || !facts.facts().cardDecodes(VideoStream.H264, 3840, 2160)) {
            notices.add("gui.soundstage.page.decoders.notice_needs_card");
        }
        return notices;
    }
}
