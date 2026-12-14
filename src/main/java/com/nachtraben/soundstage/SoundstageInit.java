package com.nachtraben.soundstage;

import com.nachtraben.soundstage.addon.Addons;
import com.nachtraben.soundstage.addon.LiveAudioHost;
import com.nachtraben.soundstage.addon.ReceiverHooks;
import com.nachtraben.soundstage.addon.ReceiverPermissions;
import com.nachtraben.soundstage.api.LiveEnd;
import com.nachtraben.soundstage.api.Side;
import com.nachtraben.soundstage.audio.AudioManagerState;
import com.nachtraben.soundstage.audio.LiveInputSessions;
import com.nachtraben.soundstage.audio.PortableAudioManager;
import com.nachtraben.soundstage.audio.ReceiverAudiences;
import com.nachtraben.soundstage.audio.ReceiverDirectory;
import com.nachtraben.soundstage.audio.ReceiverViews;
import com.nachtraben.soundstage.audio.ServerTuning;
import com.nachtraben.soundstage.audio.SoundSupport;
import com.nachtraben.soundstage.audio.YoutubeAccount;
import com.nachtraben.soundstage.audio.link.ChunkPeek;
import com.nachtraben.soundstage.audio.link.MemberChanges;
import com.nachtraben.soundstage.audio.media.ArtworkRelay;
import com.nachtraben.soundstage.audio.media.DownloadCarryOver;
import com.nachtraben.soundstage.audio.media.LibraryBrowseRequests;
import com.nachtraben.soundstage.audio.media.MediaBrowseRequests;
import com.nachtraben.soundstage.audio.media.MediaFolder;
import com.nachtraben.soundstage.audio.video.PlayerConnections;
import com.nachtraben.soundstage.audio.video.ScreenDisplays;
import com.nachtraben.soundstage.block.speaker.SpeakerPlacementCheck;
import com.nachtraben.soundstage.command.SoundstageCommand;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.YoutubeLibrary;
import com.nachtraben.soundstage.core.video.UploadCap;
import com.nachtraben.soundstage.core.video.backend.ServerActivity;
import com.nachtraben.soundstage.hive365.Hive365;
import com.nachtraben.soundstage.hive365.HiveListsFeed;
import com.nachtraben.soundstage.hive365.ServerRequests;
import com.nachtraben.soundstage.network.NetworkHandler;
import com.nachtraben.soundstage.network.ServerSettingsRows;
import com.nachtraben.soundstage.network.SpeakerUpdates;
import com.nachtraben.soundstage.network.VideoStatsViewers;
import com.nachtraben.soundstage.registry.ModBlockEntities;
import com.nachtraben.soundstage.registry.ModBlocks;
import com.nachtraben.soundstage.registry.ModComponents;
import com.nachtraben.soundstage.registry.ModItems;
import com.nachtraben.soundstage.registry.ModTabs;
import dev.armadeus.armalib.platform.Platform;
import dev.armadeus.armalib.platform.Servers;
import dev.armadeus.armalib.platform.event.CommandEvents;
import dev.armadeus.armalib.platform.event.TickEvents;
import dev.armadeus.armalib.platform.registry.CreativeTabs;
import dev.armadeus.armalib.platform.registry.RegistryEntry;

import static com.nachtraben.soundstage.Lifetimes.PlayerPhase.JOINED;
import static com.nachtraben.soundstage.Lifetimes.PlayerPhase.LEFT;
import static com.nachtraben.soundstage.Lifetimes.ServerPhase.STARTED;
import static com.nachtraben.soundstage.Lifetimes.ServerPhase.STARTING;
import static com.nachtraben.soundstage.Lifetimes.ServerPhase.STOPPED;
import static com.nachtraben.soundstage.Lifetimes.ServerPhase.STOPPING;

public class SoundstageInit {
    public static final String MODID = "soundstage";

