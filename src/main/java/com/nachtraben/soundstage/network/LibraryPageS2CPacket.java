package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.api.BrowseRequest;
import com.nachtraben.soundstage.api.Entry;
import com.nachtraben.soundstage.api.LibraryStatus;
import com.nachtraben.soundstage.core.RelayedArtwork;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

public class LibraryPageS2CPacket implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, LibraryPageS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "library_page_s2c",
                    LibraryPageS2CPacket::write, LibraryPageS2CPacket::new);

    public static final int MAX_ENTRIES = BrowseRequest.MAX_LIMIT;
    public static final long LIVE = -2L;
    public static final int STATUS_OK = 0;
    public static final int STATUS_MISCONFIGURED = 1;
    public static final int STATUS_UNREACHABLE = 2;

    public record Row(String id, boolean folder, String title, String subtitle, long durationMillis, String art,
                      String description) {
        public Row {
            art = art == null ? "" : art;
            description = description == null ? "" : description;
        }
    }

    public final BlockPos pos;
    public final int request;
    public final boolean failed;
    public final String title;
    public final int total;
    public final int offset;
    public final List<Row> rows;
    public final int status;
    public final String notice;

    public LibraryPageS2CPacket(BlockPos pos, int request, boolean failed, String title, int total, int offset,
                                List<Row> rows) {
        this(pos, request, failed, title, total, offset, rows, STATUS_OK, "");
    }

    public LibraryPageS2CPacket(BlockPos pos, int request, boolean failed, String title, int total, int offset,
                                List<Row> rows, int status, String notice) {
        this.status = status >= STATUS_OK && status <= STATUS_UNREACHABLE ? status : STATUS_OK;
        this.notice = notice == null ? "" : notice;
        this.pos = pos;
        this.request = request;
        this.failed = failed;
        this.title = title == null ? "" : title;
        this.total = total;
        this.offset = offset;
        this.rows = rows == null ? List.of() : rows;
    }

    public LibraryPageS2CPacket(FriendlyByteBuf buf) {
        this.pos = buf.readBlockPos();
        this.request = buf.readVarInt();
        this.failed = buf.readBoolean();
        this.title = buf.readUtf(Entry.MAX_TITLE);
        this.total = buf.readInt();
        this.offset = buf.readVarInt();
        int size = Bounded.count(buf, MAX_ENTRIES, "library page entries");
        List<Row> rows = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            rows.add(new Row(buf.readUtf(Entry.MAX_ID), buf.readBoolean(), buf.readUtf(Entry.MAX_TITLE),
                    buf.readUtf(Entry.MAX_TITLE), buf.readLong(), buf.readUtf(RelayedArtwork.TOKEN_LENGTH),
                    buf.readUtf(Entry.MAX_DESCRIPTION)));
        }
        this.rows = rows;
        int state = buf.readByte();
        if (state < STATUS_OK || state > STATUS_UNREACHABLE) {
            throw new DecoderException("Library page has an unknown status " + state);
        }
        this.status = state;
        this.notice = buf.readUtf(LibraryStatus.MAX_MESSAGE);
    }

    public static int status(LibraryStatus status) {
        if (status == null) return STATUS_OK;
        return switch (status.state()) {
            case MISCONFIGURED -> STATUS_MISCONFIGURED;
            case UNREACHABLE -> STATUS_UNREACHABLE;
            default -> STATUS_OK;
        };
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        buf.writeVarInt(request);
        buf.writeBoolean(failed);
        buf.writeUtf(PacketText.clip(title, Entry.MAX_TITLE), Entry.MAX_TITLE);
        buf.writeInt(total);
        buf.writeVarInt(Math.max(0, offset));
        int sent = Math.min(rows.size(), MAX_ENTRIES);
        buf.writeVarInt(sent);
        for (int i = 0; i < sent; i++) {
            Row row = rows.get(i);
            buf.writeUtf(PacketText.clip(row.id(), Entry.MAX_ID), Entry.MAX_ID);
            buf.writeBoolean(row.folder());
            buf.writeUtf(PacketText.clip(row.title(), Entry.MAX_TITLE), Entry.MAX_TITLE);
            buf.writeUtf(PacketText.clip(row.subtitle(), Entry.MAX_TITLE), Entry.MAX_TITLE);
            buf.writeLong(row.durationMillis());
            buf.writeUtf(RelayedArtwork.isToken(row.art()) ? row.art() : "", RelayedArtwork.TOKEN_LENGTH);
            buf.writeUtf(PacketText.clip(row.description(), Entry.MAX_DESCRIPTION), Entry.MAX_DESCRIPTION);
        }
        buf.writeByte(status);
        buf.writeUtf(PacketText.clip(notice, LibraryStatus.MAX_MESSAGE), LibraryStatus.MAX_MESSAGE);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
