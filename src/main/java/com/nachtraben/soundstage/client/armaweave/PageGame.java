package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.addon.Addons;
import com.nachtraben.soundstage.audio.PortableAudio;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.block.PartyBoxBlockEntity;
import com.nachtraben.soundstage.block.PortableMiniBlockEntity;
import com.nachtraben.soundstage.block.ScreenBlock;
import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.block.SpeakerEndpoint;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.hive365.armaweave.StationSettingsModel;
import com.nachtraben.soundstage.hive365.client.StationVotes;
import com.nachtraben.soundstage.registry.ModBlocks;
import com.nachtraben.soundstage.block.speaker.SpeakerMount;
import com.nachtraben.soundstage.client.ClientNetworkHandler;
import com.nachtraben.soundstage.client.ClientTrackText;
import com.nachtraben.soundstage.client.audio.AudioDecoder;
import com.nachtraben.soundstage.client.audio.ClientAudioReceiver;
import com.nachtraben.soundstage.client.video.CaptionPages;
import com.nachtraben.soundstage.client.video.ClientDisplayInfo;
import com.nachtraben.soundstage.client.video.ClientSubtitleOptions;
import com.nachtraben.soundstage.client.video.ClientVideoReceivers;
import com.nachtraben.soundstage.client.video.NowPlayingCards;
import com.nachtraben.soundstage.client.video.PageVideo;
import com.nachtraben.soundstage.client.video.ServerVideoStatsClient;
import com.nachtraben.soundstage.client.video.VideoBackends;
import com.nachtraben.soundstage.client.video.VisualizerStyles;
import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.RelayedArtwork;
import com.nachtraben.soundstage.core.SpeakerId;
import com.nachtraben.soundstage.core.video.CaptionStyle;
import com.nachtraben.soundstage.core.video.DecodeMetrics;
import com.nachtraben.soundstage.core.video.DisplayLayout;
import com.nachtraben.soundstage.core.video.backend.ReceiverStats;
import com.nachtraben.soundstage.core.video.backend.ServerVideoStats;
import com.nachtraben.soundstage.core.video.SubtitleChoice;
import com.nachtraben.soundstage.network.ServerSettingsRows;
import com.nachtraben.soundstage.network.SubtitleOptionsS2CPacket;
import com.nachtraben.soundstage.util.PlayerMessage;
import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.config.SettingsPayloads;
import dev.armadeus.armalib.config.client.ServerSettingsSource;
import dev.armadeus.armalib.config.client.SettingsPages;
import dev.armadeus.armalib.platform.client.ClientNetwork;
import dev.armadeus.armalib.ui.ArtworkCache;
import dev.armadeus.armalib.ui.UiScreens;
import dev.armadeus.armaweave.widgets.SettingsPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// Everything the pages need of the game: block places, text in the player's language, packets and what the client's
// world holds. The pages themselves name no game class, so they compile the same on every version.
public final class PageGame implements PageWorld {
    public static final PageWorld GAME = new PageGame();
    private static final int MAX_SCENE_TITLE = 40;

    private PageGame() {
    }

    public static PagePos page(BlockPos pos) {
        return pos == null ? null : new PagePos(pos.getX(), pos.getY(), pos.getZ());
    }

    public static BlockPos block(PagePos pos) {
        return pos == null ? null : new BlockPos(pos.x(), pos.y(), pos.z());
    }

    // A place packed as the server's lists pack it.
    public static PagePos unpack(long packed) {
        SpeakerId id = SpeakerId.fromLong(packed);
        return new PagePos(id.x(), id.y(), id.z());
    }

    public static String title(String title) {
        return title == null ? null : ClientTrackText.title(title);
    }

    public static String artist(String artist) {
        return artist == null ? null : ClientTrackText.artist(artist);
    }

