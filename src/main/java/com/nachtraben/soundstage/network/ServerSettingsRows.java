package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.addon.AddonSettings;
import com.nachtraben.soundstage.addon.Requesters;
import com.nachtraben.soundstage.api.Requester;
import com.nachtraben.soundstage.api.SettingRow;
import com.nachtraben.soundstage.audio.AudioManagerState;
import com.nachtraben.soundstage.audio.YoutubeAccount;
import com.nachtraben.soundstage.audio.media.MediaFolder;
import com.nachtraben.soundstage.command.SoundstageCommand;
import com.nachtraben.soundstage.config.SettingChecks;
import com.nachtraben.soundstage.config.SettingIds;
import com.nachtraben.soundstage.config.SoundstageConfigSpec;
import com.nachtraben.soundstage.core.AudioSourceRegistry;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.core.YoutubeLibrary;
import com.nachtraben.soundstage.core.video.VideoStatusLines;
import dev.armadeus.armalib.config.Configs;
import dev.armadeus.armalib.media.ArmaMedia;
import dev.armadeus.armalib.config.OperatorSettings;
import dev.armadeus.armalib.config.SettingsPayloads;
import dev.armadeus.armalib.core.config.ConfigSpec;
import dev.armadeus.armalib.core.config.SettingsView;
import dev.armadeus.armalib.platform.Players;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// Soundstage's own lines on the operators' settings page, beside the settings ArmaLib lists from the spec: the YouTube
// sign-in, Video Decoders, the add-ons' lines and the Status cards.
public final class ServerSettingsRows implements OperatorSettings.Rows {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    public static final String MOD = SoundstageInit.MODID;
    public static final String YOUTUBE = SettingIds.id("sources.enableYoutube");
    public static final String YOUTUBE_CLIENTS = SettingIds.id("general.youtubeClients");
    // Android VR's own YouTube sign-in, a line of Soundstage's beside the TV one on the YouTube switch.
    public static final String YOUTUBE_VR = SettingIds.SPEC + "/youtube_vr";
    public static final String YOUTUBE_SUPPORT = SettingIds.SPEC + "/youtube_support";
    public static final String MEDIA_FOLDER = SettingIds.id("sources.enableMediaFolder");
    public static final String MAX_UPLOAD = SettingIds.id("video.maxUploadKbps");
    // A line of Soundstage's own: Video Decoders, opened on the operator's game, and its check and download.
    public static final String DECODERS = SettingIds.SPEC + "/decoders";
    // Opens the sound model page in the operator's own game; the server holds nothing for this row.
    public static final String TUNING = SettingIds.SPEC + "/tuning";
    public static final String ENCODERS_OFF = SettingIds.id("video.encodersOff");
    public static final String OPEN = "open";
    public static final String CHECK_VIDEO = "check";
    public static final String COPY = "copy";

    private static final String STATUS = "gui.soundstage.server_settings.status.";
    private static final String CARD = "gui.soundstage.server_settings.card.";
    private static final String VIDEO_GROUP = "gui.soundstage.server_settings.group.video";

    private ServerSettingsRows() {}

    public static void init() {
        OperatorSettings.rows(MOD, new ServerSettingsRows());
    }

    public static void forget(UUID player) {
        YoutubeAccount.cancelSignIn(player);
    }

    // Everyone with the page open sees what changed, as after a file reload or a check that answered.
    public static void refresh() {
        OperatorSettings.refresh(MOD);
    }

    @Override
    public void opened(ServerPlayer viewer) {
        for (YoutubeAccount.Account account : YoutubeAccount.Account.values()) {
            YoutubeAccount.check(account, false, ServerSettingsRows::refresh);
        }
    }