    public static void entrypoint() {
        ModComponents.init();
        ModBlocks.init();
        ModItems.init();
        ModBlockEntities.init();
        ModTabs.init();
        NetworkHandler.init();
        Hive365.init();
        ServerSettingsRows.init();
        ReceiverPermissions.declare();
        UploadCap.SERVER.setting(() -> SoundstageConfig.get().maxUploadKbps());

        CommandEvents.REGISTER.register(SoundstageCommand::register);
        Lifetimes.listen();
        // Each phase runs its steps in this order; on stopping, the sound stops before add-ons hear the receivers go.
        Lifetimes.SERVER_RUN
                .on(STARTING, "media folder", server -> MediaFolder.serverStarting(Servers.directory(server),
                        SoundstageConfig.get().enableMediaFolder()))
                .on(STARTING, "artwork cache", server -> ArtworkRelay.serverStarting(Servers.directory(server)))
                .on(STARTING, "downloads carried over", server -> DownloadCarryOver.serverStarting(
                        Platform.gameDirectory()))
                .on(STARTING, "audio manager", server -> AudioManagerState.serverStarting())
                .on(STARTING, "sound support", server -> SoundSupport.serverStarting())
                .on(STARTING, "YouTube support", server -> YoutubeLibrary.log())
                .on(STARTING, "server activity", server -> ServerActivity.SERVER.reset())
                .on(STARTING, "upload cap", server -> UploadCap.SERVER.reset())
                .on(STARTING, "live audio", server -> LiveAudioHost.serverStarting(server))
                .on(STARTING, "receiver directory", server -> ReceiverDirectory.serverStarting(server))
                .on(STARTING, "carried speakers", server -> PortableAudioManager.serverStarting(server))
                .on(STARTING, "sound model", server -> ServerTuning.serverStarting())
                .on(STARTED, "receiver directory", server -> ReceiverDirectory.serverStarted())
                .on(STOPPING, "speaker placement", server -> SpeakerPlacementCheck.forgetAll())
                .on(STOPPING, "speaker updates", server -> SpeakerUpdates.forgetAll())
                .on(STOPPING, "member changes", server -> MemberChanges.forgetAll())
                .on(STOPPING, "chunk peeks", server -> ChunkPeek.forgetAll())
                .on(STOPPING, "carried speakers", server -> PortableAudioManager.serverStopping())
                .on(STOPPING, "sound", AudioManagerState::serverStopping)
                .on(STOPPING, "receiver directory", server -> ReceiverDirectory.afterSoundStopped())
                .on(STOPPING, "receiver views", server -> ReceiverViews.forgetAll())
                .on(STOPPING, "YouTube account", server -> YoutubeAccount.forget())
                .on(STOPPING, "video stats viewers", server -> VideoStatsViewers.forgetAll())
                .on(STOPPING, "receiver audiences", server -> ReceiverAudiences.forgetAll())
                .on(STOPPING, "screen displays", server -> ScreenDisplays.forgetAll())
                .on(STOPPING, "player connections", server -> PlayerConnections.forgetAll())
                .on(STOPPED, "station lists", server -> HiveListsFeed.serverStopped())
                .on(STOPPED, "live audio", server -> LiveAudioHost.serverStopped(server))
                .on(STOPPED, "receiver directory", server -> ReceiverDirectory.serverStopped())
                .on(STOPPED, "media folder", server -> MediaFolder.serverStopped())
                .on(STOPPED, "artwork cache", server -> ArtworkRelay.serverStopped())
                .on(STOPPED, "sound model", server -> ServerTuning.serverStopped());
        Lifetimes.PLAYER
                .on(JOINED, "sound model", player -> ServerTuning.joined(player))
                .on(JOINED, "YouTube update notice", player -> AudioManagerState.operatorJoined(player))
                .on(LEFT, "station lists", player -> HiveListsFeed.forget(player.getUUID()))
                .on(LEFT, "station requests", player -> ServerRequests.forget(player.getUUID()))
                .on(LEFT, "carried speakers", player -> PortableAudioManager.forgetPlayer(player))
                .on(LEFT, "receiver views", player -> ReceiverViews.forgetPlayer(player.getUUID()))
                .on(LEFT, "network", player -> NetworkHandler.forgetPlayer(player.getUUID()))
                .on(LEFT, "player connections", player -> PlayerConnections.forget(player.getUUID()))
                .on(LEFT, "library browsing", player -> LibraryBrowseRequests.forget(player.getUUID()))
                .on(LEFT, "media browsing", player -> MediaBrowseRequests.forget(player.getUUID()))
                .on(LEFT, "artwork", player -> ArtworkRelay.forget(player.getUUID()))
                .on(LEFT, "live input", player -> LiveInputSessions.stop(player.getUUID(), LiveEnd.LEFT))
                .on(LEFT, "video stats viewers", player -> VideoStatsViewers.forgetPlayer(player.getUUID()));
        TickEvents.SERVER_POST.register(server -> {
            SpeakerPlacementCheck.flush();
            SpeakerUpdates.flush();
            MemberChanges.flush();
            ChunkPeek.tick(server);
            ReceiverHooks.drain();
            ReceiverAudiences.tick(server);
            PortableAudioManager.tick(server);
            ReceiverViews.tick(server);
            // The display table is the whole server's: one scan every ten seconds, however many receivers there are.
            if (server.getTickCount() % 200 == 0) ScreenDisplays.pruneExpired(server.overworld().getGameTime());
        });

        CreativeTabs.append(ModTabs.SOUNDSTAGE_TAB, ModItems.inTabOrder().toArray(RegistryEntry[]::new));

        Addons.load(Side.SERVER);
    }
}
