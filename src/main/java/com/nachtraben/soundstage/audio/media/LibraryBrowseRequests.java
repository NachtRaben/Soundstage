package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.core.LogText;
import com.nachtraben.soundstage.addon.Addons;
import com.nachtraben.soundstage.addon.Requesters;
import com.nachtraben.soundstage.hive365.StationsLibrary;
import com.nachtraben.soundstage.core.hive365.FeaturedStations;
import com.nachtraben.soundstage.api.BrowseRequest;
import com.nachtraben.soundstage.api.Entry;
import com.nachtraben.soundstage.api.Kind;
import com.nachtraben.soundstage.api.LibraryProvider;
import com.nachtraben.soundstage.api.LibraryStatus;
import com.nachtraben.soundstage.api.Page;
import com.nachtraben.soundstage.api.Requester;
import com.nachtraben.soundstage.network.LibraryBrowseC2SPacket;
import com.nachtraben.soundstage.network.LibraryPageS2CPacket;
import com.nachtraben.soundstage.network.MediaBrowseReplyS2CPacket;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

public final class LibraryBrowseRequests {

    public static final int PAGE_SIZE = 50;

    private record Asking(UUID player, String library) {}

    private static final Map<Asking, CompletableFuture<?>> ASKING = new ConcurrentHashMap<>();

    private LibraryBrowseRequests() {}

    public static List<MediaBrowseReplyS2CPacket.Tab> tabs(Requester viewer) {
        UUID player = viewer.player();
        List<MediaBrowseReplyS2CPacket.Tab> tabs = new ArrayList<>();
        tabs.add(new MediaBrowseReplyS2CPacket.Tab(StationsLibrary.KEY, StationsLibrary.TITLE,
                ArtworkRelay.offer(player, FeaturedStations.HIVE365.autoDjArt(), ""), ""));
        for (Addons.Library library : Addons.enabledLibraries(viewer)) {
            LibraryProvider provider = library.provider();
            String title = ask(() -> provider.title(viewer));
            String icon = ask(provider::iconUrl);
            String description = ask(() -> provider.description(viewer));
            String icons = icon.isBlank() ? "" : ArtworkRelay.offer(player, icon, trustedHost(library),
                    artworkFetch(library, icon));
            tabs.add(new MediaBrowseReplyS2CPacket.Tab(library.key(),
                    title.isBlank() ? library.key() : title.strip(), icons, description(description),
                    notice(Addons.status(library, viewer), viewer.operator()), searchesWholeLibrary(library)));
        }
        return tabs;
    }

    private static String ask(Supplier<String> question) {
        try {
            String answer = question.get();
            return answer == null ? "" : answer;
        } catch (Throwable t) {
            return "";
        }
    }

    private static boolean searchesWholeLibrary(Addons.Library library) {
        try {
            return library.provider().searchesWholeLibrary();
        } catch (Throwable t) {
            return false;
        }
    }

    static String trustedHost(Addons.Library library) {
        return ask(library.provider()::ownerConfiguredHost);
    }

    static AddonFetch artworkFetch(Addons.Library library, String url) {
        try {
            return new AddonFetch(library.provider().artworkHeaders(url), library.provider().artworkBody(url));
        } catch (Throwable t) {
            return AddonFetch.NONE;
        }
    }

    static String notice(LibraryStatus status, boolean operator) {
        if (status.ok() || !operator) return "";
        String line = LogText.withoutUrls(status.message()).strip().replace('\r', ' ').replace('\n', ' ');
        return line.length() > LibraryStatus.MAX_MESSAGE ? line.substring(0, LibraryStatus.MAX_MESSAGE) : line;
    }

    static String description(String value) {
        if (value == null || value.isBlank()) return "";
        String stripped = value.strip().replace('\r', ' ');
        return stripped.length() > Entry.MAX_DESCRIPTION ? stripped.substring(0, Entry.MAX_DESCRIPTION) : stripped;
    }

    public static void forget(UUID player) {
        cancel(player);
        SearchLibrary.forget(player);
    }

    public static void cancel(UUID player) {
        ASKING.entrySet().removeIf(entry -> {
            if (!entry.getKey().player().equals(player)) return false;
            entry.getValue().cancel(true);
            return true;
        });
    }

