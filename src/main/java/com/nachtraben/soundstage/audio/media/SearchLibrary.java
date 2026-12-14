package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.api.Entry;
import com.nachtraben.soundstage.api.Kind;
import com.nachtraben.soundstage.api.LibraryStatus;
import com.nachtraben.soundstage.api.Page;
import com.nachtraben.soundstage.audio.AudioManager;
import com.nachtraben.soundstage.audio.TrackScheduler;
import com.nachtraben.soundstage.core.InFlightLimit;
import com.nachtraben.soundstage.core.LoadFailureMessage;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.core.QueueAdmission;
import com.nachtraben.soundstage.core.PlaylistPolicy;
import com.nachtraben.soundstage.core.SourceKey;
import com.nachtraben.soundstage.core.TrackDuration;
import com.nachtraben.soundstage.core.TrackText;
import com.nachtraben.soundstage.network.LibraryBrowseC2SPacket;
import com.nachtraben.soundstage.network.LibraryPageS2CPacket;
import com.sedmelluq.discord.lavaplayer.player.AudioLoadResultHandler;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioPlaylist;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

// The add bar's searches and playlist links, answered as a library page for the receiver page to pick from. It is no
// tab of the Library, and a pick is queued by its own link through the ordinary queue path and its checks.
public final class SearchLibrary {
    public static final String KEY = "soundstage:search";
    public static final List<String> SEARCHES = List.of("ytsearch:", "ytmsearch:", "scsearch:");
    // A search is one fetch from a service that limits by address; two at a time is more than a person types.
    private static final InFlightLimit<UUID> LOADS = new InFlightLimit<>(2);
    // Load more pages through what was found, so a long playlist is fetched once, not once per page.
    static final long KEPT_MILLIS = 5 * 60 * 1000L;
    static final int MAX_KEPT = 1000;
    static final int KEPT_PER_PLAYER = 4;
    private static final Found FOUND = new Found();

    private SearchLibrary() {}

    // A search source's prefix with words, or a link naming a list; null for anything else.
    public static String identifier(String path, String query) {
        String words = query == null ? "" : query.strip();
        if (SEARCHES.contains(path)) return words.isEmpty() ? null : path + words;
        return path != null && words.isEmpty() && PlaylistPolicy.offersChoice(path) ? path : null;
    }

    public static void forget(UUID player) {
        FOUND.forget(player);
        LOADS.forget(player);
    }

    static void handle(ServerLevel level, ServerPlayer player, LibraryBrowseC2SPacket packet) {
        String identifier = identifier(packet.path, packet.query);
        if (identifier == null) {
            Network.sendToPlayer(player, failed(packet, PlayerText.of("chat.soundstage.refused.url")));
            return;
        }
        Asker asker = new Asker(player.getUUID(), level.dimension(), packet.pos.asLong());
        long now = System.currentTimeMillis();
        Kept kept = packet.offset > 0 ? FOUND.get(asker, identifier, now) : null;
        if (kept != null) {
            Network.sendToPlayer(player,
                    LibraryBrowseRequests.reply(packet, kept.page(packet.offset), player.getUUID(), ""));
            return;
        }
        Runnable settle = LOADS.tryAcquire(player.getUUID());
        if (settle == null) {
            Network.sendToPlayer(player, failed(packet, PlayerText.of("gui.soundstage.browse.too_many")));
            return;
        }
        CompletableFuture<Kept> found = new CompletableFuture<>();
        // One search per receiver page: another receiver's page asking does not cancel this one's answer.
        LibraryBrowseRequests.asking(player.getUUID(), KEY + "@" + asker.receiver(), found);
        // The slot is held until the fetch itself ends, even when a newer search has cancelled this one's answer.
        PlayerText refused = AudioManager.get().find(identifier, player, new AudioLoadResultHandler() {
            @Override
            public void trackLoaded(AudioTrack track) {
                settle.run();
                found.complete(Kept.of(identifier, "", List.of(track), now));
            }

            @Override
            public void playlistLoaded(AudioPlaylist playlist) {
                settle.run();
                found.complete(Kept.of(identifier, playlist.isSearchResult() ? "" : playlist.getName(),
                        playlist.getTracks(), now));
            }

            @Override
            public void noMatches() {
                settle.run();
                found.complete(Kept.of(identifier, "", List.of(), now));
            }

            @Override
            public void loadFailed(FriendlyException exception) {
                settle.run();
                found.completeExceptionally(exception);
            }
        });
        if (refused != null) {
            settle.run();
            found.completeExceptionally(new Refused(refused));
        }
        found.whenComplete((result, failure) -> {
            if (found.isCancelled()) return;
            level.getServer().execute(() -> {
                boolean online = level.getServer().getPlayerList().getPlayer(player.getUUID()) == player;
                if (failure == null && online) FOUND.put(asker, result, System.currentTimeMillis());
                Network.sendToPlayer(player, failure == null
                        ? LibraryBrowseRequests.reply(packet, result.page(packet.offset), player.getUUID(), "")
                        : failed(packet, failure instanceof Refused r ? r.text
                                : LoadFailureMessage.forPlayer(SourceKey.forUrl(identifier), failure.getMessage())));
            });
        });
    }