    @Override
    public List<SettingsView.Row> rows(ServerPlayer viewer) {
        List<SettingsView.Row> rows = new ArrayList<>();
        rows.add(SettingsView.Row.builder(DECODERS, SettingsView.Kind.BUTTON)
                .title("gui.soundstage.page.server.decoders_title", "Video Decoders")
                .help("gui.soundstage.page.server.decoders_help", "")
                .group(VIDEO_GROUP, "Video")
                .actions(List.of(new SettingsView.Action(OPEN, "gui.soundstage.page.server.decoders_open")))
                .build());
        rows.add(SettingsView.Row.builder(YOUTUBE_VR, SettingsView.Kind.BUTTON)
                .title("gui.soundstage.server_settings.youtube_vr", "YouTube sign-in for Android VR")
                .help("gui.soundstage.server_settings.youtube_vr.help", "")
                .group("gui.soundstage.server_settings.group.sources", "Sources")
                .checkable(true)
                .account(YoutubeAccount.state(YoutubeAccount.Account.VR),
                        YoutubeAccount.note(YoutubeAccount.Account.VR))
                .build());
        rows.add(SettingsView.Row.builder(YOUTUBE_SUPPORT, SettingsView.Kind.BUTTON)
                .title("gui.soundstage.server_settings.youtube_support", "YouTube support")
                .group("gui.soundstage.server_settings.group.sources", "Sources")
                .note(SettingsView.literal(YoutubeLibrary.running().describe(YoutubeLibrary.builtWith())))
                .build());
        rows.add(SettingsView.Row.builder(TUNING, SettingsView.Kind.BUTTON)
                .title("gui.soundstage.tuning.title", "Sound model")
                .help("gui.soundstage.tuning.intro", "")
                .group("gui.soundstage.server_settings.group.limits", "Limits")
                .actions(List.of(new SettingsView.Action(OPEN, "gui.soundstage.page.server.decoders_open")))
                .build());
        rows.addAll(AddonSettings.SERVER.rows(Requesters.of(viewer)));
        return rows;
    }

    @Override
    public SettingsView.Row row(ServerPlayer viewer, SettingsView.Row row) {
        if (row.id().equals(YOUTUBE)) {
            return row.toBuilder().checkable(true).account(YoutubeAccount.state(YoutubeAccount.Account.TV),
                    YoutubeAccount.note(YoutubeAccount.Account.TV)).build();
        }
        if (row.id().equals(YOUTUBE_CLIENTS)) {
            return row.withChoices(row.choices().stream().filter(AudioSourceRegistry::isClientName).toList());
        }
        if (row.id().equals(MEDIA_FOLDER)) {
            Path folder = MediaFolder.folder();
            if (folder == null) return row;
            List<SettingsView.Action> actions = new ArrayList<>();
            // A folder is opened on the game that runs this server only; any operator may copy where it is.
            if (Players.isHost(viewer)) {
                actions.add(new SettingsView.Action(OPEN, "gui.soundstage.page.server.open_folder"));
            }
            actions.add(new SettingsView.Action(COPY, "gui.soundstage.page.server.copy_location"));
            return row.toBuilder().note(PlayerText.of(STATUS + "media_folder", folder).encode()).actions(actions)
                    .build();
        }
        if (row.id().equals(MAX_UPLOAD)) {
            return row.withNote("gui.soundstage.server_settings.max_upload_kbps.warning",
                    SettingsView.NoteKind.WARNING);
        }
        return row;
    }

    @Override
    public String change(ServerPlayer viewer, String id, Object value) {
        if (!AddonSettings.isAddonId(id)) return SettingsView.NOT_A_VALUE;
        Requester operator = Requesters.of(viewer);
        AddonSettings.Listed row = AddonSettings.SERVER.find(id, operator);
        if (row == null) return SettingChecks.problem("addon_gone");
        AddonSettings.Answer answer = AddonSettings.check(row, value);
        if (!answer.accepted()) return answer.problem();
        String name = viewer.getScoreboardName();
        AddonSettings.SERVER.change(row, answer.value(), operator).thenAccept(outcome -> {
            if (outcome.applied()) {
                LOGGER.info("{} set {} of the add-on {}{}", name, row.key(), row.addonId(),
                        row.kind() == SettingRow.Kind.SECRET ? ""
                                : " to " + shownInLog(answer.value()));
            }
            OperatorSettings.answer(viewer, MOD, id, outcome.applied() ? null : outcome.problem());
        });
        return OperatorSettings.LATER;
    }

    @Override
    public void changed(ServerPlayer viewer, String id) {
        AudioManagerState.refreshYoutube();
        if (id.equals(ENCODERS_OFF)) VideoStatsViewers.pushNow(Players.level(viewer).getServer());
    }

    @Override
    public String act(ServerPlayer viewer, String id, String action) {
        MinecraftServer running = Players.level(viewer).getServer();
        if (id.equals(YOUTUBE)) return youtube(YoutubeAccount.Account.TV, viewer, running, action);
        if (id.equals(YOUTUBE_VR)) return youtube(YoutubeAccount.Account.VR, viewer, running, action);
        if (id.equals(DECODERS)) return decoders(viewer, running, action);
        if (AddonSettings.isAddonId(id)) {
            Requester operator = Requesters.of(viewer);
            AddonSettings.Listed row = AddonSettings.SERVER.find(id, operator);
            if (row != null && AddonSettings.SERVER.press(row, operator, ServerSettingsRows::refresh)) {
                LOGGER.info("{} pressed {} of the add-on {}", viewer.getScoreboardName(), row.key(),
                        row.addonId());
            }
            return null;
        }
        return SettingsView.NOT_A_VALUE;
    }

