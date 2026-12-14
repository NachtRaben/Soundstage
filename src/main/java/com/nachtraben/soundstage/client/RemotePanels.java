package com.nachtraben.soundstage.client;

import com.nachtraben.soundstage.core.view.ReceiverView;
import com.nachtraben.soundstage.core.view.ViewerTable;
import com.nachtraben.soundstage.network.ReceiverViewS2CPacket;
import com.nachtraben.soundstage.network.SpeakerControlC2SPacket;
import dev.armadeus.armalib.platform.client.ClientNetwork;
import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// A drawn remote asks for its receiver's settings as a page asks for its view; the server sends them while the player
// may reach it, and a remote out of sight for two seconds lets them go. No remote drawn, nothing asked or sent.
public final class RemotePanels {
    private static final long KEEP_NANOS = 2_000_000_000L;
    private static final long ASK_AGAIN_NANOS = 3_000_000_000L;

    private static final class Asked {
        final String dimension;
        long at;
        boolean answered;

        Asked(String dimension, long at) {
            this.dimension = dimension;
            this.at = at;
        }
    }

    private static final Map<BlockPos, Long> DRAWN = new ConcurrentHashMap<>();
    private static final Map<BlockPos, ReceiverView.Controls> SHOWN = new ConcurrentHashMap<>();
    private static final Map<BlockPos, Asked> ASKED = new HashMap<>();

    private RemotePanels() {
    }

    // The settings the server last sent for a remote drawn now, or null while unanswered or out of reach.
    public static ReceiverView.Controls drawn(BlockPos receiver) {
        DRAWN.put(receiver, System.nanoTime());
        return SHOWN.get(receiver);
    }

    // What a remote linked there shows now, without drawing it.
    public static ReceiverView.Controls shown(BlockPos receiver) {
        return SHOWN.get(receiver);
    }

    // On the main thread: asks for what is drawn, again when an ask goes unanswered, and lets go of what is not.
    public static void tick(String dimension) {
        long now = System.nanoTime();
        for (Iterator<Map.Entry<BlockPos, Long>> it = DRAWN.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<BlockPos, Long> entry = it.next();
            BlockPos pos = entry.getKey();
            Asked asked = ASKED.get(pos);
            if (now - entry.getValue() > KEEP_NANOS) {
                it.remove();
                if (asked != null) close(pos, asked);
                continue;
            }
            if (asked == null || !asked.answered && now - asked.at > ASK_AGAIN_NANOS) {
                if (asked == null) ASKED.put(pos, asked = new Asked(dimension, now));
                asked.at = now;
                send(pos, SpeakerControlC2SPacket.Action.REQUEST_SYNC, dimension);
            }
        }
    }

    public static void view(ReceiverViewS2CPacket packet) {
        Asked asked = ASKED.get(packet.pos());
        if (asked == null) return;
        asked.answered = true;
        if (!packet.reachable()) SHOWN.remove(packet.pos());
        else if (packet.has(ReceiverView.CONTROLS)) SHOWN.put(packet.pos(), packet.view().controls());
    }

    // Leaving a dimension tells the server to stop; leaving the world needs no word.
    public static void clear(boolean tell) {
        if (tell) {
            Map<BlockPos, Asked> asked = Map.copyOf(ASKED);
            for (Map.Entry<BlockPos, Asked> entry : asked.entrySet()) close(entry.getKey(), entry.getValue());
        }
        ASKED.clear();
        DRAWN.clear();
        SHOWN.clear();
    }

    private static void close(BlockPos pos, Asked asked) {
        ASKED.remove(pos, asked);
        SHOWN.remove(pos);
        send(pos, SpeakerControlC2SPacket.Action.CLOSE_SYNC, asked.dimension);
    }

    private static void send(BlockPos pos, SpeakerControlC2SPacket.Action action, String dimension) {
        ClientNetwork.sendToServer(new SpeakerControlC2SPacket(pos, action, dimension, ViewerTable.PANEL));
    }
}
