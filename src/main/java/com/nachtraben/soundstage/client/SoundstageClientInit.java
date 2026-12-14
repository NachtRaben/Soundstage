package com.nachtraben.soundstage.client;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.addon.Addons;
import com.nachtraben.soundstage.api.Side;
import com.nachtraben.soundstage.block.ReceiverBlockEntity;
import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.block.speaker.SpeakerBlockEntity;
import com.nachtraben.soundstage.block.speaker.SpeakerDance;
import com.nachtraben.soundstage.client.armaweave.ArmaWeaveScreens;
import com.nachtraben.soundstage.client.armaweave.PageGame;
import com.nachtraben.soundstage.client.armaweave.ServerSettingsPage;
import com.nachtraben.soundstage.client.armaweave.TuningModel;
import com.nachtraben.soundstage.client.audio.AudioDecoder;
import com.nachtraben.soundstage.client.audio.ClientDance;
import com.nachtraben.soundstage.client.audio.ClientTuning;
import com.nachtraben.soundstage.client.audio.ClientAudioReceiver;
import com.nachtraben.soundstage.client.audio.QuietExit;
import com.nachtraben.soundstage.client.audio.SpeakerFormat;
import com.nachtraben.soundstage.client.audio.StreamingSlots;
import com.nachtraben.soundstage.client.gui.ClientArtwork;
import com.nachtraben.soundstage.client.gui.LevelMeterHud;
import com.nachtraben.soundstage.client.render.BlockItemRenderer;
import com.nachtraben.soundstage.client.render.ReceiverBlockEntityRenderer;
import com.nachtraben.soundstage.client.render.RemoteItemRenderer;
import com.nachtraben.soundstage.client.render.ScreenBlockEntityRenderer;
import com.nachtraben.soundstage.client.render.ScreenOverlay;
import com.nachtraben.soundstage.client.render.ScreenSights;
import com.nachtraben.soundstage.client.render.SoundstageRenderTypes;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.client.render.SpeakerBlockEntityRenderer;
import com.nachtraben.soundstage.client.render.StaticMesh;
import com.nachtraben.soundstage.hive365.client.Hive365Client;
import com.nachtraben.soundstage.hive365.client.HiveListsClient;
import com.nachtraben.soundstage.client.video.ScreenTouch;
import com.nachtraben.soundstage.client.video.CaptionPages;
import com.nachtraben.soundstage.client.video.ClientDisplayInfo;
import com.nachtraben.soundstage.client.video.ClientSubtitleOptions;
import com.nachtraben.soundstage.client.video.ClientSubtitles;
import com.nachtraben.soundstage.client.video.ClientVideoReceivers;
import com.nachtraben.soundstage.client.video.GpuCompose;
import com.nachtraben.soundstage.client.video.NowPlayingCards;
import com.nachtraben.soundstage.client.video.ServerVideoStatsClient;
import com.nachtraben.soundstage.network.ServerSettingsRows;
import com.nachtraben.soundstage.registry.ModBlockEntities;
import com.nachtraben.soundstage.registry.ModItems;
import dev.armadeus.armalib.config.client.SettingsPages;
import dev.armadeus.armalib.platform.client.ClientRegistration;
import dev.armadeus.armalib.platform.client.event.ClientLifecycleEvents;
import dev.armadeus.armalib.platform.client.event.ClientTickEvents;
import dev.armadeus.armalib.platform.client.event.LevelRenderEvents;
import dev.armadeus.armalib.render.ArmaItemRenderer;
import dev.armadeus.armalib.render.Pipelines;
import dev.armadeus.armalib.render.RenderRegistration;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.world.level.ItemLike;

import static com.nachtraben.soundstage.client.ClientLifetimes.EnginePhase.STARTED;
import static com.nachtraben.soundstage.client.ClientLifetimes.WorldPhase.JOINED;
import static com.nachtraben.soundstage.client.ClientLifetimes.WorldPhase.LEFT;
import static com.nachtraben.soundstage.client.ClientLifetimes.WorldPhase.LEVEL_CHANGED;

public class SoundstageClientInit {