    // The tracks that can be listed: one whose link is too long to send back is left out, so the count is what pages.
    static List<AudioTrack> sendable(List<AudioTrack> tracks) {
        List<AudioTrack> kept = new ArrayList<>();
        for (AudioTrack track : tracks) {
            if (kept.size() == MAX_KEPT) break;
            String id = linkOf(track.getInfo());
            if (id != null) kept.add(track);
        }
        return List.copyOf(kept);
    }

    private static String linkOf(AudioTrackInfo info) {
        String id = info.uri != null && !info.uri.isBlank() ? info.uri : info.identifier;
        return id == null || id.isBlank() || id.length() > Entry.MAX_ID ? null : id;
    }

    // What was found as rows.
    static List<Entry> entries(List<AudioTrack> tracks) {
        List<Entry> entries = new ArrayList<>();
        for (AudioTrack track : sendable(tracks)) {
            AudioTrackInfo info = track.getInfo();
            entries.add(Entry.builder(linkOf(info), Kind.PLAYABLE, TrackText.title(info))
                    .subtitle(TrackText.artist(info))
                    .artwork(TrackScheduler.artworkFor(track))
                    .duration(TrackDuration.reported(info.length))
                    .live(info.isStream)
                    .build());
        }
        return List.copyOf(entries);
    }

    // What a player's last search for this receiver found, for Add all; null once it has been let go.
    public static Kept found(UUID player, ResourceKey<Level> dimension, long receiver, String identifier) {
        return FOUND.get(new Asker(player, dimension, receiver), identifier, System.currentTimeMillis());
    }

    private static LibraryPageS2CPacket failed(LibraryBrowseC2SPacket packet, PlayerText text) {
        return new LibraryPageS2CPacket(packet.pos, packet.request, true, "", 0, packet.offset, List.of(),
                LibraryPageS2CPacket.STATUS_OK, text.encode(LibraryStatus.MAX_MESSAGE));
    }

    record Asker(UUID player, ResourceKey<Level> dimension, long receiver) {}

    // One search's rows and tracks, kept for Load more and Add
    // all; a page is a slice of them, counted by sendable rows.
    public record Kept(String identifier, String title, List<Entry> entries, List<AudioTrack> tracks, long at) {
        Kept(String identifier, String title, List<Entry> entries, long at) {
            this(identifier, title, entries, List.of(), at);
        }

        static Kept of(String identifier, String title, List<AudioTrack> found, long at) {
            List<AudioTrack> tracks = SearchLibrary.sendable(found);
            return new Kept(identifier, title, SearchLibrary.entries(tracks), tracks, at);
        }

        // The found tracks Add all queues, first to last, up to what the admission lets in.
        public List<AudioTrack> toQueue(QueueAdmission admission) {
            return tracks.subList(0, Math.min(admission.accepted(), tracks.size()));
        }

        // How many of the found tracks Add all admits, given the queue's room and the per-request limit.
        public QueueAdmission admission(int queueSize, int maxQueueSize, int maxPerRequest) {
            return QueueAdmission.of(queueSize, maxQueueSize, maxPerRequest, tracks.size());
        }

        Page page(int offset) {
            int from = Math.min(Math.max(0, offset), entries.size());
            int to = Math.min(entries.size(), from + LibraryBrowseRequests.PAGE_SIZE);
            return new Page(entries.subList(from, to), entries.size(), title);
        }
    }

    // The last search of each player's receiver page, for five minutes from its fetch; a new search replaces it, and a
    // player keeps at most a few, the oldest let go first.
    static final class Found {
        private final Map<Asker, Kept> kept = new ConcurrentHashMap<>();

        Kept get(Asker asker, String identifier, long now) {
            sweep(now);
            Kept k = kept.get(asker);
            return k != null && k.identifier().equals(identifier) ? k : null;
        }

        void put(Asker asker, Kept found, long now) {
            sweep(now);
            kept.put(asker, found);
            Asker oldest = null;
            int held = 0;
            for (Map.Entry<Asker, Kept> e : kept.entrySet()) {
                if (!e.getKey().player().equals(asker.player())) continue;
                held++;
                if (oldest == null || e.getValue().at() < kept.get(oldest).at()) oldest = e.getKey();
            }
            if (held > KEPT_PER_PLAYER && oldest != null) kept.remove(oldest);
        }

        private void sweep(long now) {
            kept.values().removeIf(k -> now - k.at() > KEPT_MILLIS);
        }

        void forget(UUID player) {
            kept.keySet().removeIf(a -> a.player().equals(player));
        }
    }

    private static final class Refused extends RuntimeException {
        final PlayerText text;

        Refused(PlayerText text) {
            super(null, null, false, false);
            this.text = text;
        }
    }
}
