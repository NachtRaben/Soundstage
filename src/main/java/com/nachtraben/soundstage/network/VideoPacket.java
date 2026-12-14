package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.video.VideoStream;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class VideoPacket implements CustomPacketPayload {

    public static final Payload<FriendlyByteBuf, VideoPacket> PAYLOAD = Payload.of(SoundstageInit.MODID, "video",
            VideoPacket::write, VideoPacket::new);

    // The largest unit a client takes: a 2160p keyframe. A connection carries no packet over 2 MiB, so a unit over
    // MAX_PACKET_DATA goes in pieces, which `frames` makes and the client puts back together.
    public static final int MAX_DATA = 4 * 1024 * 1024;
    public static final int MAX_PACKET_DATA = 1_000_000;
    public static final int MAX_SIDE = 8192;

    private static final byte[] EMPTY = new byte[0];

    public enum Kind { START, FRAME, CLOCK, STOP }

    public final BlockPos receiverPos;
    public final Kind kind;
    public final int generation;
    public final long millis;
    public final boolean flag;
    public final int width;
    public final int height;
    public final byte[] data;

    private VideoPacket(BlockPos receiverPos, Kind kind, int generation, long millis, boolean flag,
                        int width, int height, byte[] data) {
        this.receiverPos = receiverPos;
        this.kind = kind;
        this.generation = generation;
        this.millis = millis;
        this.flag = flag;
        this.width = width;
        this.height = height;
        this.data = data != null ? data : EMPTY;
    }

    public static VideoPacket start(BlockPos pos, int generation, int width, int height) {
        return new VideoPacket(pos, Kind.START, generation, 0L, false, width, height, EMPTY);
    }

    // A run of the source's own pictures: the stream's codec, bit depth and transfer ride in the data. A copy has no
    // stream and is 8-bit SDR H.264.
    public static VideoPacket start(BlockPos pos, int generation, int width, int height, VideoStream stream) {
        if (stream == null) return start(pos, generation, width, height);
        return new VideoPacket(pos, Kind.START, generation, 0L, true, width, height, stream.encode());
    }

    public VideoStream stream() {
        return kind == Kind.START ? VideoStream.decode(data) : VideoStream.H264;
    }

    // A unit sent whole has no total; a piece of one names the unit's size and its own place in it.
    public int fragmentTotal() {
        return kind == Kind.FRAME ? width : 0;
    }

    public int fragmentOffset() {
        return kind == Kind.FRAME ? height : 0;
    }

    public static List<VideoPacket> frames(BlockPos pos, int generation, long ptsMillis, boolean keyframe,
                                           byte[] data) {
        if (data.length <= MAX_PACKET_DATA) return List.of(frame(pos, generation, ptsMillis, keyframe, data));
        if (data.length > MAX_DATA) throw new IllegalArgumentException("a unit of " + data.length + " bytes");
        List<VideoPacket> pieces = new ArrayList<>((data.length + MAX_PACKET_DATA - 1) / MAX_PACKET_DATA);
        for (int at = 0; at < data.length; at += MAX_PACKET_DATA) {
            byte[] piece = Arrays.copyOfRange(data, at, Math.min(data.length, at + MAX_PACKET_DATA));
            pieces.add(new VideoPacket(pos, Kind.FRAME, generation, ptsMillis, keyframe, data.length, at, piece));
        }
        return pieces;
    }

    public static VideoPacket frame(BlockPos pos, int generation, long ptsMillis, boolean keyframe, byte[] data) {
        return new VideoPacket(pos, Kind.FRAME, generation, ptsMillis, keyframe, 0, 0, data);
    }

    public static VideoPacket clock(BlockPos pos, int generation, long millis, boolean paused) {
        return new VideoPacket(pos, Kind.CLOCK, generation, millis, paused, 0, 0, EMPTY);
    }

    public static VideoPacket stop(BlockPos pos, int generation) {
        return new VideoPacket(pos, Kind.STOP, generation, 0L, false, 0, 0, EMPTY);
    }

    public VideoPacket(FriendlyByteBuf buf) {
        this.receiverPos = buf.readBlockPos();
        this.kind = Bounded.of(buf.readByte(), Kind.class);
        this.generation = buf.readInt();
        this.millis = buf.readLong();
        this.flag = buf.readBoolean();
        this.width = buf.readInt();
        this.height = buf.readInt();
        this.data = buf.readByteArray(MAX_DATA);
        check();
    }

    private void check() {
        if (kind == Kind.START) {
            if (width < 0 || width > MAX_SIDE || height < 0 || height > MAX_SIDE) {
                throw new DecoderException("A picture of " + width + "x" + height);
            }
            try {
                VideoStream.decode(data);
            } catch (IllegalArgumentException e) {
                throw new DecoderException("A stream that cannot be read: " + e.getMessage());
            }
        } else if (kind == Kind.FRAME && width != 0) {
            if (width < 0 || width > MAX_DATA || height < 0 || (long) height + data.length > width) {
                throw new DecoderException("A piece of " + data.length + " bytes at " + height + " of a unit of "
                        + width);
            }
        }
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(receiverPos);
        buf.writeByte(kind.ordinal());
        buf.writeInt(generation);
        buf.writeLong(millis);
        buf.writeBoolean(flag);
        buf.writeInt(width);
        buf.writeInt(height);
        buf.writeByteArray(data);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
