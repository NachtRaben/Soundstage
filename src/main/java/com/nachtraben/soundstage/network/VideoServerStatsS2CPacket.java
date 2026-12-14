package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.video.NoPictureReason;
import com.nachtraben.soundstage.core.video.backend.ReceiverStats;
import com.nachtraben.soundstage.core.video.backend.ServerActivity;
import com.nachtraben.soundstage.core.video.backend.ServerVideoStats;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

// `receiver` is the figures of the receiver the operator asked at, or null.
public record VideoServerStatsS2CPacket(BlockPos pos, ServerVideoStats stats, ReceiverStats receiver)
        implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, VideoServerStatsS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "video_server_stats_s2c",
                    VideoServerStatsS2CPacket::write, VideoServerStatsS2CPacket::read);

    public VideoServerStatsS2CPacket {
        pos = pos.immutable();
    }

    public VideoServerStatsS2CPacket(BlockPos pos, ServerVideoStats stats) {
        this(pos, stats, null);
    }

    private static VideoServerStatsS2CPacket read(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int providerCount = Bounded.count(buf, ServerVideoStats.MAX_PROVIDERS, "decoders");
        List<ServerVideoStats.Provider> providers = new ArrayList<>(providerCount);
        for (int i = 0; i < providerCount; i++) {
            providers.add(new ServerVideoStats.Provider(buf.readUtf(40), buf.readUtf(ServerVideoStats.MAX_TEXT),
                    buf.readUtf(ServerVideoStats.MAX_MESSAGE), buf.readUtf(ServerVideoStats.MAX_MESSAGE),
                    buf.readBoolean(), buf.readBoolean(), buf.readUtf(ServerVideoStats.MAX_TEXT)));
        }
        String folder = buf.readUtf(ServerVideoStats.MAX_PATH);
        ServerVideoStats.Activity activity = readActivity(buf);
        int rowCount = Bounded.count(buf, ServerVideoStats.MAX_ROWS, "pictures");
        List<ServerVideoStats.Row> rows = new ArrayList<>(rowCount);
        for (int i = 0; i < rowCount; i++) rows.add(readRow(buf));
        ServerVideoStats.Strip strip = new ServerVideoStats.Strip(buf.readVarInt() - 1, buf.readVarInt(),
                buf.readVarInt(), buf.readUtf(ServerVideoStats.MAX_TEXT), buf.readBoolean(), buf.readBoolean(),
                buf.readVarInt() - 1);
        int noticeCount = Bounded.count(buf, ServerVideoStats.MAX_NOTICES, "notices");
        List<String> notices = new ArrayList<>(noticeCount);
        for (int i = 0; i < noticeCount; i++) notices.add(buf.readUtf(ServerVideoStats.MAX_TEXT));
        int encoderCount = Bounded.count(buf, ServerVideoStats.MAX_ENCODERS, "encoders");
        List<ServerVideoStats.Encoder> encoders = new ArrayList<>(encoderCount);
        for (int i = 0; i < encoderCount; i++) {
            encoders.add(new ServerVideoStats.Encoder(buf.readUtf(40), buf.readBoolean(), buf.readBoolean(),
                    buf.readUtf(60), buf.readBoolean(), Bounded.readEnum(buf, ServerVideoStats.EncoderState.class),
                    buf.readUtf(ServerVideoStats.MAX_TEXT)));
        }
        ReceiverStats receiver = buf.readBoolean() ? readReceiver(buf) : null;
        return new VideoServerStatsS2CPacket(pos,
                new ServerVideoStats(providers, folder, rows, strip, notices, activity,
                encoders), receiver);
    }

    private static ServerVideoStats.Row readRow(FriendlyByteBuf buf) {
        return new ServerVideoStats.Row(buf.readLong(), buf.readUtf(ServerVideoStats.MAX_TEXT),
                Bounded.readEnum(buf, ServerVideoStats.Way.class), buf.readUtf(40),
                buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                buf.readVarInt(), buf.readVarInt(), Bounded.readEnum(buf, ServerVideoStats.State.class),
                buf.readUtf(ServerVideoStats.MAX_TEXT));
    }

    private static void writeRow(FriendlyByteBuf buf, ServerVideoStats.Row row) {
        buf.writeLong(row.position());
        buf.writeUtf(row.title(), ServerVideoStats.MAX_TEXT);
        buf.writeVarInt(row.way().ordinal());
        buf.writeUtf(row.encoder(), 40);
        buf.writeVarInt(row.sourceHeight());
        buf.writeVarInt(row.width());
        buf.writeVarInt(row.height());
        buf.writeVarInt(row.paceTenths());
        buf.writeVarInt(row.aheadMillis());
        buf.writeVarInt(row.milliCores());
        buf.writeVarInt(row.stepLines());
        buf.writeVarInt(row.state().ordinal());
        buf.writeUtf(row.reason(), ServerVideoStats.MAX_TEXT);
    }

    private static ReceiverStats readReceiver(FriendlyByteBuf buf) {
        ServerVideoStats.Row picture = buf.readBoolean() ? readRow(buf) : null;
        boolean passing = buf.readBoolean();
        NoPictureReason noPicture = Bounded.readEnum(buf, NoPictureReason.class);
        int rate = natural(buf);
        int watching = natural(buf);
        int hearing = natural(buf);
        if (watching > ReceiverStats.MAX_PLAYERS || hearing > ReceiverStats.MAX_PLAYERS) {
            throw new DecoderException("Video statistics name more players than a server holds");
        }
        return new ReceiverStats(picture, passing, noPicture, rate, watching, hearing, buf.readBoolean());
    }

    private static void writeReceiver(FriendlyByteBuf buf, ReceiverStats receiver) {
        buf.writeBoolean(receiver.picture() != null);
        if (receiver.picture() != null) writeRow(buf, receiver.picture());
        buf.writeBoolean(receiver.passing());
        buf.writeVarInt(receiver.noPicture().ordinal());
        buf.writeVarInt(receiver.frameRateTenths());
        buf.writeVarInt(receiver.watching());
        buf.writeVarInt(receiver.hearing());
        buf.writeBoolean(receiver.surround());
    }

    private static int natural(FriendlyByteBuf buf) {
        int value = buf.readVarInt();
        if (value < 0) throw new DecoderException("Video statistics name a negative count");
        return value;
    }

    private static long naturalLong(FriendlyByteBuf buf) {
        long value = buf.readVarLong();
        if (value < 0) throw new DecoderException("Video statistics name a negative count");
        return value;
    }

    private static ServerVideoStats.Activity readActivity(FriendlyByteBuf buf) {
        int playing = natural(buf);
        int processor = natural(buf);
        int card = natural(buf);
        int addon = natural(buf);
        int passed = natural(buf);
        int waitingCount = Bounded.count(buf, ServerVideoStats.MAX_WAITING, "reasons a picture waits");
        List<ServerVideoStats.Waiting> waiting = new ArrayList<>(waitingCount);
        for (int i = 0; i < waitingCount; i++) {
            waiting.add(new ServerVideoStats.Waiting(Bounded.readEnum(buf, ServerVideoStats.State.class),
                    buf.readUtf(ServerVideoStats.MAX_TEXT), natural(buf)));
        }
        ServerVideoStats.Pictures pictures = new ServerVideoStats.Pictures(processor, card, addon, passed, waiting);
        ServerVideoStats.Sound sound = new ServerVideoStats.Sound(natural(buf), natural(buf), natural(buf));
        ServerVideoStats.Audience audience = new ServerVideoStats.Audience(natural(buf), natural(buf));
        ServerActivity.Rates sent = new ServerActivity.Rates(naturalLong(buf), naturalLong(buf), naturalLong(buf),
                naturalLong(buf), naturalLong(buf));
        ServerVideoStats.Memory memory = new ServerVideoStats.Memory(naturalLong(buf), naturalLong(buf));
        ServerActivity.Totals since = new ServerActivity.Totals(naturalLong(buf), naturalLong(buf), naturalLong(buf),
                naturalLong(buf), naturalLong(buf), naturalLong(buf), natural(buf));
        return new ServerVideoStats.Activity(playing, pictures, sound, audience, sent, memory, since);
    }

    private static void writeActivity(FriendlyByteBuf buf, ServerVideoStats.Activity a) {
        buf.writeVarInt(Math.max(0, a.receiversPlaying()));
        ServerVideoStats.Pictures p = a.pictures();
        buf.writeVarInt(Math.max(0, p.onProcessor()));
        buf.writeVarInt(Math.max(0, p.onCard()));
        buf.writeVarInt(Math.max(0, p.byAddon()));
        buf.writeVarInt(Math.max(0, p.passedOn()));
        buf.writeVarInt(p.waiting().size());
        for (ServerVideoStats.Waiting waiting : p.waiting()) {
            buf.writeVarInt(waiting.state().ordinal());
            buf.writeUtf(waiting.reason(), ServerVideoStats.MAX_TEXT);
            buf.writeVarInt(Math.max(0, waiting.count()));
        }
        buf.writeVarInt(Math.max(0, a.sound().sending()));
        buf.writeVarInt(Math.max(0, a.sound().soundOnly()));
        buf.writeVarInt(Math.max(0, a.sound().surround()));
        buf.writeVarInt(Math.max(0, a.audience().watching()));
        buf.writeVarInt(Math.max(0, a.audience().hearing()));
        ServerActivity.Rates sent = a.sent();
        buf.writeVarLong(Math.max(0, sent.pictureBytesPerSecond()));
        buf.writeVarLong(Math.max(0, sent.pictureBytesPeak()));
        buf.writeVarLong(Math.max(0, sent.soundBytesPerSecond()));
        buf.writeVarLong(Math.max(0, sent.soundBytesPeak()));
        buf.writeVarLong(Math.max(0, sent.capBytesPerSecond()));
        buf.writeVarLong(Math.max(0, a.memory().relayBytes()));
        buf.writeVarLong(Math.max(0, a.memory().surroundBytes()));
        ServerActivity.Totals since = a.since();
        buf.writeVarLong(Math.max(0, since.conversions()));
        buf.writeVarLong(Math.max(0, since.passes()));
        buf.writeVarLong(Math.max(0, since.stepsDown()));
        buf.writeVarLong(Math.max(0, since.heldOut()));
        buf.writeVarLong(Math.max(0, since.givenUp()));
        buf.writeVarLong(Math.max(0, since.failed()));
        buf.writeVarInt(Math.max(0, since.mostAtOnce()));
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        ServerVideoStats s = stats;
        buf.writeVarInt(s.providers().size());
        for (ServerVideoStats.Provider p : s.providers()) {
            buf.writeUtf(p.id(), 40);
            buf.writeUtf(p.title(), ServerVideoStats.MAX_TEXT);
            buf.writeUtf(p.decodes(), ServerVideoStats.MAX_MESSAGE);
            buf.writeUtf(p.state(), ServerVideoStats.MAX_MESSAGE);
            buf.writeBoolean(p.on());
            buf.writeBoolean(p.pack());
            buf.writeUtf(p.agreement(), ServerVideoStats.MAX_TEXT);
        }
        buf.writeUtf(s.folder(), ServerVideoStats.MAX_PATH);
        writeActivity(buf, s.activity());
        buf.writeVarInt(s.rows().size());
        for (ServerVideoStats.Row row : s.rows()) writeRow(buf, row);
        ServerVideoStats.Strip strip = s.strip();
        buf.writeVarInt(strip.load() + 1);
        buf.writeVarInt(strip.places());
        buf.writeVarInt(strip.ceiling());
        buf.writeUtf(strip.change(), ServerVideoStats.MAX_TEXT);
        buf.writeBoolean(strip.settling());
        buf.writeBoolean(strip.resting());
        buf.writeVarInt(strip.sessions() + 1);
        buf.writeVarInt(s.notices().size());
        for (String notice : s.notices()) buf.writeUtf(PacketText.clip(notice, ServerVideoStats.MAX_TEXT),
                ServerVideoStats.MAX_TEXT);
        buf.writeVarInt(s.encoders().size());
        for (ServerVideoStats.Encoder e : s.encoders()) {
            buf.writeUtf(e.id(), 40);
            buf.writeBoolean(e.pack());
            buf.writeBoolean(e.card());
            buf.writeUtf(e.codecs(), 60);
            buf.writeBoolean(e.on());
            buf.writeVarInt(e.state().ordinal());
            buf.writeUtf(e.reason(), ServerVideoStats.MAX_TEXT);
        }
        buf.writeBoolean(receiver != null);
        if (receiver != null) writeReceiver(buf, receiver);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