    public static void clientEntrypoint() {
        Addons.load(Side.CLIENT);
        for (String shader : Addons.sceneShaders()) GpuCompose.registerSceneShader(shader);
        init();
        ClientArtwork.init();
    }

    public static void openSpeakerScreen(SpeakerBlockEntity sbe) {
        ArmaWeaveScreens.openFor(sbe);
    }

    public static void openReceiverScreen(ReceiverBlockEntity cbe) {
        ArmaWeaveScreens.openReceiver(PageGame.page(cbe.getBlockPos()), false);
    }

    // The server has checked the remote's link and reach; the page needs nothing of the client's own world.
    public static void openFromRemote(BlockPos pos) {
        ArmaWeaveScreens.openReceiver(PageGame.page(pos), false);
    }

    public static void openSpeakerConfigScreen(SpeakerBlockEntity sbe) {
        ArmaWeaveScreens.openSpeaker(sbe);
    }

    public static void openDisplayScreen(ScreenBlockEntity screen) {
        ArmaWeaveScreens.openDisplay(screen);
    }

    // What one world holds, in order: on leaving, the speakers are silenced before anything else goes.
    private static void lifetimes() {
        ClientLifetimes.WORLD
                .on(JOINED, "speakers", player -> QuietExit.joined())
                .on(JOINED, "sound support notice", player -> AudioDecoder.joined(player))
                .on(LEVEL_CHANGED, "remote panels", player -> RemotePanels.clear(true));
        clearsLevelState(LEVEL_CHANGED);
        // The disconnect silences them at its start; first here too, so a leave by any other path is silent as well.
        ClientLifetimes.WORLD
                .on(LEFT, "speakers", player -> QuietExit.begin())
                .on(LEFT, "sign-in prompt", player -> ClientNetworkHandler.left())
                .on(LEFT, "station lists", player -> HiveListsClient.clear())
                .on(LEFT, "remote panels", player -> RemotePanels.clear(false));
        clearsLevelState(LEFT);
        ClientLifetimes.WORLD
                .on(LEFT, "sound model", player -> ClientTuning.left())
                .on(LEFT, "artwork requests", player -> ClientArtwork.left())
                .on(LEFT, "server video stats", player -> ServerVideoStatsClient.forget());
        ClientLifetimes.SOUND_ENGINE
                .on(STARTED, "speaker format", library -> SpeakerFormat.engineStarted())
                .on(STARTED, "streaming slots", library -> StreamingSlots.freed());
    }

    // A receiver's position means another place in another level, so all of this goes with the level as well.
    private static void clearsLevelState(ClientLifetimes.WorldPhase phase) {
        ClientLifetimes.WORLD
                .on(phase, "audio receivers", player -> AudioDecoder.clear())
                .on(phase, "video receivers", player -> ClientVideoReceivers.clear())
                .on(phase, "subtitles", player -> ClientSubtitles.clear())
                .on(phase, "display info", player -> ClientDisplayInfo.clear())
                .on(phase, "station pages", player -> Hive365Client.clear())
                .on(phase, "subtitle options", player -> ClientSubtitleOptions.clear())
                .on(phase, "now playing cards", player -> NowPlayingCards.clear())
                .on(phase, "caption pages", player -> CaptionPages.clear())
                .on(phase, "screen notices", player -> ScreenBlockEntityRenderer.forgetAnnounced())
                .on(phase, "screen sights", player -> ScreenSights.clear())
                .on(phase, "static meshes", player -> StaticMesh.invalidateAll());
    }

