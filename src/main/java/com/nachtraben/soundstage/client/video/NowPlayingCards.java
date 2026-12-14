package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.addon.Addons;
import com.nachtraben.soundstage.api.CardDecor;
import com.nachtraben.soundstage.api.VectorTarget;
import com.nachtraben.soundstage.api.VectorVisualizer;
import com.nachtraben.soundstage.api.Visualizer;
import com.nachtraben.soundstage.api.VisualizerInput;
import com.nachtraben.soundstage.client.ClientLifetimes;
import com.nachtraben.soundstage.client.ClientTrackText;
import com.nachtraben.soundstage.client.audio.AudioDecoder;
import com.nachtraben.soundstage.client.audio.ClientAudioReceiver;
import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.core.lifetime.LifetimeExecutor;
import com.nachtraben.soundstage.hive365.client.StationScreenPage;
import com.nachtraben.soundstage.core.PlayState;
import com.nachtraben.soundstage.core.RelayedArtwork;
import com.nachtraben.soundstage.core.ShownPosition;
import com.nachtraben.soundstage.core.video.CardFeed;
import com.nachtraben.soundstage.core.video.CardPace;
import com.nachtraben.soundstage.core.video.CardParams;
import com.nachtraben.soundstage.core.video.DisplayWait;
import com.nachtraben.soundstage.core.video.NoPictureReason;
import com.nachtraben.soundstage.core.hive365.FeaturedStations;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;
import com.nachtraben.soundstage.core.hive365.StationPalette;
import com.nachtraben.soundstage.core.video.NowPlayingCardPainter;
import com.nachtraben.soundstage.core.video.StationCard;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.ui.ArtworkCache;
import dev.armadeus.armalib.ui.StreamingTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.LoggerFactory;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class NowPlayingCards {

    public static final long PICTURE_GRACE_NANOS = DisplayWait.GRACE_NANOS;
    static final long IDLE_RELEASE_NANOS = 10_000_000_000L;
    static final long RANDOM_PERIOD_NANOS = 180_000_000_000L;
    private static final double[] DEMO_ROOTS = {220, 174.6, 196, 146.8};
    // A step's layout and a pixel scene's picture each travel to the render thread in one of a few kept buffers.
    private static final int BUFFERS_KEPT = 4;
    private static final int PIXEL_GAP_KEEP = 115;
    private static final int PIXEL_GAP_FROM = 800;

    static final String SETUP_NOTICE = "gui.soundstage.card.setup";
    static final String TOO_SLOW_NOTICE = "gui.soundstage.card.too_slow";
    static final String NETWORK_NOTICE = "gui.soundstage.card.network";
    // Each card holds several full-size textures; more displays than this showing different cards at once is unusual.
    private static final int MAX_CARDS = 16;
    private static final IdleTextures<Key, Card> CARDS =
            new IdleTextures<>(IDLE_RELEASE_NANOS, MAX_CARDS, Card::release);
    // A page shows one preview per style, and add-ons add styles, so previews keep their own, larger bound.
    private static final int MAX_PREVIEWS = 64;
    private static final IdleTextures<Key, Card> PREVIEWS =
            new IdleTextures<>(IDLE_RELEASE_NANOS, MAX_PREVIEWS, Card::release);
    private static final UseCounts<BlockPos> PREVIEW_USES = new UseCounts<>();
    private static final Set<ResourceLocation> PREVIEWS_DRAWN = new HashSet<>();
    // A page of still previews builds a few steps a frame between them, so opening it spreads the work over frames.
    static final int STILL_STEPS_PER_FRAME = 2;
    private static long stillFrame = -1;
    private static int stillStepsThisFrame;
    private static final LifetimeExecutor<ExecutorService> PAINTER = ClientLifetimes.WORLD.executor(
            "Soundstage-NowPlaying", name -> Executors.newSingleThreadExecutor(DaemonThreads.named(name)));
    private static int nextId;

    private NowPlayingCards() {
    }

    // A preview names its own style and height; a display's card has neither and follows the player's choice.
    private record Key(BlockPos receiver, int aspectMilli, @Nullable BlockPos display, @Nullable String style,
                       int height) {}



    private static final List<String> BAG = new ArrayList<>();
    private static final Random RANDOM = new Random();
    private static String lastPick;
    // Written on the painter's thread, read and cleared on the render thread.
    private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();

    static String pick(@Nullable String previous) {
        List<String> scenes = new ArrayList<>();
        for (Addons.Visual visual : VisualizerStyles.scenes()) {
            if (!FAILED.contains(visual.key())) scenes.add(visual.key());
        }
        if (scenes.isEmpty()) return VisualizerStyles.CARD;
        BAG.retainAll(scenes);
        for (int tries = 0; tries < 2; tries++) {
            if (BAG.isEmpty()) {
                BAG.addAll(scenes);
                Collections.shuffle(BAG, RANDOM);
                if (BAG.size() > 1 && BAG.get(0).equals(lastPick)) Collections.swap(BAG, 0, BAG.size() - 1);
            }
            for (int i = 0; i < BAG.size(); i++) {
                if (!BAG.get(i).equals(previous)) {
                    lastPick = BAG.remove(i);
                    return lastPick;
                }
            }
            BAG.clear();
        }
        return scenes.get(0);
    }

    private record Upload(int x, int y, int width, int height, ByteBuffer pixels) {}

    private enum Kind { CARD, PIXEL, VECTOR }

    private record Step(int width, int height, @Nullable Upload background,
                        @Nullable Upload scene, ByteBuffer params, Kind kind, boolean changed, String shader,
                        @Nullable ByteBuffer sceneParams, int dataWidth, int dataHeight, List<Upload> data,
                        @Nullable NowPlayingCardPainter.Shown shown, String art, @Nullable StationCard.Shown station) {}

    private record StepInput(int width, int height, boolean newTrack, String title, String author,
                             @Nullable BufferedImage art, String artUrl, String style,
                             @Nullable ClientAudioReceiver audio, double audible, long position, long duration,
                             boolean stream, boolean paused, long now, double volumeGain,
                             String notice,
                             boolean demo, @Nullable StationNowPlaying station, boolean page,
                             @Nullable Map<String, int[]> pageBoxes) {}

    private static final int DEMO_GENERATION = Integer.MIN_VALUE + 1;
    private static final long DEMO_LENGTH_MILLIS = 180_000;
    private static ClientDisplayInfo.Info demoInfo;

    // With nothing playing, a preview runs on a built-in beat, so a style can still be chosen by how it moves.
    private static ClientDisplayInfo.Info demoInfo() {
        String title = Component.translatable("gui.soundstage.card.demo_title").getString();
        if (demoInfo == null || !demoInfo.title().equals(title)) {
            demoInfo = new ClientDisplayInfo.Info(DEMO_GENERATION, title, "Soundstage", null, DEMO_LENGTH_MILLIS,
                    false, false, NoPictureReason.NONE, 0, null);
        }
        return demoInfo;
    }

    public static @Nullable ClientVideoReceivers.Frame frame(BlockPos receiverPos, BlockPos displayPos,
                                                            int displayWidthCells, int displayHeightCells) {
        ClientDisplayInfo.Info info = ClientDisplayInfo.get(receiverPos);
        if (info == null) return null;
        long now = System.nanoTime();
        double aspect = NowPlayingCardPainter.cardAspect(displayWidthCells, displayHeightCells);
        String setting = VisualizerStyles.chosen();
        Card card = CARDS.ask(new Key(receiverPos, (int) Math.round(aspect * 1000),
                VisualizerStyles.isRandom(setting) ? displayPos : null, null, 0),
                key -> new Card(key.receiver(), aspect, key.display(), null, 0),
                ClientAudioReceiver.renderFrame(), now);
        if (card == null) return null;
        if (card.generation != info.generation()) {
            card.generation = info.generation();
            card.infoSeenNanos = now;
            ClientDisplayInfo.Info before = card.info;
            card.info = info;
            if (sameLook(before, info)) return frameFor(card, receiverPos, info, displayHeightCells, now);
            card.artworkApplied = false;
            card.artwork = null;
            card.trackDirty = true;
        }
        ClientVideoReceivers.Frame shown = frameFor(card, receiverPos, info, displayHeightCells, now);
        if (card.stationPage != null && shown != null) ScreenTouch.shown(displayPos, card.stationPage);
        return shown;
    }

    // A station sends its song again as its time moves on; only what the card draws makes a new card.
    private static boolean sameLook(@Nullable ClientDisplayInfo.Info a, ClientDisplayInfo.Info b) {
        if (a == null || a.station() == null || b.station() == null) return false;
        return Objects.equals(a.title(), b.title()) && Objects.equals(a.author(), b.author())
                && Objects.equals(a.artworkUrl(), b.artworkUrl()) && a.durationMillis() == b.durationMillis()
                && a.stream() == b.stream() && a.station().sameLook(b.station());
    }

    private static @Nullable ClientVideoReceivers.Frame frameFor(Card card, BlockPos receiverPos,
                                                                ClientDisplayInfo.Info info, int displayHeightCells,
                                                                long now) {
        long frame = ClientAudioReceiver.renderFrame();
        if (card.frameDone != frame) {
            card.frameDone = frame;
            int tallest = Math.max(card.tallestAsking, displayHeightCells);
            card.tallestAsking = 0;
            card.update(receiverPos, info, tallest, now, false);
        }
        card.tallestAsking = Math.max(card.tallestAsking, displayHeightCells);
        return card.shown();
    }

    // A card in one style for a page's previews: the same painter and pass as a display's card, at a fixed height
    // and at most one step per stepNanos; a still one stops stepping after its first stillSteps steps.
    public static @Nullable ClientVideoReceivers.Frame preview(BlockPos receiverPos, String style, int height,
                                                              long stepNanos, int stillSteps) {
        ClientDisplayInfo.Info info = ClientDisplayInfo.get(receiverPos);
        boolean demo = info == null;
        if (demo) info = demoInfo();
        long now = System.nanoTime();
        double aspect = 16 / 9.0;
        Card card = PREVIEWS.ask(new Key(receiverPos, (int) Math.round(aspect * 1000), null, style, height),
                key -> new Card(key.receiver(), aspect, null, key.style(), key.height()),
                ClientAudioReceiver.renderFrame(), now);
        if (card == null) return null;
        card.minStepNanos = stepNanos;
        card.stillSteps = stillSteps;
        if (card.generation != info.generation()) {
            card.generation = info.generation();
            card.infoSeenNanos = now;
            card.artworkApplied = false;
            card.artwork = null;
            card.trackDirty = true;
        }
        long frame = ClientAudioReceiver.renderFrame();
        if (card.frameDone != frame) {
            card.frameDone = frame;
            card.update(receiverPos, info, 0, now, demo);
        }
        return card.stillSteps > 0 && card.stepsTaken < card.stillSteps ? null : card.shown();
    }

    // The preview textures drawn again since the last call; a
    // page showing one must be told, or it keeps the old pixels.
    public static Set<ResourceLocation> takeDrawnPreviews() {
        if (PREVIEWS_DRAWN.isEmpty()) return Set.of();
        Set<ResourceLocation> drawn = Set.copyOf(PREVIEWS_DRAWN);
        PREVIEWS_DRAWN.clear();
        return drawn;
    }

    // Each host that draws a receiver's previews holds them; the last release drops them.
    public static void holdPreviews(BlockPos receiverPos) {
        PREVIEW_USES.take(receiverPos);
    }

    public static void releasePreviews(BlockPos receiverPos) {
        if (PREVIEW_USES.give(receiverPos)) PREVIEWS.releaseIf(key -> key.receiver().equals(receiverPos));
    }

    public static void tick() {
        if (CARDS.isEmpty() && PREVIEWS.isEmpty()) return;
        long now = System.nanoTime();
        CARDS.tick(now);
        PREVIEWS.tick(now);
    }

    public static void clear() {
        CARDS.clear();
        PREVIEWS.clear();
        PREVIEW_USES.clear();
        BAG.clear();
        lastPick = null;
        FAILED.clear();
    }

    private static boolean stillTurn() {
        long frame = ClientAudioReceiver.renderFrame();
        if (frame != stillFrame) {
            stillFrame = frame;
            stillStepsThisFrame = 0;
        }
        return stillStepsThisFrame++ < STILL_STEPS_PER_FRAME;
    }

    private static ByteBuffer rgba(int[] argb, int count, boolean opaque) {
        return rgba(MemoryUtil.memAlloc(count * 4).order(ByteOrder.nativeOrder()), argb, count, opaque);
    }

    private static ByteBuffer rgba(ByteBuffer out, int[] argb, int count, boolean opaque) {
        for (int i = 0; i < count; i++) {
            int p = argb[i];
            out.put((byte) (p >> 16)).put((byte) (p >> 8)).put((byte) p).put(opaque ? (byte) 255 : (byte) (p >>> 24));
        }
        return out.flip();
    }

    private static final class Card {
        final int id = nextId++;
        final ResourceLocation textureId = ResourceLocation.fromNamespaceAndPath("soundstage", "now_playing/" + id);
        final BlockPos receiver;
        final double aspect;
        final @Nullable BlockPos display;
        final @Nullable String fixedStyle;
        final int fixedHeight;
        long minStepNanos;
        int stillSteps;
        int stepsTaken;
        String setting;
        String picked;
        String pickedTrack;
        long pickedAt;
        VideoTexture texture;
        VideoTexture layer;
        VideoTexture background;
        VideoTexture scenePixels;
        VideoTexture bloom;
        VideoTexture params;
        VideoTexture data;
        VideoTexture sceneParams;
        VideoTexture sceneColour;
        int dataWidth, dataHeight;
        int width, height;
        boolean composed;
        Kind composedKind = Kind.CARD;
        long overlayDrawn = -1;
        boolean overlaid;
        int tallestAsking;
        boolean pageMode;
        @Nullable CardPage page;
        boolean pageShown;
        @Nullable StationCardPage stationCard;
        volatile boolean matchArt = true;
        @Nullable StationScreenPage stationPage;
        @Nullable volatile StationPalette.Tokens stationTokens;

        int generation = Integer.MIN_VALUE;
        long infoSeenNanos;
        final CardPace pace = new CardPace();
        long frameDone = -1;
        boolean trackDirty, artworkApplied;
        final ShownPosition shownPosition = new ShownPosition();
        long heldFor = -1;
        long lastHeard;
        @Nullable ClientDisplayInfo.Info info;
        BufferedImage artwork;

        final CardFeed feed = new CardFeed(NowPlayingCardPainter.BARS, VisualizerInput.WAVE);
        final NativeBuffers paramBuffers = new NativeBuffers(CardParams.BYTES, BUFFERS_KEPT);
        final NativeBuffers pixelBuffers = new NativeBuffers(Visualizer.WIDTH * Visualizer.HEIGHT * 4, BUFFERS_KEPT);
        @Nullable Language labelsLanguage;
        String liveLabel = "";
        String pausedLabel = "";
        boolean sampled;
        long lastSampleNanos;
        Visualizer scene;
        String sceneStyle;
        String sceneShader = "";
        String decorStyle;
        NowPlayingCardPainter decorPainter;
        final CardParams sceneValues = new CardParams();
        final CardParams lastSceneValues = new CardParams();
        boolean lastSceneValid;
        final int[] scenePixelsRgb = new int[Visualizer.WIDTH * Visualizer.HEIGHT];
        final List<Upload> sceneData = new ArrayList<>();
        NowPlayingCardPainter painter;
        final CardParams stepParams = new CardParams();
        final CardParams lastParams = new CardParams();
        boolean lastParamsValid;

        final AtomicBoolean painting = new AtomicBoolean();
        final Queue<Step> ready = new ConcurrentLinkedQueue<>();
        volatile boolean released;

        Card(BlockPos receiver, double aspect, @Nullable BlockPos display, @Nullable String fixedStyle,
                int fixedHeight) {
            this.receiver = receiver;
            this.aspect = aspect;
            this.display = display;
            this.fixedStyle = fixedStyle;
            this.fixedHeight = fixedHeight;
        }

        String style(ClientDisplayInfo.Info info, long now) {
            String chosen = fixedStyle != null ? fixedStyle : VisualizerStyles.chosen();
            if (!VisualizerStyles.isRandom(chosen)) {
                setting = chosen;
                picked = null;
                return chosen;
            }
            String track = info.title() + "\n" + info.author() + "\n" + info.durationMillis() + "\n"
                    + info.artworkUrl();
            boolean again = picked == null || !chosen.equals(setting);
            if (chosen.equals(VisualizerStyles.RANDOM)) {
                again |= timerFired(now);
            } else {
                again |= trackChanged(track) || endless(info) && timerFired(now);
            }
            if (again) {
                picked = pick(picked);
                pickedAt = now;
            }
            pickedTrack = track;
            setting = chosen;
            return picked;
        }

        boolean timerFired(long now) {
            return now - pickedAt >= randomPeriodNanos();
        }

        long randomPeriodNanos() {
            return RANDOM_PERIOD_NANOS;
        }

        boolean endless(ClientDisplayInfo.Info info) {
            return info.stream();
        }

        boolean trackChanged(String track) {
            return !track.equals(pickedTrack);
        }

        @Nullable ClientVideoReceivers.Frame shown() {
            if (!GpuCompose.available()) {
                if (pageShown && page != null) return page.frame();
                return stationCard != null ? stationCard.frame() : null;
            }
            if (pageShown && page != null) page.seen();
            else if (stationCard != null) stationCard.seen();
            // Shown once its text is laid over the scene, so a display never shows the scene without it first.
            boolean ready = overlaid || (!pageShown || page == null) && stationCard == null;
            return composed && ready ? new ClientVideoReceivers.Frame(textureId, width, height, Long.MIN_VALUE) : null;
        }

        // The page laid over the scene: the station's own page, the card's text, the station card, or nothing.
        private StreamingTexture overlay() {
            StreamingTexture over = null;
            if (pageMode && stationPage != null && stationPage.drawn()) over = stationPage.texture();
            else if (pageShown && page != null) over = page.texture();
            else if (stationCard != null) over = stationCard.texture();
            return over != null ? over : layer;
        }

        private long overlayComposites() {
            if (pageShown && page != null) return page.composites();
            return stationCard != null ? stationCard.composites() : -1;
        }

        // The server's held target shows until sound from it is heard; the timeline only maps sound since the seek.
        private long positionShown(@Nullable ClientDisplayInfo.Play play, double heard) {
            long held = play == null ? -1 : play.heldMillis();
            if (held >= 0 && held != heldFor) shownPosition.seek(held);
            heldFor = held;
            if (!Double.isNaN(heard)) {
                lastHeard = (long) heard;
                if (held < 0) shownPosition.played(shownPosition.seeks(), lastHeard);
            }
            return shownPosition.shown(lastHeard);
        }

        void update(BlockPos receiverPos, ClientDisplayInfo.Info info, int displayHeightCells, long now,
                    boolean demo) {
            Step step;
            while ((step = ready.poll()) != null) apply(step);
            // The text over the scene was drawn again: laid over the last scene, which is not drawn again for it.
            long drawn = overlayComposites();
            if (composed && drawn > 0 && drawn != overlayDrawn && GpuCompose.available()) composeCard();
            // A still waits its turn, and once finished does no more work, not even copying a new track's artwork.
            if (stillSteps > 0 && (stepsTaken >= stillSteps || painting.get() || !stillTurn())) return;

            if (!artworkApplied && RelayedArtwork.shown(info.artworkUrl(),
                    SoundstageAppearance.get().trackChangeToastArtwork())) {
                BufferedImage image = ArtworkCache.copyImage(info.artworkUrl());
                ArtworkCache.Art art = ArtworkCache.get(info.artworkUrl());
                if (image != null && art != null) {
                    var inside = art.content();
                    artwork = image.getSubimage(inside.x(), inside.y(), inside.width(), inside.height());
                    artworkApplied = true;
                    trackDirty = true;
                }
            }

            StationNowPlaying station = fixedStyle == null ? info.station() : null;
            boolean match = SoundstageAppearance.get().stationMatchArtwork();
            if (match != matchArt) {
                matchArt = match;
                if (station != null) trackDirty = true;
            }
            boolean wantPage = station != null && StationScreenPage.wanted();
            if (wantPage != pageMode) {
                pageMode = wantPage;
                trackDirty = true;
                if (!wantPage && stationPage != null) {
                    ScreenTouch.forget(stationPage);
                    stationPage.release();
                    stationPage = null;
                }
            }
            if (pageMode) {
                if (stationPage == null) stationPage = new StationScreenPage(receiverPos);
                stationPage.update(station, stationTokens, info.stationPosition(now));
                if (texture != null && width > 0 && stationPage.draw(width, height) && composed) composeCard();
            }

            // One pace with vsync on or off; a page's preview may ask for a slower one.
            long gap = Math.max(CardPace.GAP_NANOS, minStepNanos);
            // A still builds its steps one a frame, without the live pace, so it appears finished within moments.
            if (stillSteps > 0) gap = 0;
            if (!pace.due(now, gap)) return;
            if (stillSteps > 0 && stepsTaken >= stillSteps) return;
            if (!painting.compareAndSet(false, true)) return;
            pace.stepped(now, gap);
            stepsTaken++;

            int wantHeight = fixedHeight > 0 ? fixedHeight : Math.max(360, Math.min(1080, displayHeightCells * 180));
            wantHeight &= ~1;
            String chosenStyle = style(info, now);
            // A scene keeps the wide shape it always had; only the plain card and the station card go tall.
            boolean drawsScene = station == null && VisualizerStyles.scene(chosenStyle) != null;
            int wantWidth = (int) Math.round(wantHeight * (drawsScene
                    ? NowPlayingCardPainter.sceneAspect(aspect) : aspect)) & ~1;
            ClientAudioReceiver audio = demo ? null : AudioDecoder.getReceiver(receiverPos);
            double audible = audio == null ? -1 : audio.audibleSequenceThisFrame();
            double heard = audible >= 0 ? audio.timeline().trackMillisAt(audible) : Double.NaN;
            ClientDisplayInfo.Play play = demo ? null : ClientDisplayInfo.play(receiverPos);
            boolean paused = !demo && ClientVideoReceivers.playShown(receiverPos) == PlayState.PAUSED;
            long position = demo ? now / 1_000_000 % DEMO_LENGTH_MILLIS : positionShown(play, heard);
            if (station != null) position = info.stationPosition(now);
            StepInput in = new StepInput(wantWidth, wantHeight, trackDirty, ClientTrackText.title(info.title()),
                    ClientTrackText.artist(info.author()), artwork,
                    artwork != null && info.artworkUrl() != null ? info.artworkUrl() : "",
                    chosenStyle, audio, audible, position,
                    info.durationMillis(), info.stream(), paused, now,
                    audio != null ? audio.masterHeard(audible) : demo ? 1 : AudioDecoder.masterGain(receiverPos),
                    ClientVideoReceivers.notice(receiverPos), demo, station,
                    pageMode, stationPage == null ? null : stationPage.boxes());
            trackDirty = false;
            PAINTER.execute(() -> step(in));
        }

        private StationCard.Labels stationLabels() {
            return new StationCard.Labels(FeaturedStations.HIVE365.name(),
                    Component.translatable("gui.soundstage.card.station.up_next").getString(),
                    Component.translatable("gui.soundstage.card.station.autodj").getString(),
                    Component.translatable("gui.soundstage.card.live").getString(),
                    Component.translatable("gui.soundstage.card.station.just_played").getString(),
                    Component.translatable("gui.soundstage.card.station.choon").getString(),
                    Component.translatable("gui.soundstage.card.station.poon").getString(),
                    Component.translatable("gui.soundstage.card.station.djftw").getString());
        }

        private void apply(Step step) {
            try {
                if (released) return;
                if (texture == null) {
                    texture = VideoTexture.create();
                    layer = VideoTexture.plain("soundstage now-playing still");
                    background = VideoTexture.plain("soundstage now-playing background");
                    scenePixels = VideoTexture.plain("soundstage now-playing scene");
                    bloom = VideoTexture.plain("soundstage now-playing glow");
                    params = VideoTexture.plain("soundstage now-playing layout");
                    data = VideoTexture.plain("soundstage now-playing scene data");
                    sceneParams = VideoTexture.plain("soundstage now-playing scene layout");
                    Minecraft.getInstance().getTextureManager().register(textureId, texture);
                    background.allocate(1, 1);
                    scenePixels.allocate(Visualizer.WIDTH, Visualizer.HEIGHT);
                    bloom.allocate(Visualizer.WIDTH, Visualizer.HEIGHT);
                    params.allocate(CardParams.COLUMNS, CardParams.ROWS);
                    sceneParams.allocate(CardParams.COLUMNS, CardParams.ROWS);
                    data.allocate(1, 1);
                }
                boolean resized = step.width() != width || step.height() != height;
                if (resized) {
                    layer.allocate(step.width(), step.height());
                    layer.clear();
                    width = step.width();
                    height = step.height();
                    texture.allocate(width, height);
                    if (sceneColour != null) {
                        sceneColour.free();
                        sceneColour = null;
                    }
                    composed = false;
                }
                Upload bg = step.background();
                if (bg != null) {
                    background.allocate(bg.width(), bg.height());
                    background.write(bg.pixels(), 0, 0, bg.width(), bg.height());
                }
                Upload sc = step.scene();
                if (sc != null) scenePixels.write(sc.pixels(), 0, 0, sc.width(), sc.height());
                int wantDataWidth = Math.max(1, step.dataWidth()), wantDataHeight = Math.max(1, step.dataHeight());
                if (step.kind() == Kind.VECTOR && (wantDataWidth != dataWidth || wantDataHeight != dataHeight)) {
                    dataWidth = wantDataWidth;
                    dataHeight = wantDataHeight;
                    data.allocate(dataWidth, dataHeight);
                    data.clear();
                }
                for (Upload patch : step.data()) data.write(patch.pixels(), patch.x(), patch.y(), patch.width(),
                        patch.height());
                params.write(step.params(), 0, 0, CardParams.COLUMNS, CardParams.ROWS);
                if (step.sceneParams() != null) {
                    sceneParams.write(step.sceneParams(), 0, 0, CardParams.COLUMNS, CardParams.ROWS);
                }
                if (step.kind() == Kind.VECTOR && sceneColour == null) {
                    sceneColour = VideoTexture.plain("soundstage now-playing scene picture");
                    sceneColour.allocate(width, height);
                    sceneColour.clear();
                }
                if ((step.changed() || resized || !composed) && GpuCompose.available()) {
                    compose(step.kind(), step.shader(), sc != null);
                }
                pageShown = step.shown() != null;
                if (pageShown) {
                    CardPage.Key key = new CardPage.Key(receiver, width, height, step.kind() != Kind.CARD);
                    if (page != null && !page.key().equals(key)) {
                        page.release();
                        page = null;
                    }
                    if (page == null) {
                        page = CardPage.acquire(key);
                        overlayDrawn = -1;
                    }
                    page.show(step.shown(), step.art());
                } else if (page != null) {
                    page.release();
                    page = null;
                }
                if (step.station() != null) {
                    if (stationCard == null) {
                        stationCard = new StationCardPage();
                        overlayDrawn = -1;
                    }
                    stationCard.show(step.station(), step.art(), width, height);
                } else if (stationCard != null) {
                    stationCard.close();
                    stationCard = null;
                }
            } finally {
                free(step);
            }
        }

        private void compose(Kind kind, String shader, boolean pixels) {
            if (pixels) GpuCompose.bloom(scenePixels, params, bloom);
            if (kind == Kind.VECTOR) GpuCompose.scene(shader, data, background, sceneParams, sceneColour);
            composedKind = kind;
            composeCard();
        }

        private void composeCard() {
            VideoTexture input = switch (composedKind) {
                case CARD -> background;
                case PIXEL -> scenePixels;
                case VECTOR -> sceneColour;
            };
            if (input == null) return;
            long drawn = overlayComposites();
            StreamingTexture over = overlay();
            GpuCompose.compose(input, bloom, over, params, texture);
            texture.fillMipmaps();
            composed = true;
            overlayDrawn = over == layer ? -1 : drawn;
            overlaid |= over != layer;
            if (fixedStyle != null) PREVIEWS_DRAWN.add(textureId);
        }

        private void dropScene(String why, Throwable t) {
            if (sceneStyle != null && FAILED.add(sceneStyle)) {
                LoggerFactory.getLogger("Soundstage").warn("the visualizer {} failed {} and is left out "
                        + "for this session: {}", sceneStyle, why, t.toString());
            }
            scene = null;
            sceneShader = "";
        }

        private void choose(String style, int width, int height) {
            if (style.equals(sceneStyle)) return;
            sceneStyle = style;
            scene = null;
            sceneShader = "";
            lastSceneValid = false;
            if (FAILED.contains(style)) return;
            Addons.Visual visual = VisualizerStyles.scene(style);
            if (visual == null) return;
            try {
                Visualizer made = visual.factory().create();
                String shader = visual.factory().shader();
                shader = shader == null ? "" : shader.strip();
                if (made instanceof VectorVisualizer && shader.isEmpty()) {
                    throw new IllegalStateException("a vector scene names no shader");
                }
                if (!(made instanceof VectorVisualizer) && !shader.isEmpty()) {
                    throw new IllegalStateException("a scene with a shader is not a vector scene");
                }
                if (!shader.isEmpty() && !GpuCompose.sceneShaderKnown(shader)) {
                    throw new IllegalStateException("its shader " + shader + " was not registered at startup");
                }
                scene = made;
                sceneShader = shader;
            } catch (Throwable t) {
                dropScene("to start", t);
            }
        }

        private List<NowPlayingCardPainter.Decor> decor(int width, int height) {
            if (scene == null) return List.of();
            List<CardDecor> pieces;
            try {
                pieces = scene.decor(width, height);
            } catch (Throwable t) {
                dropScene("to lay out its labels", t);
                return List.of();
            }
            if (pieces == null) return List.of();
            List<NowPlayingCardPainter.Decor> out = new ArrayList<>();
            for (CardDecor d : pieces) {
                if (d == null || d.kind() == null || out.size() >= CardDecor.MAX_PIECES) continue;
                String text = d.text() == null ? "" : d.text();
                if (text.length() > CardDecor.MAX_TEXT) text = text.substring(0, CardDecor.MAX_TEXT);
                switch (d.kind()) {
                    case ARTWORK -> out.add(new NowPlayingCardPainter.Decor("", d.x(), d.y(), 0, 0, true,
                            Math.max(0, Math.min(height, d.radius()))));
                    case TICK -> out.add(new NowPlayingCardPainter.Decor("", d.x(), d.y(),
                            Math.max(0, Math.min(width, d.size())), d.argb(), false, 0));
                    case LABEL -> {
                        if (!text.isEmpty()) out.add(new NowPlayingCardPainter.Decor(text, d.x(), d.y(),
                                Math.max(1, Math.min(height, d.size())), d.argb(), false, 0));
                    }
                }
            }
            return out;
        }

        private final class Target implements VectorTarget {
            int width, height, dataWidth, dataHeight;
            long sent;

            @Override
            public int width() {
                return width;
            }

            @Override
            public int height() {
                return height;
            }

            @Override
            public void param(int index, int value) {
                if (index >= 0 && index < CardParams.VALUES) sceneValues.set(index, value);
            }

            @Override
            public void data(int x, int y, int w, int h, byte[] rgba) {
                if (rgba == null || w <= 0 || h <= 0 || x < 0 || y < 0 || x + w > dataWidth || y + h > dataHeight
                        || rgba.length != w * h * 4) {
                    return;
                }
                sent += rgba.length;
                if (sent > (long) VectorVisualizer.MAX_DATA_FACTOR * dataWidth * dataHeight * 4) {
                    throw new IllegalStateException("it sent more data in one step than its data picture holds twice");
                }
                ByteBuffer bytes = MemoryUtil.memAlloc(rgba.length);
                bytes.put(rgba).flip();
                sceneData.add(new Upload(x, y, w, h, bytes));
            }
        }

        private final Target target = new Target();
        private boolean stepPage;

        private void step(StepInput in) {
            Upload pixels = null;
            ByteBuffer sceneBytes = null;
            Upload bg = null;
            List<Upload> data = null;
            ByteBuffer paramBytes = null;
            boolean handed = false;
            try {
                if (released) return;
                boolean resized = painter == null || painter.width() != in.width() || painter.height() != in.height();
                if (resized) painter = new NowPlayingCardPainter(in.width(), in.height());
                boolean newTrack = resized || in.newTrack() || in.page() != stepPage;
                stepPage = in.page();
                if (newTrack) {
                    painter.setTrack(in.title(), in.author(), in.art());
                    painter.setStation(in.station(), in.station() == null ? null : stationLabels(), matchArt);
                    stationTokens = painter.stationTokens();
                }
                painter.setStationBoxes(in.pageBoxes());
                choose(in.style(), in.width(), in.height());
                if (!Objects.equals(sceneStyle, decorStyle) || painter != decorPainter) {
                    decorStyle = sceneStyle;
                    decorPainter = painter;
                    painter.setDecor(decor(in.width(), in.height()));
                }
                double[] bars = analyse(in, spectrumBands(in));
                boolean paused = in.paused() && !sampled;
                VisualizerInput input = new VisualizerInput(bars, feed.level(), feed.onset(), feed.treble(),
                        feed.beat(), feed.beatAt(), in.now() / 1e9, !paused, feed.bass(), feed.left(), feed.right(),
                        painter.hue(), in.volumeGain(), in.width(), in.height(), painter.background() != null,
                        feed.spectrum());
                stepParams.clear();
                Kind kind = Kind.CARD;
                boolean sceneChanged = false;
                int dataW = 0, dataH = 0;
                sceneData.clear();
                if (in.station() == null && scene instanceof VectorVisualizer vector) {
                    try {
                        dataW = Math.max(0, Math.min(VectorVisualizer.MAX_DATA_SIDE, vector.dataWidth()));
                        dataH = Math.max(0, Math.min(VectorVisualizer.MAX_DATA_SIDE, vector.dataHeight()));
                        target.width = in.width();
                        target.height = in.height();
                        target.dataWidth = dataW;
                        target.dataHeight = dataH;
                        target.sent = 0;
                        sceneValues.clear();
                        vector.step(input, target);
                        kind = Kind.VECTOR;
                    } catch (Throwable t) {
                        for (Upload patch : sceneData) MemoryUtil.memFree(patch.pixels());
                        sceneData.clear();
                        dropScene("while drawing", t);
                    }
                } else if (in.station() == null && scene != null) {
                    try {
                        scene.step(input, scenePixelsRgb);
                        kind = Kind.PIXEL;
                    } catch (Throwable t) {
                        dropScene("while drawing", t);
                    }
                }
                if (kind == Kind.CARD) {
                    painter.cardParams(stepParams, bars, in.position(), in.duration(), in.stream());
                } else {
                    if (kind == Kind.PIXEL) {
                        float glow;
                        try {
                            glow = scene.bloom();
                        } catch (Throwable t) {
                            glow = 0.35f;
                        }
                        if (!(glow >= 0)) glow = 0;
                        stepParams.set(CardParams.MODE, CardParams.MODE_PIXEL);
                        stepParams.set(CardParams.PIXEL_BLOOM, Math.round(Math.min(1, glow) * 10000));
                        stepParams.set(CardParams.PIXEL_GAP_KEEP, PIXEL_GAP_KEEP);
                        stepParams.set(CardParams.PIXEL_GAP_FROM, PIXEL_GAP_FROM);
                        pixels = new Upload(0, 0, Visualizer.WIDTH, Visualizer.HEIGHT,
                                rgba(pixelBuffers.take(), scenePixelsRgb, scenePixelsRgb.length, true));
                    } else {
                        stepParams.set(CardParams.MODE, CardParams.MODE_SCENE);
                        sceneChanged = !lastSceneValid || !sceneValues.sameAs(lastSceneValues);
                        lastSceneValues.copyFrom(sceneValues);
                        lastSceneValid = true;
                        sceneBytes = paramBuffers.take();
                        sceneValues.write(sceneBytes);
                        sceneBytes.flip();
                    }
                    painter.sceneParams(stepParams, in.position(), in.duration(), in.stream());
                }
                labels();
                painter.setLabels(liveLabel, pausedLabel);
                painter.setNotice(in.notice());
                NowPlayingCardPainter.Shown shown = null;
                StationCard.Shown stationShown = null;
                if (in.station() == null) {
                    shown = painter.shown(kind != Kind.CARD, in.position(), in.duration(), in.stream(), paused);
                } else if (!in.page()) {
                    stationShown = painter.stationShown(in.position());
                }
                if (newTrack) {
                    NowPlayingCardPainter.Background b = painter.background();
                    bg = b == null ? new Upload(0, 0, 1, 1, rgba(new int[1], 1, true))
                            : new Upload(0, 0, b.width(), b.height(), rgba(b.argb(), b.width() * b.height(), true));
                }
                data = new ArrayList<>(sceneData);
                sceneData.clear();
                boolean changed = !lastParamsValid || !stepParams.sameAs(lastParams)
                        || bg != null || pixels != null || !data.isEmpty() || sceneChanged;
                lastParams.copyFrom(stepParams);
                lastParamsValid = true;
                paramBytes = paramBuffers.take();
                stepParams.write(paramBytes);
                ready.add(new Step(in.width(), in.height(), bg, pixels, paramBytes.flip(), kind, changed, sceneShader,
                        sceneBytes, dataW, dataH, data, shown, in.artUrl(), stationShown));
                handed = true;
                if (released) drain();
            } catch (RuntimeException e) {
                if (!paintFailureLogged) {
                    paintFailureLogged = true;
                    LoggerFactory.getLogger("Soundstage").warn("a now-playing card failed to paint; later "
                            + "failures of this card are not logged", e);
                }
            } finally {
                if (!handed) freeUnhanded(pixels, sceneBytes, bg, data, paramBytes);
                painting.set(false);
            }
        }

        // A step that fails before it is handed on frees what it allocated; a repeating failure would leak each time.
        private void freeUnhanded(Upload pixels, ByteBuffer sceneBytes, Upload bg, List<Upload> data,
                                  ByteBuffer paramBytes) {
            if (pixels != null) pixelBuffers.give(pixels.pixels());
            if (sceneBytes != null) paramBuffers.give(sceneBytes);
            if (bg != null) MemoryUtil.memFree(bg.pixels());
            if (data != null) for (Upload patch : data) MemoryUtil.memFree(patch.pixels());
            if (paramBytes != null) paramBuffers.give(paramBytes);
            for (Upload patch : sceneData) MemoryUtil.memFree(patch.pixels());
            sceneData.clear();
        }

        private boolean paintFailureLogged;

        // The finer bands the scene asks for, within the input's limit; none for a station's card or a failed scene.
        private int spectrumBands(StepInput in) {
            if (in.station() != null || scene == null) return 0;
            try {
                return Math.max(0, Math.min(VisualizerInput.MAX_SPECTRUM, scene.spectrumBands()));
            } catch (Throwable t) {
                dropScene("while asking for its bands", t);
                return 0;
            }
        }

        // The card's two labels in the player's language, looked up again only when the language changes.
        private void labels() {
            Language language = Language.getInstance();
            if (language == labelsLanguage) return;
            labelsLanguage = language;
            liveLabel = Component.translatable("gui.soundstage.card.live").getString();
            pausedLabel = Component.translatable("gui.soundstage.card.paused").getString();
        }

        private double[] analyse(StepInput in, int fineBands) {
            double dt = lastSampleNanos == 0 ? 0 : (in.now() - lastSampleNanos) / 1e9;
            lastSampleNanos = in.now();
            feed.spectrumBands(fineBands);
            boolean live = liveSound(in);
            sampled = in.demo() || fixedStyle != null && !live;
            if (sampled) {
                demoBeat(in.now() / 1e9);
                feed.heardSample(dt, in.now() / 1e9);
            } else if (live) {
                feed.heard(dt, in.now() / 1e9);
                feed.scopes(in.audible(), in.audio().ring::get);
            } else {
                feed.silence(dt);
            }
            return feed.bars();
        }

        // Reads the window around the heard position; false while paused, stopped or short of a frame.
        private boolean liveSound(StepInput in) {
            ClientAudioReceiver audio = in.audio();
            return audio != null && in.audible() >= 0 && !in.paused() && feed.window(in.audible(), audio.ring::get);
        }

        // 120 beats a minute: a falling kick, an off-beat hat and a chord that moves every two seconds.
        private void demoBeat(double seconds) {
            float[] mono = feed.sampleWindow();
            int n = mono.length;
            for (int i = 0; i < n; i++) {
                double t = seconds - (n - 1 - i) / 48_000.0;
                double beat = t - Math.floor(t / 0.5) * 0.5;
                double kick = 0.8 * Math.exp(-beat * 14)
                        * Math.sin(2 * Math.PI * (48 + 70 * Math.exp(-beat * 25)) * beat);
                double off = (t + 0.25) - Math.floor((t + 0.25) / 0.5) * 0.5;
                long k = (long) Math.floor(t * 48_000) * 0x9E3779B97F4A7C15L;
                double noise = ((k >>> 40) & 0xFFFF) / 32768.0 - 1;
                double hat = 0.12 * Math.exp(-off * 70) * noise;
                double root = DEMO_ROOTS[(int) Math.floorMod((long) Math.floor(t / 2), DEMO_ROOTS.length)];
                double pad = 0.08 * (Math.sin(2 * Math.PI * root * t) + Math.sin(2 * Math.PI * root * 1.26 * t)
                        + Math.sin(2 * Math.PI * root * 1.5 * t));
                mono[i] = (float) (kick + hat + pad);
            }
        }

        private void free(Step step) {
            if (step.background() != null) MemoryUtil.memFree(step.background().pixels());
            if (step.scene() != null) pixelBuffers.give(step.scene().pixels());
            for (Upload patch : step.data()) MemoryUtil.memFree(patch.pixels());
            paramBuffers.give(step.params());
            if (step.sceneParams() != null) paramBuffers.give(step.sceneParams());
        }

        private void drain() {
            Step step;
            while ((step = ready.poll()) != null) free(step);
        }

        void release() {
            released = true;
            if (page != null) {
                page.release();
                page = null;
            }
            pageShown = false;
            if (stationCard != null) {
                stationCard.close();
                stationCard = null;
            }
            if (stationPage != null) {
                ScreenTouch.forget(stationPage);
                stationPage.release();
                stationPage = null;
            }
            if (texture != null) {
                Minecraft.getInstance().getTextureManager().release(textureId);
                layer.free();
                background.free();
                scenePixels.free();
                bloom.free();
                params.free();
                data.free();
                sceneParams.free();
                if (sceneColour != null) sceneColour.free();
                sceneColour = null;
                texture = null;
            }
            composed = false;
            overlaid = false;
            drain();
            paramBuffers.close();
            pixelBuffers.close();
        }
    }
}
