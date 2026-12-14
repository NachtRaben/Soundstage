package com.nachtraben.soundstage.hive365.client;

import com.nachtraben.soundstage.client.armaweave.PageGame;
import com.nachtraben.soundstage.core.hive365.StationVote;
import com.nachtraben.soundstage.network.ReceiverNoticeS2CPacket;
import com.nachtraben.soundstage.network.SpeakerControlC2SPacket;
import com.nachtraben.soundstage.util.PlayerMessage;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

// A deliberate press on a station page's button: a right-click that started and ended on the same button, found by the
// game's touch code, never by the page.
public final class StationButtons {
    private static final long NOTICE_NANOS = 8_000_000_000L;
    private static final Map<BlockPos, Notice> NOTICES = new HashMap<>();

    public record Notice(String text, boolean refused, long at) {}

    private StationButtons() {
    }

    // Play or Pause: the receiver's own play request, so the server's lock and ownership checks decide it.
    public static void play(BlockPos receiverPos) {
        NOTICES.remove(receiverPos);
        PageGame.GAME.send(new SpeakerControlC2SPacket(receiverPos, SpeakerControlC2SPacket.Action.PLAY_PAUSE, "", 0));
    }

    // A receiver's notice, such as a refused control, kept for its station page as its own screen keeps it.
    // A line that only confirms a queue change is the receiver page's own, not the station screen's.
    public static void notice(ReceiverNoticeS2CPacket packet) {
        if (packet.severity() == ReceiverNoticeS2CPacket.Severity.INFO) return;
        NOTICES.put(packet.receiverPos(), new Notice(PlayerMessage.decoded(packet.text()).getString(),
                packet.severity() == ReceiverNoticeS2CPacket.Severity.REFUSED, System.nanoTime()));
    }

    public static void clear() {
        NOTICES.clear();
    }

    public static @Nullable Notice notice(BlockPos receiverPos, long nowNanos) {
        Notice n = NOTICES.get(receiverPos);
        if (n != null && nowNanos - n.at() > NOTICE_NANOS) {
            NOTICES.remove(receiverPos);
            return null;
        }
        return n;
    }

    // which is "choon", "poon" or "djftw"; receiverPos is the receiver whose display was pressed.
    public static void press(BlockPos receiverPos, String which) {
        StationVotes.press(receiverPos, StationVote.named(which));
    }

    // The station page's gear: opens the player's own station settings.
    public static void openSettings(BlockPos receiverPos) {
        StationVotes.settings(receiverPos, null);
    }
}
