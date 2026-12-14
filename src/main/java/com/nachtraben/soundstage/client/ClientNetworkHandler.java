package com.nachtraben.soundstage.client;

import com.nachtraben.soundstage.client.armaweave.ArmaWeaveScreens;
import com.nachtraben.soundstage.client.armaweave.BrowsePage;
import com.nachtraben.soundstage.client.armaweave.PageGame;
import com.nachtraben.soundstage.client.armaweave.PagePos;
import com.nachtraben.soundstage.client.armaweave.Popouts;
import com.nachtraben.soundstage.client.audio.AudioDecoder;
import com.nachtraben.soundstage.client.audio.ClientTuning;
import com.nachtraben.soundstage.client.gui.ClientArtwork;
import com.nachtraben.soundstage.client.gui.NowPlayingToast;
import com.nachtraben.soundstage.client.video.ClientDisplayInfo;
import com.nachtraben.soundstage.client.video.ClientSubtitleOptions;
import com.nachtraben.soundstage.client.video.ClientSubtitlePictures;
import com.nachtraben.soundstage.client.video.ClientSubtitles;
import com.nachtraben.soundstage.client.video.ClientVideoReceivers;
import com.nachtraben.soundstage.client.video.ServerVideoStatsClient;
import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.core.OAuthPrompt;
import com.nachtraben.soundstage.core.RelayedArtwork;
import com.nachtraben.soundstage.hive365.client.StationButtons;
import com.nachtraben.soundstage.network.ArtworkS2CPacket;
import com.nachtraben.soundstage.network.AudioPacket;
import com.nachtraben.soundstage.network.DisplayInfoS2CPacket;
import com.nachtraben.soundstage.network.LibraryPageS2CPacket;
import com.nachtraben.soundstage.network.ListenS2CPacket;
import com.nachtraben.soundstage.network.MediaBrowseReplyS2CPacket;
import com.nachtraben.soundstage.network.NowPlayingS2CPacket;
import com.nachtraben.soundstage.network.OAuthRequestS2CPacket;
import com.nachtraben.soundstage.network.PlayStateS2CPacket;
import com.nachtraben.soundstage.network.PortableCarrierS2CPacket;
import com.nachtraben.soundstage.network.ReceiverNoticeS2CPacket;
import com.nachtraben.soundstage.network.ReceiverViewS2CPacket;
import com.nachtraben.soundstage.network.RemoteOpenS2CPacket;
import com.nachtraben.soundstage.network.SpeakerSettingsS2CPacket;
import com.nachtraben.soundstage.network.SubtitleOptionsS2CPacket;
import com.nachtraben.soundstage.network.SubtitlePacket;
import com.nachtraben.soundstage.network.SubtitlePicturePacket;
import com.nachtraben.soundstage.network.TuningS2CPacket;
import com.nachtraben.soundstage.network.VideoMarkS2CPacket;
import com.nachtraben.soundstage.network.VideoNoticeS2CPacket;
import com.nachtraben.soundstage.network.VideoPacket;
import com.nachtraben.soundstage.network.VideoReceivedC2SPacket;
import com.nachtraben.soundstage.network.VideoServerStatsS2CPacket;
import com.nachtraben.soundstage.util.PlayerMessage;
import dev.armadeus.armalib.platform.client.ClientNetwork;
import dev.armadeus.armalib.platform.client.event.ClientPlayerEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ClientNetworkHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    private static final OAuthPrompt PROMPT = new OAuthPrompt();
    private static boolean refusalLogged;

    public static void left() {
        PROMPT.forget();
    }

    public static void init() {
        ClientPlayerEvents.COMMAND_SENT.register(command -> PROMPT.commandSent(command, System.nanoTime()));
        ClientNetwork.handle(AudioPacket.PAYLOAD, (payload, context) -> {
            AudioDecoder.handlePacket(payload);
        });
        ClientNetwork.handle(ListenS2CPacket.PAYLOAD, (payload, context) -> AudioDecoder.handleListen(payload));
        ClientNetwork.handle(OAuthRequestS2CPacket.PAYLOAD, (payload, context) -> {
            context.queue(() -> handleOAuthRequest(payload));
        });
        ClientNetwork.handle(ReceiverViewS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> {
                    ArmaWeaveScreens.view(payload);
                    RemotePanels.view(payload);
                }));
        ClientNetwork.handle(ReceiverNoticeS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> {
                    ArmaWeaveScreens.notice(payload);
                    StationButtons.notice(payload);
                }));
        ClientNetwork.handle(NowPlayingS2CPacket.PAYLOAD, (payload, context) -> {
            context.queue(() -> {
                if (!SoundstageAppearance.get().trackChangeToast()) return;
                PagePos receiver = PageGame.page(payload.getReceiverPos());
                if (ArmaWeaveScreens.showsReceiver(receiver) || Popouts.isOpenFor(receiver)) return;
                String artwork = RelayedArtwork.shown(payload.getArtworkUrl(),
                        SoundstageAppearance.get().trackChangeToastArtwork())
                        ? payload.getArtworkUrl() : "";
                NowPlayingToast.show(payload.getReceiverPos(), ClientTrackText.title(payload.getTitle()),
                        ClientTrackText.artist(payload.getArtist()),
                        artwork);
            });
        });
        ClientNetwork.handle(VideoPacket.PAYLOAD, (payload, context) -> {
            context.queue(() -> ClientVideoReceivers.handle(payload));
        });
        ClientNetwork.handle(VideoMarkS2CPacket.PAYLOAD, (payload, context) ->
                ClientNetwork.sendToServer(new VideoReceivedC2SPacket(payload.marker())));
        ClientNetwork.handle(SubtitlePacket.PAYLOAD, (payload, context) -> {
            context.queue(() -> ClientSubtitles.handle(payload));
        });
        ClientNetwork.handle(SubtitlePicturePacket.PAYLOAD, (payload, context) -> {
            context.queue(() -> ClientSubtitlePictures.handle(payload));
        });
        ClientNetwork.handle(SubtitleOptionsS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> ClientSubtitleOptions.handle(payload)));
        ClientNetwork.handle(DisplayInfoS2CPacket.PAYLOAD, (payload, context) -> {
            context.queue(() -> ClientDisplayInfo.handle(payload));
        });
        ClientNetwork.handle(PlayStateS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> ClientDisplayInfo.handle(payload)));
        ClientNetwork.handle(SpeakerSettingsS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> AudioDecoder.declareSpeakers(payload)));
        ClientNetwork.handle(VideoNoticeS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> ClientVideoReceivers.networkNotice(payload.receiverPos(), payload.notice())));
        ClientNetwork.handle(RemoteOpenS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> SoundstageClientInit.openFromRemote(payload.receiverPos())));
        ClientNetwork.handle(MediaBrowseReplyS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> BrowsePage.reply(payload)));
        ClientNetwork.handle(TuningS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> ClientTuning.receive(payload)));
        ClientNetwork.handle(VideoServerStatsS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> ServerVideoStatsClient.receive(payload)));
        ClientNetwork.handle(ArtworkS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> ClientArtwork.receive(payload)));
        ClientNetwork.handle(LibraryPageS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> BrowsePage.page(payload)));
        ClientNetwork.handle(PortableCarrierS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> AudioDecoder.updateCarrier(payload)));
    }

    public static void handleOAuthRequest(OAuthRequestS2CPacket packet) {
        boolean ownWorld = Minecraft.getInstance().isLocalServer();
        boolean google = OAuthPrompt.isVerificationAddress(packet.getVerificationUrl());
        if (!google || !(ownWorld || PROMPT.take(System.nanoTime()))) {
            if (google) {
                hintTypeTheCommand();
            }
            if (!refusalLogged) {
                refusalLogged = true;
                LOGGER.debug("a YouTube sign-in screen this player did not ask for was not opened");
            }
            return;
        }
        ArmaWeaveScreens.openOAuth(packet.getVerificationUrl(), packet.getUserCode());
    }

    public static void signInClicked() {
        PROMPT.asked(System.nanoTime());
    }

    public static boolean acceptsSignIn(String address) {
        return OAuthPrompt.isVerificationAddress(address)
                && (Minecraft.getInstance().isLocalServer() || PROMPT.take(System.nanoTime()));
    }

    private static void hintTypeTheCommand() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return;
        Component hint = Component.translatable("chat.soundstage.oauth.type_it");
        PlayerMessage.chat(minecraft.player, hint);
    }
}
