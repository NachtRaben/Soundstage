package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.api.Entry;
import com.nachtraben.soundstage.core.RelayedArtwork;
import com.nachtraben.soundstage.core.video.MediaListing;
import com.nachtraben.soundstage.core.video.MediaNames;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

public class MediaBrowseReplyS2CPacket implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, MediaBrowseReplyS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "media_browse_reply_s2c",
                    MediaBrowseReplyS2CPacket::write, MediaBrowseReplyS2CPacket::new);

    public final BlockPos pos;
    public final List<String> names;
    public final boolean truncated;
    public final boolean folderEnabled;
    public final boolean folderUnreadable;
    public final List<Tab> libraries;

    public static final int MAX_LIBRARIES = 32;
    public static final int MAX_LIBRARY_KEY = 66;
    public static final int MAX_LIBRARY_TITLE = 64;

    // notice is what an operator is told to do about a library that needs setting up; empty otherwise.
    public record Tab(String key, String title, String icon, String description, String notice,
                      boolean searchesWholeLibrary) {
        public Tab {
            icon = icon == null ? "" : icon;
            description = description == null ? "" : description;
            notice = notice == null ? "" : notice;
        }

        public Tab(String key, String title, String icon, String description) {
            this(key, title, icon, description, "", false);
        }

        public Tab(String key, String title) {
            this(key, title, "", "", "", false);
        }
    }

    public MediaBrowseReplyS2CPacket(BlockPos pos, List<String> names, boolean truncated) {
        this(pos, names, truncated, true, List.of());
    }

    public MediaBrowseReplyS2CPacket(BlockPos pos, List<String> names, boolean truncated, boolean folderEnabled,
                                     List<Tab> libraries) {
        this(pos, names, truncated, folderEnabled, false, libraries);
    }

    public MediaBrowseReplyS2CPacket(BlockPos pos, List<String> names, boolean truncated, boolean folderEnabled,
                                     boolean folderUnreadable, List<Tab> libraries) {
        this.pos = pos;
        this.names = names == null ? List.of() : names;
        this.truncated = truncated;
        this.folderEnabled = folderEnabled;
        this.folderUnreadable = folderUnreadable;
        this.libraries = libraries == null ? List.of() : libraries;
    }

    public MediaBrowseReplyS2CPacket(FriendlyByteBuf buf) {
        this.pos = buf.readBlockPos();
        int size = Bounded.count(buf, MediaListing.MAX_ENTRIES, "media folder names");
        List<String> read = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            read.add(buf.readUtf(MediaNames.MAX_LENGTH));
        }
        this.names = read;
        this.truncated = buf.readBoolean();
        this.folderEnabled = buf.readBoolean();
        this.folderUnreadable = buf.readBoolean();
        int tabs = Bounded.count(buf, MAX_LIBRARIES, "libraries");
        List<Tab> libraries = new ArrayList<>(tabs);
        for (int i = 0; i < tabs; i++) {
            libraries.add(new Tab(buf.readUtf(MAX_LIBRARY_KEY), buf.readUtf(MAX_LIBRARY_TITLE),
                    buf.readUtf(RelayedArtwork.TOKEN_LENGTH), buf.readUtf(Entry.MAX_DESCRIPTION),
                    buf.readUtf(Entry.MAX_DESCRIPTION), buf.readBoolean()));
        }
        this.libraries = libraries;
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        int sent = Math.min(names.size(), MediaListing.MAX_ENTRIES);
        buf.writeVarInt(sent);
        for (int i = 0; i < sent; i++) {
            buf.writeUtf(names.get(i), MediaNames.MAX_LENGTH);
        }
        buf.writeBoolean(truncated);
        buf.writeBoolean(folderEnabled);
        buf.writeBoolean(folderUnreadable);
        int tabs = Math.min(libraries.size(), MAX_LIBRARIES);
        buf.writeVarInt(tabs);
        for (int i = 0; i < tabs; i++) {
            buf.writeUtf(PacketText.clip(libraries.get(i).key(), MAX_LIBRARY_KEY), MAX_LIBRARY_KEY);
            buf.writeUtf(PacketText.clip(libraries.get(i).title(), MAX_LIBRARY_TITLE), MAX_LIBRARY_TITLE);
            String icon = libraries.get(i).icon();
            buf.writeUtf(RelayedArtwork.isToken(icon) ? icon : "", RelayedArtwork.TOKEN_LENGTH);
            buf.writeUtf(PacketText.clip(libraries.get(i).description(), Entry.MAX_DESCRIPTION), Entry.MAX_DESCRIPTION);
            buf.writeUtf(PacketText.clip(libraries.get(i).notice(), Entry.MAX_DESCRIPTION), Entry.MAX_DESCRIPTION);
            buf.writeBoolean(libraries.get(i).searchesWholeLibrary());
        }
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