    private static String youtube(YoutubeAccount.Account account, ServerPlayer viewer, MinecraftServer running,
                                  String action) {
        switch (action) {
            case "" -> YoutubeAccount.check(account, true, ServerSettingsRows::refresh);
            case SettingsPayloads.SIGN_IN -> {
                String problem = YoutubeAccount.startSignIn(account, viewer.getUUID(), running,
                        YoutubeAccount.SignInListener.of(ServerSettingsRows::refresh,
                                key -> OperatorSettings.answer(viewer, MOD, rowOf(account), key)));
                if (problem != null) return problem;
                LOGGER.info("{} started a YouTube sign-in ({}) from Server settings", viewer.getScoreboardName(),
                        account);
            }
            case SettingsPayloads.CANCEL_SIGN_IN ->
                    YoutubeAccount.cancelSignIn(viewer.getUUID());
            case SettingsPayloads.SIGN_OUT -> {
                LOGGER.info("{} signed the server out of YouTube ({})", viewer.getScoreboardName(), account);
                YoutubeAccount.signOut(account, running, ServerSettingsRows::refresh);
            }
            default -> {
                return SettingsView.NOT_A_VALUE;
            }
        }
        return null;
    }

    // Check again: the media module's decoders prove themselves once more, and the page shows what they found.
    private static String decoders(ServerPlayer viewer, MinecraftServer running, String action) {
        if (!action.equals(CHECK_VIDEO)) return SettingsView.NOT_A_VALUE;
        ArmaMedia.host().check().whenComplete((report, failure) -> running.execute(() -> {
            refresh();
            VideoStatsViewers.pushNow(running);
        }));
        return null;
    }

    @Override
    public SettingsPayloads.SignIn signIn(ServerPlayer viewer) {
        YoutubeAccount.SignIn running = YoutubeAccount.signIn();
        if (running == null || !running.player().equals(viewer.getUUID())) return null;
        return new SettingsPayloads.SignIn(rowOf(running.account()), running.code(), running.address());
    }

    private static String rowOf(YoutubeAccount.Account account) {
        return account == YoutubeAccount.Account.TV ? YOUTUBE : YOUTUBE_VR;
    }

    @Override
    public List<SettingsPayloads.Card> cards(ServerPlayer viewer) {
        List<SettingsPayloads.Card> cards = new ArrayList<>();
        String decoding = ArmaMedia.host().capabilityText();
        cards.add(new SettingsPayloads.Card(CARD + "decoders", decoding == null ? STATUS + "checking" : decoding,
                "plain", ""));
        boolean signedIn = !YoutubeAccount.state(YoutubeAccount.Account.TV).equals(YoutubeAccount.OUT)
                || !YoutubeAccount.state(YoutubeAccount.Account.VR).equals(YoutubeAccount.OUT);
        cards.add(new SettingsPayloads.Card(CARD + "youtube", CARD + (signedIn ? "signed_in" : "signed_out"),
                signedIn ? "good" : "plain", ""));
        for (VideoStatusLines.Card card : SoundstageCommand.videoCards()) {
            cards.add(new SettingsPayloads.Card(card.label(), card.value(), card.kind(), card.detail()));
        }
        return cards;
    }

    private static String shownInLog(Object value) {
        String text = String.valueOf(value);
        return text.length() <= 200 ? text : text.substring(0, 200) + "...";
    }

    // /soundstage reload: the file read again, every open page refreshed.
    public static List<PlayerText> reloadFile(MinecraftServer running, String by) {
        ConfigSpec spec = SoundstageConfigSpec.SPEC;
        ConfigSpec.LoadReport report = Configs.reload(spec);
        List<PlayerText> lines = new ArrayList<>();
        lines.add(PlayerText.of(report.unreadable() != null ? "chat.soundstage.reload.unreadable"
                : "chat.soundstage.reload.read"));
        for (String refused : report.refused()) lines.add(PlayerText.of("chat.soundstage.reload.refused", refused));
        LOGGER.info("{} reloaded {}", by, Configs.file(spec));
        AudioManagerState.refreshYoutube();
        refresh();
        return lines;
    }
}