    @Override
    public String text(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    @Override
    public Object language() {
        return Language.getInstance();
    }

    @Override
    public boolean hasText(String key) {
        return Language.getInstance().has(key);
    }

    @Override
    public String decoded(String encoded) {
        return encoded == null || encoded.isEmpty() ? "" : PlayerMessage.decoded(encoded, reader()).getString();
    }

    private static Locale reader() {
        return Locale.forLanguageTag(Minecraft.getInstance().getLanguageManager().getSelected().replace('_', '-'));
    }

    @Override
    public void send(Object packet) {
        ClientNetwork.sendToServer((CustomPacketPayload) packet);
    }

    @Override
    public void serverSetting(String id, Object value) {
        ClientNetwork.sendToServer(new SettingsPayloads.Change(ServerSettingsRows.MOD, id, value));
    }

    @Override
    public void serverSettingAction(String id, String action) {
        ClientNetwork.sendToServer(new SettingsPayloads.Action(ServerSettingsRows.MOD, id, action));
    }

    @Override
    public Object serverSettingsState() {
        return SettingsPages.latest(ServerSettingsRows.MOD);
    }

    @Override
    public String serverSettingRefusal(String id) {
        SettingsPayloads.State state = SettingsPages.latest(ServerSettingsRows.MOD);
        if (state == null || !id.equals(state.refused())) return "";
        return ServerSettingsSource.text(state.problem(), state.problem());
    }

    @Override
    public boolean acceptsSignIn(String address) {
        return ClientNetworkHandler.acceptsSignIn(address);
    }

    @Override
    public void signInClicked() {
        ClientNetworkHandler.signInClicked();
    }

    @Override
    public void copy(String text) {
        Minecraft.getInstance().keyboardHandler.setClipboard(text);
    }

    @Override
    public String clipboard() {
        return Minecraft.getInstance().keyboardHandler.getClipboard();
    }

    @Override
    public boolean localServer() {
        return Minecraft.getInstance().isLocalServer();
    }

    @Override
    public void closeScreen() {
        UiScreens.show(null);
    }

    @Override
    public void execute(Runnable task) {
        Minecraft.getInstance().execute(task);
    }

    @Override
    public Object dimension() {
        var level = Minecraft.getInstance().level;
        return level == null ? null : level.dimension();
    }

    // A block's copy in this game is gone: broken, its chunk unloaded, or left behind in another world.
    public static boolean gone(Object block) {
        return block instanceof BlockEntity entity
                && (entity.isRemoved() || entity.getLevel() != Minecraft.getInstance().level);
    }

    @Override
    public String dimensionId() {
        var level = Minecraft.getInstance().level;
        if (level == null) return "";
        //? if >=1.21.11 {
        /*return level.dimension().identifier().toString();
        *///?} else {
        return level.dimension().location().toString();
        //?}
    }

    private static BlockEntity loaded(PagePos pos) {
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null || pos == null) return null;
        BlockPos bp = block(pos);
        if (PortableAudio.isVirtualPos(bp)) {
            AudioDecoder.Carrier carrier = AudioDecoder.carrier(bp);
            return carrier != null && mc.player != null && carrier.entityId() == mc.player.getId()
                    ? carrier.view() : null;
        }
        return WorldAccess.blockEntityIfLoaded(level, bp);
    }

    @Override
    public IAudioReceiver receiver(PagePos pos) {
        return loaded(pos) instanceof IAudioReceiver receiver ? receiver : null;
    }