    // Each library answers on its own: a newer request cancels only the older one to the same library, so a search
    // sent to every library hears from all of them.
    static void asking(UUID player, String library, CompletableFuture<?> call) {
        Asking key = new Asking(player, library);
        CompletableFuture<?> previous = ASKING.put(key, call);
        if (previous != null && previous != call) previous.cancel(true);
        call.whenComplete((value, failure) -> ASKING.remove(key, call));
    }

    public static void handle(ServerLevel level, ServerPlayer player, LibraryBrowseC2SPacket packet) {
        if (packet.library.isEmpty()) {
            cancel(player.getUUID());
            return;
        }
        if (packet.library.equals(SearchLibrary.KEY)) {
            SearchLibrary.handle(level, player, packet);
            return;
        }
        if (packet.library.equals(StationsLibrary.KEY)) {
            Network.sendToPlayer(player, reply(packet, StationsLibrary.page(packet.query), player.getUUID(), ""));
            return;
        }
        Requester requester = Requesters.of(player);
        Addons.Library library = Addons.library(packet.library, requester);
        if (library == null) {
            Network.sendToPlayer(player, new LibraryPageS2CPacket(packet.pos, packet.request, true, "", 0,
                    packet.offset, List.of()));
            return;
        }
        BrowseRequest request = new BrowseRequest(packet.path, packet.query.strip(), packet.offset, PAGE_SIZE,
                requester);
        CompletableFuture<Page> call = Addons.call(library.addonId(), "library",
                () -> library.provider().browse(request));
        asking(player.getUUID(), packet.library, call);
        call.thenAccept(page -> level.getServer().execute(() -> Network.sendToPlayer(player,
                reply(packet, page, library, requester))));
    }

    static LibraryPageS2CPacket reply(LibraryBrowseC2SPacket packet, Page page, Addons.Library library,
                                      Requester viewer) {
        LibraryPageS2CPacket reply = reply(packet, page, viewer.player(), trustedHost(library),
                url -> artworkFetch(library, url));
        if (!reply.failed && !reply.rows.isEmpty()) return reply;
        LibraryStatus status = Addons.status(library, viewer);
        if (status.ok()) return reply;
        return new LibraryPageS2CPacket(reply.pos, reply.request, reply.failed, reply.title, reply.total, reply.offset,
                reply.rows, LibraryPageS2CPacket.status(status), notice(status, viewer.operator()));
    }

    static LibraryPageS2CPacket reply(LibraryBrowseC2SPacket packet, Page page, UUID player, String trustedHost) {
        return reply(packet, page, player, trustedHost, url -> AddonFetch.NONE);
    }

    static LibraryPageS2CPacket reply(LibraryBrowseC2SPacket packet, Page page, UUID player, String trustedHost,
                                      Function<String, AddonFetch> fetches) {
        if (page == null) {
            return new LibraryPageS2CPacket(packet.pos, packet.request, true, "", 0, packet.offset, List.of());
        }
        List<LibraryPageS2CPacket.Row> rows = new ArrayList<>();
        List<Entry> entries = page.entries() == null ? List.of() : page.entries();
        for (Entry entry : entries) {
            if (rows.size() >= Math.min(PAGE_SIZE, LibraryPageS2CPacket.MAX_ENTRIES)) break;
            if (entry == null || entry.id() == null || entry.id().isEmpty() || entry.id().length() > Entry.MAX_ID
                    || entry.kind() == null) {
                continue;
            }
            String art = entry.artworkUrl() == null || entry.artworkUrl().isBlank() ? ""
                    : ArtworkRelay.offer(player, entry.artworkUrl(), trustedHost, fetches.apply(entry.artworkUrl()));
            long duration = entry.live() ? LibraryPageS2CPacket.LIVE : Math.max(Entry.UNKNOWN_DURATION,
                    entry.durationMillis());
            rows.add(new LibraryPageS2CPacket.Row(entry.id(), entry.kind() == Kind.FOLDER,
                    text(entry.title(), entry.id()), text(entry.subtitle(), ""), duration, art,
                    description(entry.description())));
        }
        int total = page.total() < 0 ? Page.UNKNOWN_TOTAL : page.total();
        return new LibraryPageS2CPacket(packet.pos, packet.request, false, text(page.title(), ""), total,
                packet.offset, rows);
    }

    private static String text(String value, String fallback) {
        if (value == null || value.isBlank()) return fallback;
        String stripped = value.strip().replace('\n', ' ').replace('\r', ' ');
        return stripped.length() > Entry.MAX_TITLE ? stripped.substring(0, Entry.MAX_TITLE) : stripped;
    }
}
