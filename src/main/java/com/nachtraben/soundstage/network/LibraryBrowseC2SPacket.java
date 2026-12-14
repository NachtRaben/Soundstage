package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.api.BrowseRequest;
import com.nachtraben.soundstage.api.Entry;
import dev.armadeus.armalib.platform.network.Payload;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public class LibraryBrowseC2SPacket implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, LibraryBrowseC2SPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "library_browse_c2s",
                    LibraryBrowseC2SPacket::write, LibraryBrowseC2SPacket::new);

    public static final int MAX_OFFSET = 100_000;

    public final BlockPos pos;
    public final int request;
    public final String library;
    public final String path;
    public final String query;
    public final int offset;

    public LibraryBrowseC2SPacket(BlockPos pos, int request, String library, String path, String query, int offset) {
        this.pos = pos;
        this.request = request;
        this.library = PacketText.clip(library, MediaBrowseReplyS2CPacket.MAX_LIBRARY_KEY);
        this.path = PacketText.clip(path, Entry.MAX_ID);
        this.query = PacketText.clip(query, BrowseRequest.MAX_QUERY);
        this.offset = Math.max(0, Math.min(offset, MAX_OFFSET));
    }

    public LibraryBrowseC2SPacket(FriendlyByteBuf buf) {
        this.pos = buf.readBlockPos();
        this.request = buf.readVarInt();
        this.library = buf.readUtf(MediaBrowseReplyS2CPacket.MAX_LIBRARY_KEY);
        this.path = buf.readUtf(Entry.MAX_ID);
        this.query = buf.readUtf(BrowseRequest.MAX_QUERY);
        this.offset = buf.readVarInt();
        if (offset < 0 || offset > MAX_OFFSET) {
            throw new DecoderException("Library request starts at " + offset + ", outside what it may");
        }
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        buf.writeVarInt(request);
        buf.writeUtf(library, MediaBrowseReplyS2CPacket.MAX_LIBRARY_KEY);
        buf.writeUtf(path, Entry.MAX_ID);
        buf.writeUtf(query, BrowseRequest.MAX_QUERY);
        buf.writeVarInt(offset);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
