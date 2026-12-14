package com.nachtraben.soundstage.client.gui;

import com.nachtraben.soundstage.core.ArtworkPacer;
import com.nachtraben.soundstage.core.RelayedArtwork;
import com.nachtraben.soundstage.network.ArtworkRequestC2SPacket;
import com.nachtraben.soundstage.network.ArtworkS2CPacket;
import dev.armadeus.armalib.platform.client.ClientNetwork;
import dev.armadeus.armalib.platform.client.event.ClientTickEvents;
import dev.armadeus.armalib.ui.ArtworkCache;


public final class ClientArtwork {

    private static final ArtworkPacer PACER = new ArtworkPacer();

    private ClientArtwork() {}

    public static void init() {
        ArtworkCache.relay(RelayedArtwork.PREFIX, ClientArtwork::request);
        ClientTickEvents.POST.register(minecraft -> send());
    }

    public static void left() {
        PACER.clear();
    }

    private static void request(String key) {
        if (RelayedArtwork.tokenOfKey(key) == null) {
            ArtworkCache.fail(key);
            return;
        }
        PACER.add(key);
    }

    private static void send() {
        if (PACER.idle()) return;
        for (String key : PACER.due(System.currentTimeMillis())) post(key);
    }

    private static void post(String key) {
        String token = RelayedArtwork.tokenOfKey(key);
        try {
            ClientNetwork.sendToServer(new ArtworkRequestC2SPacket(token, RelayedArtwork.isLargeKey(key)));
        } catch (RuntimeException e) {
            ArtworkCache.fail(key);
        }
    }

    public static String rowKey(String token) {
        return RelayedArtwork.isToken(token) ? RelayedArtwork.key(token, false) : null;
    }

    public static void receive(ArtworkS2CPacket packet) {
        if (!RelayedArtwork.isToken(packet.token)) return;
        String key = RelayedArtwork.key(packet.token, packet.large);
        if (packet.later) {
            PACER.again(key);
            return;
        }
        if (packet.png.length == 0) {
            ArtworkCache.fail(key);
            return;
        }
        ArtworkCache.put(key, packet.png);
    }
}