    public static void init() {
        ClientNetworkHandler.init();
        Hive365Client.init();
        SettingsPages.listen(ServerSettingsRows.MOD, ServerSettingsPage::received);
        ClientTuning.page(TuningModel::changed);
        SpeakerDance.listenWith(ClientDance.READINGS);
        LevelMeterHud.init();

        ClientTickEvents.POST.register(AudioDecoder::tick);
        ClientTickEvents.POST.register(minecraft -> RemotePanels.tick(PageGame.GAME.dimensionId()));
        ClientTickEvents.POST.register(minecraft -> ClientAudioReceiver.observePause());
        ClientTickEvents.POST.register(minecraft -> ArmaWeaveScreens.tick());
        ClientTickEvents.POST.register(
                minecraft -> {
                    ClientVideoReceivers.tick();
                    NowPlayingCards.tick();
                    CaptionPages.tick();
                });
        ClientLifecycleEvents.STOPPING.register(minecraft -> {
            QuietExit.begin();
        });
        lifetimes();
        ClientLifetimes.listen();

        for (SpeakerKind kind : SpeakerKind.values()) {
            ClientRegistration.blockEntityRenderer(ModBlockEntities.speaker(kind),
                    context -> new SpeakerBlockEntityRenderer<>(context, kind));
        }
        ClientRegistration.blockEntityRenderer(
            ModBlockEntities.RECEIVER_BLOCK_ENTITY,
                ReceiverBlockEntityRenderer::new
        );
        ClientRegistration.blockEntityRenderer(
            ModBlockEntities.SCREEN_BLOCK_ENTITY,
                ScreenBlockEntityRenderer::new
        );

        List<Supplier<? extends ItemLike>> blockItems = new ArrayList<>();
        for (SpeakerKind kind : SpeakerKind.values()) blockItems.add(ModItems.speaker(kind));
        blockItems.add(ModItems.RECEIVER_ITEM);
        @SuppressWarnings("unchecked")
        Supplier<? extends ItemLike>[] drawnItems = blockItems.toArray(new Supplier[0]);
        ArmaItemRenderer.register(ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID, "block_item"),
                BlockItemRenderer::new, drawnItems);
        ArmaItemRenderer.register(ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID, "remote"),
                RemoteItemRenderer::new, ModItems.REMOTE);

        //? if >=1.21.11 {
        /*Pipelines.register(SoundstageRenderTypes.SPIDER_PIPELINE);
        Pipelines.register(SoundstageRenderTypes.VIDEO_PIPELINE);
        Pipelines.register(SoundstageRenderTypes.VIDEO_PICTURE_PIPELINE);
        Pipelines.register(SoundstageRenderTypes.CARD_BLOOM_PIPELINE);
        Pipelines.register(SoundstageRenderTypes.CARD_COMPOSE_PIPELINE);
        Pipelines.register(SoundstageRenderTypes.VIDEO_MIP_PIPELINE);
        for (String shader : GpuCompose.sceneShaders()) {
            Pipelines.register(SoundstageRenderTypes.scenePipeline(shader));
        }
        *///?} else {
        RenderRegistration.coreShader(SoundstageRenderTypes.spiderShaderId(),
                com.mojang.blaze3d.vertex.DefaultVertexFormat.NEW_ENTITY, SoundstageRenderTypes::setSpiderShader);
        RenderRegistration.coreShader(SoundstageRenderTypes.videoShaderId(),
                com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK, SoundstageRenderTypes::setVideoShader);
        //?}

        // 1.21.11's queue is drawn before the dispatcher (LevelRendererQueueMixin), and its glows after it, here.
        LevelRenderEvents.AFTER_BLOCK_ENTITIES.register(context -> {
            //? if >=1.21.11 && <26.1 {
            /*StaticMesh.flushBlended();
            *///?} else {
            StaticMesh.flushDeferred();
            //?}
            //? if <1.21.11 {
            ScreenBlockEntityRenderer.flushCaptions();
            //?}
        });
        // The frame ends where every frame reaches, even one whose level skips the point where block entities end.
        LevelRenderEvents.AFTER_LEVEL.register(context -> {
            //? if <26.3 {
            StaticMesh.flushBlendedLate();
            //?}
            StaticMesh.endFrame();
            ScreenOverlay.drawAfterLevel(context.modelView(), context.projection());
            SpeakerBlockEntityRenderer.levelDrawn(context.projection());
            ScreenTouch.frame();
            ClientAudioReceiver.endRenderFrame();
        });

        ClientRegistration.reloadListener(
                ResourceLocation.fromNamespaceAndPath(
                        SoundstageInit.MODID, "static_meshes"),
                (ResourceManagerReloadListener)
                        manager -> {
                            StaticMesh.invalidateAll();
                            GpuCompose.retry();
                        });
    }
}
