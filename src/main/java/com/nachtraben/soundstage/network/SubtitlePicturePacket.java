package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.video.PictureWire;
import com.nachtraben.soundstage.core.video.SubtitlePicture;
import dev.armadeus.armalib.platform.network.Payload;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

// One picture subtitle for one viewer: its own payload, so a text packet's many small cues keep their own bounds.
public class SubtitlePicturePacket implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, SubtitlePicturePacket> PAYLOAD = Payload.of(SoundstageInit.MODID,
            "subtitle_picture", SubtitlePicturePacket::write, SubtitlePicturePacket::new);

    public final BlockPos receiverPos;
    public final int generation;
    public final PictureWire wire;

    public SubtitlePicturePacket(BlockPos receiverPos, int generation, PictureWire wire) {
        this.receiverPos = receiverPos;
        this.generation = generation;
        this.wire = wire;
    }

    public SubtitlePicturePacket(FriendlyByteBuf buf) {
        this.receiverPos = buf.readBlockPos();
        this.generation = buf.readInt();
        long start = buf.readVarLong();
        long length = buf.readVarLong();
        boolean fade = buf.readBoolean();
        long pixelsFrom = fade ? buf.readVarLong() : SubtitlePicture.OWN_PIXELS;
        int canvasWidth = buf.readVarInt();
        int canvasHeight = buf.readVarInt();
        int parts = buf.readUnsignedByte();
        String problem = PictureWire.problem(canvasWidth, canvasHeight, parts, 1, 0);
        if (problem == null && (start < 0 || length < 1 || pixelsFrom < SubtitlePicture.OWN_PIXELS)) problem = "times";
        if (problem != null) throw new DecoderException("SubtitlePicturePacket carries " + problem);
        int[] boxes = new int[parts * 4];
        for (int part = 0; part < parts; part++) {
            for (int i = 0; i < 4; i++) boxes[part * 4 + i] = buf.readVarInt();
            problem = PictureWire.boxProblem(canvasWidth, canvasHeight, boxes[part * 4], boxes[part * 4 + 1],
                    boxes[part * 4 + 2], boxes[part * 4 + 3]);
            if (problem != null) throw new DecoderException("SubtitlePicturePacket carries " + problem);
        }
        problem = PictureWire.atlasProblem(boxes);
        int colours = buf.readVarInt();
        if (problem == null) problem = PictureWire.problem(canvasWidth, canvasHeight, parts, colours, 0);
        if (problem == null && colours * 4L > buf.readableBytes()) problem = "a palette longer than the packet";
        if (problem != null) throw new DecoderException("SubtitlePicturePacket carries " + problem);
        int[] palette = new int[colours];
        for (int i = 0; i < colours; i++) palette[i] = buf.readInt();
        int dataLength = buf.readVarInt();
        problem = PictureWire.problem(canvasWidth, canvasHeight, parts, colours, dataLength);
        if (problem == null && dataLength > buf.readableBytes()) problem = "pixels longer than the packet";
        if (problem != null) throw new DecoderException("SubtitlePicturePacket carries " + problem);
        byte[] deflated = new byte[dataLength];
        buf.readBytes(deflated);
        try {
            this.wire = new PictureWire(start, start + length, canvasWidth, canvasHeight, boxes, palette, pixelsFrom,
                    deflated);
        } catch (IllegalArgumentException e) {
            throw new DecoderException("SubtitlePicturePacket carries " + e.getMessage());
        }
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(receiverPos);
        buf.writeInt(generation);
        buf.writeVarLong(wire.startMs());
        buf.writeVarLong(wire.endMs() - wire.startMs());
        buf.writeBoolean(wire.paletteOnly());
        if (wire.paletteOnly()) buf.writeVarLong(wire.pixelsFrom());
        buf.writeVarInt(wire.canvasWidth());
        buf.writeVarInt(wire.canvasHeight());
        buf.writeByte(wire.parts());
        for (int value : wire.boxes()) buf.writeVarInt(value);
        buf.writeVarInt(wire.palette().length);
        for (int argb : wire.palette()) buf.writeInt(argb);
        buf.writeVarInt(wire.deflated().length);
        buf.writeBytes(wire.deflated());
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
