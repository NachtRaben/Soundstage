package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.client.video.media.MediaVideo;
import com.nachtraben.soundstage.client.video.media.ModuleCapabilities;
import com.nachtraben.soundstage.core.video.DecodeMetrics;
import com.nachtraben.soundstage.core.video.VideoStream;
import dev.armadeus.armaweave.media.VideoDecoderConfig;
import dev.armadeus.armaweave.media.play.PresenterOptions;
import dev.armadeus.armaweave.media.play.VideoPresenter;
import com.nachtraben.soundstage.core.video.VideoCapabilities;
import com.nachtraben.soundstage.core.video.VideoCodec;
import com.nachtraben.soundstage.network.VideoCapabilitiesC2SPacket;
import dev.armadeus.armalib.platform.client.ClientNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.locale.Language;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.function.LongSupplier;

public final class VideoBackends {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    // This computer's own decoding, for the decoders page.
    public static final DecodeMetrics METRICS = new DecodeMetrics(System::nanoTime);
    private static volatile VideoCapabilities reported;
    private static volatile VideoCapabilities logged;

    private VideoBackends() {
    }

    public static int generation() {
        return MediaVideo.generation();
    }

    public static boolean decodes(VideoCodec codec) {
        return MediaVideo.decodes(VideoStream.of(codec));
    }

    public static boolean canDecode(VideoStream stream) {
        return MediaVideo.decodes(stream);
    }

    public static boolean anyOn() {
        return MediaVideo.anyOn();
    }

    // Null while this computer's decoders are still starting.
    public static VideoCapabilities capabilities() {
        return MediaVideo.known();
    }

    // The media module's own name for a decoder it opened, in the player's language.
    public static String decoderTitle(String provider) {
        if (provider == null || provider.isEmpty()) return "";
        String key = "armaweave.media.provider." + provider;
        Language language = Language.getInstance();
        return language.has(key) ? language.getOrDefault(key) : provider;
    }


    // Told once the server has been joined and the module's proofs have run. 10-bit and HDR pictures are shown by the
    // picture pass, so they wait for it too.
    public static void reportCapabilities() {
        boolean deepShown = GpuCompose.available();
        if (Minecraft.getInstance().getConnection() == null) return;
        MediaVideo.tick(deepShown);
        VideoCapabilities now = MediaVideo.proven();
        if (now == null || now.equals(reported)) return;
        if (ClientNetwork.sendToServer(new VideoCapabilitiesC2SPacket(now))) {
            if (!now.equals(logged)) {
                LOGGER.info("video decoding on this computer: {}", ModuleCapabilities.describe(now));
            }
            logged = now;
            reported = now;
        }
    }

    public static void forgetReported() {
        reported = null;
    }

    public static VideoPresenter open(VideoDecoderConfig config, LongSupplier clockNanos,
                                      VideoPresenter.Events events, PresenterOptions options) {
        return MediaVideo.open(config, clockNanos, events, options);
    }
}