    @Override
    public PagePos aimedReceiver() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.hitResult instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        return mc.level.getBlockEntity(hit.getBlockPos()) instanceof IAudioReceiver ? page(hit.getBlockPos()) : null;
    }

    @Override
    public PartyBoxBlockEntity partyBox(PagePos pos) {
        return loaded(pos) instanceof PartyBoxBlockEntity box ? box : null;
    }

    @Override
    public StationSettingsModel stationNameSheet(PageHost host) {
        return StationVotes.nameSheet(null, null, host);
    }

    @Override
    public SettingsPanel holdServerSettings(ServerSettingsPage.Holder holder) {
        return ServerSettingsPage.hold(this, holder);
    }

    @Override
    public void releaseServerSettings(ServerSettingsPage.Holder holder) {
        ServerSettingsPage.release(holder);
    }

    @Override
    public SpeakerEndpoint speaker(PagePos pos) {
        return loaded(pos) instanceof SpeakerEndpoint speaker && speaker.isSpeaker() ? speaker : null;
    }

    @Override
    public ScreenBlockEntity screen(PagePos pos) {
        return loaded(pos) instanceof ScreenBlockEntity screen ? screen : null;
    }

    @Override
    public PagePos posOf(Object blockEntity) {
        return blockEntity instanceof BlockEntity entity ? page(entity.getBlockPos()) : null;
    }

    @Override
    public PagePos receiverOf(SpeakerEndpoint speaker) {
        return page(speaker.playsFor());
    }

    @Override
    public PagePos receiverOf(ScreenBlockEntity screen) {
        return page(screen.getReceiverPos());
    }

    @Override
    public boolean isPartyBox(Object blockEntity) {
        return blockEntity instanceof PartyBoxBlockEntity;
    }

    @Override
    public String receiverTitleKey(PagePos pos, boolean partyBox) {
        if (pos != null && (PortableAudio.isVirtualPos(block(pos))
                || loaded(pos) instanceof PortableMiniBlockEntity)) {
            return "block.soundstage.portable_mini";
        }
        return partyBox ? "block.soundstage.party_box" : "block.soundstage.receiver";
    }

    @Override
    public boolean mayControl(IAudioReceiver receiver) {
        var player = Minecraft.getInstance().player;
        return receiver == null || player == null || receiver.mayControl(player);
    }

    @Override
    public boolean operator() {
        var player = Minecraft.getInstance().player;
        return player != null && IAudioReceiver.operator(player);
    }

    @Override
    public UUID self() {
        var player = Minecraft.getInstance().player;
        return player == null ? null : player.getUUID();
    }

    @Override
    public String memberTitle(String kind) {
        SpeakerKind known = kindNamed(kind);
        return known == null ? "" : ModBlocks.speaker(known).get().getName().getString();
    }

    @Override
    public boolean subwooferKind(String kind) {
        SpeakerKind known = kindNamed(kind);
        return known != null && known.isSubwoofer();
    }

    private static SpeakerKind kindNamed(String kind) {
        for (SpeakerKind known : SpeakerKind.values()) if (known.name().equals(kind)) return known;
        return null;
    }

    @Override
    public String title(SpeakerEndpoint speaker) {
        return speaker.block().getName().getString();
    }

    @Override
    public ChannelMode[] channelModes(SpeakerEndpoint speaker) {
        return speaker.kind().validModes();
    }

    @Override
    public boolean grille(SpeakerEndpoint speaker) {
        return speaker.isGrille();
    }

    @Override
    public boolean subwoofer(SpeakerEndpoint speaker) {
        return speaker.kind().isSubwoofer();
    }

    @Override
    public SpeakerMount[] allowedMounts(SpeakerEndpoint speaker) {
        return speaker.allowedMounts();
    }

    @Override
    public boolean supportsTilt(SpeakerEndpoint speaker) {
        return speaker.supportsTilt();
    }

    @Override
    public float maxPitch(SpeakerEndpoint speaker) {
        return speaker.kind().maxUserPitch();
    }

    @Override
    public float pitchStep(SpeakerEndpoint speaker) {
        return speaker.kind().pitchStep();
    }

    @Override
    public boolean supportsMirror(SpeakerEndpoint speaker) {
        return speaker.kind().supportsMirror();
    }

    @Override
    public String profileNote(SpeakerEndpoint speaker) {
        return text(speaker.kind().profileKey());
    }

    @Override
    public Display displayOf(ScreenBlockEntity screen) {
        var level = screen.getLevel();
        Direction facing = screen.getBlockState().getValue(ScreenBlock.FACING);
        // The screen keeps its layout until a neighbour changes; a page asks for it on every publish.
        DisplayLayout layout = screen.getDisplayLayout();
        if (layout == null) layout = ScreenBlockEntity.findDisplay(level, screen.getBlockPos(), facing);
        BlockPos anchor = ScreenBlockEntity.anchorPosition(screen.getBlockPos(), facing, layout);
        boolean fill = level != null && level.getBlockEntity(anchor) instanceof ScreenBlockEntity anchorBlock
                && anchorBlock.getFitMode() == ScreenBlockEntity.FitMode.FILL;
        return new Display(page(anchor), layout.widthCells(), layout.heightCells(), facing.getSerializedName(), fill);
    }

    public static int fitOrdinal(boolean fill) {
        return (fill ? ScreenBlockEntity.FitMode.FILL : ScreenBlockEntity.FitMode.FIT).ordinal();
    }

    @Override
    public ClientAudioReceiver audio(PagePos receiver) {
        return AudioDecoder.getReceiver(block(receiver));
    }

    @Override
    public boolean pictureStopped(PagePos receiver) {
        return receiver != null && PageVideo.stopped(block(receiver));
    }

    @Override
    public boolean needsSetup(PagePos receiver) {
        return receiver != null && ClientVideoReceivers.needsSetup(block(receiver));
    }

    @Override
    public String decoderName(PagePos receiver) {
        return receiver == null ? "" : ClientVideoReceivers.decoderName(block(receiver));
    }

    @Override
    public ClientDisplayInfo.Info displayInfo(PagePos receiver) {
        return ClientDisplayInfo.get(block(receiver));
    }

    // A picture the game holds, as the pages name it: "mc:" and its id.
    private static String src(ResourceLocation id) {
        return id == null ? null : "mc:" + id.getNamespace() + ":" + id.getPath();
    }

    @Override
    public void openServerStats(PagePos receiver) {
        ServerVideoStatsClient.open(block(receiver));
    }

    @Override
    public void closeServerStats(PagePos receiver) {
        ServerVideoStatsClient.close(block(receiver));
    }

    @Override
    public ServerVideoStats serverStats() {
        return ServerVideoStatsClient.latest();
    }

    @Override
    public ReceiverStats receiverStats(PagePos receiver) {
        return ServerVideoStatsClient.latestReceiver(block(receiver));
    }

    @Override
    public DecodeMetrics.Snapshot decodeMetrics() {
        return VideoBackends.METRICS.snapshot();
    }

    @Override
    public String decoderTitle(String provider) {
        return VideoBackends.decoderTitle(provider);
    }

    @Override
    public String artwork(String url) {
        if (!RelayedArtwork.shown(url, SoundstageAppearance.get().trackChangeToastArtwork())) return null;
        ArtworkCache.Art art = ArtworkCache.get(url);
        return art == null ? null : src(art.id());
    }

    @Override
    public String card(PagePos receiver, String style, int height, long stepNanos, int stillSteps) {
        if (receiver == null) return null;
        ClientVideoReceivers.Frame frame = NowPlayingCards.preview(block(receiver), style, height, stepNanos,
                stillSteps);
        return frame == null ? null : src(frame.texture());
    }

    @Override
    public Set<String> drawnCards() {
        Set<ResourceLocation> drawn = NowPlayingCards.takeDrawnPreviews();
        if (drawn.isEmpty()) return Set.of();
        Set<String> ids = new HashSet<>();
        for (ResourceLocation id : drawn) ids.add(src(id));
        return ids;
    }

    @Override
    public void holdCards(PagePos receiver) {
        if (receiver != null) NowPlayingCards.holdPreviews(block(receiver));
    }

    @Override
    public void releaseCards(PagePos receiver) {
        if (receiver != null) NowPlayingCards.releasePreviews(block(receiver));
    }

    @Override
    public void showCaptionSample(PagePos display) {
        if (display != null) CaptionPages.showSample(block(display), CaptionPages.sampleText());
    }

    @Override
    public void hideCaptionSample(PagePos display) {
        if (display != null) CaptionPages.hideSample(block(display));
    }

    @Override
    public Caption caption(String key, int maxUnits, CaptionStyle style) {
        CaptionPages.Shown shown = CaptionPages.preview(key, CaptionPages.sampleText(), maxUnits, style);
        if (shown == null || shown.lines() == 0) return null;
        return new Caption(src(shown.texture()), shown.lines(), shown.widthUnits(), shown.heightUnits(),
                shown.footUnits());
    }

    @Override
    public int fontLineHeight() {
        return Minecraft.getInstance().font.lineHeight;
    }

    @Override
    public List<Choice> visualizers() {
        List<Choice> rows = new ArrayList<>();
        rows.add(new Choice(VisualizerStyles.CARD, text("gui.soundstage.display.visualizer.card")));
        List<Addons.Visual> scenes = VisualizerStyles.scenes();
        if (scenes.isEmpty()) return rows;
        Choice.add(rows, VisualizerStyles.RANDOM, text("gui.soundstage.display.visualizer.random"));
        Choice.add(rows, VisualizerStyles.RANDOM_TRACK, text("gui.soundstage.display.visualizer.random_track"));
        for (Addons.Visual scene : scenes) Choice.add(rows, scene.key(), sceneTitle(scene));
        return rows;
    }

    private String sceneTitle(Addons.Visual scene) {
        String title;
        try {
            title = scene.factory().title();
        } catch (Throwable t) {
            title = null;
        }
        if (title == null || title.isBlank()) return scene.key();
        title = text(title.strip()).strip();
        return PageText.clip(title, MAX_SCENE_TITLE);
    }

    private SubtitleOptionsS2CPacket subtitlesFor;
    private Object subtitlesIn;
    private List<Choice> subtitleRows = List.of();

    // Made again only when the server's options or the game's language changes: the page reads them every poll.
    @Override
    public List<Choice> subtitleTracks(PagePos receiver) {
        SubtitleOptionsS2CPacket packet = receiver == null ? null : ClientSubtitleOptions.get(block(receiver));
        Object language = language();
        if (packet != null && packet == subtitlesFor && language == subtitlesIn) return subtitleRows;
        List<Choice> rows = subtitleChoices(packet);
        subtitlesFor = packet;
        subtitlesIn = language;
        subtitleRows = rows;
        return rows;
    }

    private List<Choice> subtitleChoices(SubtitleOptionsS2CPacket packet) {
        List<Choice> rows = new ArrayList<>();
        if (packet == null || packet.options().isEmpty()) {
            rows.add(new Choice(SubtitleChoice.AUTO, text("gui.soundstage.display.subtitle_track.none")));
            return rows;
        }
        String resolved = text("gui.soundstage.display.subtitle_track.auto_off");
        if (packet.autoKey() != null) {
            for (SubtitleChoice.Option option : packet.options()) {
                if (option.key().equals(packet.autoKey())) resolved = decoded(option.label());
            }
        }
        rows.add(new Choice(SubtitleChoice.AUTO, text("gui.soundstage.display.subtitle_track.auto", resolved)));
        Choice.add(rows, SubtitleChoice.OFF, text("gui.soundstage.display.subtitle_track.off"));
        for (SubtitleChoice.Option option : packet.options()) Choice.add(rows, option.key(), decoded(option.label()));
        return rows;
    }

    @Override
    public boolean subtitlesOffered(PagePos receiver) {
        SubtitleOptionsS2CPacket options = receiver == null ? null : ClientSubtitleOptions.get(block(receiver));
        return options != null && !options.options().isEmpty();
    }

    @Override
    public String chosenSubtitleTrack(PagePos receiver) {
        SubtitleOptionsS2CPacket options = receiver == null ? null : ClientSubtitleOptions.get(block(receiver));
        return options == null ? SubtitleChoice.AUTO : options.choice();
    }

    @Override
    public void rememberSubtitleTrack(PagePos receiver, String key) {
        ClientSubtitleOptions.remember(block(receiver), key);
    }

    private Object languagesFrom;
    private String languagesIn;
    private List<Choice> languageRows = List.of();

    @Override
    public List<Choice> subtitleLanguages() {
        var manager = Minecraft.getInstance().getLanguageManager();
        String selected = manager.getSelected();
        // getLanguages() copies the list on every call; a reload makes each language's entry anew, the chosen one too.
        Object chosen = manager.getLanguage(selected);
        if (chosen == languagesFrom && selected.equals(languagesIn)) return languageRows;
        List<Choice> rows = new ArrayList<>();
        rows.add(new Choice("", text("gui.soundstage.display.subtitle_language.game")));
        List<Map.Entry<String, String>> languages = new ArrayList<>();
        manager.getLanguages().forEach((code, info) ->
                languages.add(Map.entry(code.toLowerCase(Locale.ROOT), info.toComponent().getString())));
        languages.sort(Comparator.comparing(Map.Entry::getValue, String.CASE_INSENSITIVE_ORDER));
        for (Map.Entry<String, String> language : languages) Choice.add(rows, language.getKey(), language.getValue());
        languagesFrom = chosen;
        languagesIn = selected;
        languageRows = rows;
        return rows;
    }

    @Override
    public String captionLook(CaptionStyle style) {
        CaptionStyle.Look look = style.look();
        return text("gui.soundstage.caption.look." + (look == null ? "custom" : look.key()));
    }
}
