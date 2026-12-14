package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.audio.media.LibraryBrowseRequests;
import com.nachtraben.soundstage.audio.media.SearchLibrary;
import com.nachtraben.soundstage.client.armaweave.browse.Browser;
import com.nachtraben.soundstage.client.armaweave.browse.MediaSource;
import com.nachtraben.soundstage.hive365.StationsLibrary;
import com.nachtraben.soundstage.core.video.MediaListing;
import com.nachtraben.soundstage.network.LibraryBrowseC2SPacket;
import com.nachtraben.soundstage.network.LibraryPageS2CPacket;
import com.nachtraben.soundstage.network.MediaBrowseReplyS2CPacket;
import com.nachtraben.soundstage.network.MediaBrowseRequestC2SPacket;
import com.nachtraben.soundstage.network.SpeakerControlC2SPacket;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

// One receiver page's Library tab, over the same packets the Browse screen sent; the reply names the libraries.
// Each page holds its own: a pop-out and the game's page for another receiver browse side by side.
public final class BrowsePage {
    private static final List<BrowsePage> OPEN = new ArrayList<>();
    // One count for every page, so an answer finds the page that asked by its number alone.
    private static int request;

    private final PageWorld game;
    private final PagePos receiver;
    private BiConsumer<Browser, Consumer<Shown>> waitingReady;
    private Folder folder;
    private Browser browser;
    private final Map<Integer, CompletableFuture<MediaSource.Page>> pages = new HashMap<>();
    // The request each library has waiting: a newer one to the same library replaces it, as the server does.
    private final Map<String, Integer> asked = new HashMap<>();
    // An answer that never comes, as for a page too far from its receiver, ends the wait with a plain line.
    static final long ANSWER_NANOS = 20_000_000_000L;
    private final Map<Integer, Long> askedAt = new HashMap<>();
    private final Map<Integer, String> silence = new HashMap<>();
    private final BrowseArt art = new BrowseArt();
    private List<?> keptFor;
    private List<?> foundFor;
    private Supplier<List<MediaSource.Entry>> found = List::of;

    private final QueuedMarks marks;
    private BrowsePage(PageWorld game, PagePos receiver, QueuedMarks marks,
                       BiConsumer<Browser, Consumer<Shown>> ready) {
        this.marks = marks;
        this.game = game;
        this.receiver = receiver;
        this.waitingReady = ready;
    }

    // Asks the server what can be browsed; ready gets the browser and a hook that binds it to the page showing it.
    public static BrowsePage load(PageWorld game, PagePos receiver, QueuedMarks marks,
                                  BiConsumer<Browser, Consumer<Shown>> ready) {
        BrowsePage page = new BrowsePage(game, receiver, marks, ready);
        OPEN.add(page);
        game.send(new MediaBrowseRequestC2SPacket(PageGame.block(receiver)));
        return page;
    }

    public static void reply(MediaBrowseReplyS2CPacket packet) {
        PagePos pos = PageGame.page(packet.pos);
        for (BrowsePage page : OPEN) {
            if (page.waitingReady != null && page.receiver.equals(pos)) {
                page.replied(packet);
                return;
            }
        }
    }

    public static void page(LibraryPageS2CPacket packet) {
        for (BrowsePage page : OPEN) {
            CompletableFuture<MediaSource.Page> future = page.pages.remove(packet.request);
            if (future != null) {
                page.answered(packet, future);
                return;
            }
        }
    }

    // The textures whose pixels arrived this tick, on every page; each page first lets go of what it no longer shows.
    static Set<String> tickArt() {
        Set<String> arrived = new LinkedHashSet<>();
        long now = System.nanoTime();
        for (BrowsePage page : OPEN) {
            page.expire(now);
            page.sweep();
            page.art.tick(arrived);
        }
        return arrived;
    }

    private void replied(MediaBrowseReplyS2CPacket packet) {
        var ready = waitingReady;
        waitingReady = null;
        List<MediaSource> sources = new ArrayList<>();
        folder = packet.folderEnabled ? new Folder(packet.names, packet.folderUnreadable) : null;
        if (folder != null) sources.add(folder);
        for (MediaBrowseReplyS2CPacket.Tab tab : packet.libraries) sources.add(new Library(tab));
        Sink sink = new Sink();
        browser = new Browser(sink, sources);
        ready.accept(browser, view -> {
            sink.view = view;
            browser.connect(view, List.of());
        });
    }

    private void answered(LibraryPageS2CPacket packet, CompletableFuture<MediaSource.Page> future) {
        if (packet.failed || packet.status != LibraryPageS2CPacket.STATUS_OK) {
            future.completeExceptionally(new IllegalStateException(packet.notice == null || packet.notice.isBlank()
                    ? game.text("gui.soundstage.page.browse.no_answer") : game.decoded(packet.notice)));
            return;
        }
        List<MediaSource.Entry> entries = new ArrayList<>();
        for (LibraryPageS2CPacket.Row row : packet.rows) {
            int seconds = row.durationMillis() <= 0 ? 0 : (int) (row.durationMillis() / 1000);
            entries.add(new MediaSource.Entry(row.id(), row.folder(), row.title(), row.subtitle(), seconds,
                    row.durationMillis() == LibraryPageS2CPacket.LIVE, art.src(row.art()), row.description()));
        }
        future.complete(new MediaSource.Page(packet.title, entries, packet.total));
    }

    void expire(long now) {
        if (askedAt.isEmpty()) return;
        for (Iterator<Map.Entry<Integer, Long>> it = askedAt.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Integer, Long> at = it.next();
            CompletableFuture<MediaSource.Page> waiting = pages.get(at.getKey());
            if (waiting == null) {
                it.remove();
                silence.remove(at.getKey());
            } else if (now - at.getValue() > ANSWER_NANOS) {
                it.remove();
                pages.remove(at.getKey());
                String line = game.text(silence.remove(at.getKey()));
                waiting.completeExceptionally(new IllegalStateException(line));
            }
        }
    }

    // The search results the receiver page shows from this session, whose pictures it keeps as the rows' are kept.
    void showing(Supplier<List<MediaSource.Entry>> found) {
        this.found = found;
    }

    // One library's page from the server, answered by request number; a newer ask of the same library replaces it.
    CompletableFuture<MediaSource.Page> ask(String key, String path, String query, int offset) {
        int id = ++request;
        CompletableFuture<MediaSource.Page> future = new CompletableFuture<>();
        Integer older = asked.put(key, id);
        if (older != null) pages.remove(older);
        pages.put(id, future);
        askedAt.put(id, System.nanoTime());
        silence.put(id, key.equals(SearchLibrary.KEY) ? "gui.soundstage.page.results.no_answer"
                : "gui.soundstage.page.browse.no_answer");
        game.send(new LibraryBrowseC2SPacket(PageGame.block(receiver), id, key, path == null ? "" : path,
                query == null ? "" : query, Math.max(0, Math.min(offset, LibraryBrowseC2SPacket.MAX_OFFSET))));
        return future;
    }

    // Pictures are let go once the rows naming them are gone; the tabs' logos stay.
    private void sweep() {
        List<?> rows = browser == null ? null : browser.getRows();
        List<MediaSource.Entry> results = found.get();
        if (rows == keptFor && results == foundFor) return;
        keptFor = rows;
        foundFor = results;
        Set<String> shown = new LinkedHashSet<>();
        if (browser != null) {
            for (Browser.Row row : browser.getRows()) if (row.getArt() != null) shown.add(row.getArt());
            for (Browser.Tab tab : browser.getTabs()) if (tab.icon() != null) shown.add(tab.icon());
        }
        for (MediaSource.Entry entry : results) if (entry.art() != null) shown.add(entry.art());
        art.keep(shown);
    }

    // The library page went away: its pictures are let go, and with no other page open the server stops its listings.
    public void release() {
        OPEN.remove(this);
        waitingReady = null;
        pages.clear();
        folder = null;
        browser = null;
        art.release();
        if (OPEN.isEmpty()) {
            game.send(new LibraryBrowseC2SPacket(PageGame.block(receiver), ++request, "", "", "", 0));
        }
    }

    public String folderProblem() {
        return onFolder() && folder.unreadable() ? game.text("gui.soundstage.browse.folder_unreadable") : "";
    }

    // Where files go, shown with an unreadable or empty Media Folder: the folder is the host's, not the player's.
    public String folderHint() {
        if (!onFolder()) return "";
        boolean nothing = folder.unreadable()
                || (browser.getRows().isEmpty() && !browser.isLoading() && browser.query.isBlank());
        return nothing ? game.text("gui.soundstage.browse.folder_where") : "";
    }

    private boolean onFolder() {
        if (folder == null || browser == null) return false;
        for (Browser.Tab tab : browser.getTabs()) {
            if (tab.active() && tab.name().equals(folder.name())) return true;
        }
        return false;
    }

    private final class Folder implements MediaSource {
        private final List<String> names;
        private final boolean unreadable;

        Folder(List<String> names, boolean unreadable) {
            this.names = names;
            this.unreadable = unreadable;
        }

        boolean unreadable() { return unreadable; }

        @Override
        public String name() { return game.text("gui.soundstage.page.browse.media_folder"); }

        // The kit's own folder, so every library chip has a picture beside its name.
        @Override
        public String icon() { return "icon:folder"; }

        @Override
        public CompletableFuture<Page> browse(String path, String query, int offset, int limit) {
            List<String> matching = MediaListing.filter(names, query == null ? "" : query);
            List<Entry> entries = new ArrayList<>();
            for (int i = offset; i < Math.min(matching.size(), offset + limit); i++) {
                String name = matching.get(i);
                entries.add(new Entry("media:" + name, false, name, "", 0, false, null, ""));
            }
            return CompletableFuture.completedFuture(new Page(name(), entries, matching.size()));
        }
    }

    private final class Library implements MediaSource {
        private final MediaBrowseReplyS2CPacket.Tab tab;
        private final PerChange<String> description = new PerChange<>(this::described);

        Library(MediaBrowseReplyS2CPacket.Tab tab) {
            this.tab = tab;
        }

        @Override
        public String name() {
            if (tab.key().equals(StationsLibrary.KEY)) return game.text("gui.soundstage.library.stations");
            return game.hasText(tab.title()) ? game.text(tab.title()) : tab.title();
        }

        @Override
        public String icon() { return art.src(tab.icon()); }

        // The tabs are read on every publish, so the words are looked up again only when the language changes.
        @Override
        public String description() {
            return description.get(tab, game.language());
        }

        // A key in the add-on's own language files, or words the server already put in the player's language.
        private String described() {
            return game.hasText(tab.description()) ? game.text(tab.description()) : tab.description();
        }

        @Override
        public String notice() { return tab.notice(); }

        @Override
        public SearchReach searchReach() {
            return tab.searchesWholeLibrary() ? SearchReach.SOURCE : SearchReach.FOLDER;
        }

        // The server answers this many rows a page, whatever is asked.
        @Override
        public int pageSize() { return LibraryBrowseRequests.PAGE_SIZE; }

        @Override
        public boolean queues(Entry entry) { return !StationsLibrary.takesOver(tab.key() + ":" + entry.id()); }

        @Override
        public CompletableFuture<Page> browse(String path, String query, int offset, int limit) {
            return ask(tab.key(), path, query, offset);
        }
    }

    private final class Sink implements Browser.Sink {
        private Shown view;
        private final QueuedMarks.Marks mine = marks.list();

        @Override
        public void menu(MediaSource source, MediaSource.Entry entry) {
            PageMenus.open(view, "entry-menu.html", new PageMenus.EntryMenu(this, source, entry));
        }

        private String identifier(MediaSource source, MediaSource.Entry entry) {
            return source instanceof Library library ? library.tab.key() + ":" + entry.id() : entry.id();
        }

        @Override
        public boolean queued(MediaSource source, MediaSource.Entry entry) {
            return mine.has(identifier(source, entry));
        }

        @Override
        public int marks() { return marks.version(); }

        private void queue(MediaSource source, MediaSource.Entry entry, int placement, long request) {
            game.send(new SpeakerControlC2SPacket(PageGame.block(receiver), SpeakerControlC2SPacket.Action.QUEUE,
                    identifier(source, entry), placement, request));
        }

        @Override
        public void enqueue(MediaSource source, MediaSource.Entry entry) {
            queue(source, entry, SpeakerControlC2SPacket.PLACE_END, marks.queued(mine, identifier(source, entry)));
        }

        @Override
        public void playNow(MediaSource source, MediaSource.Entry entry) {
            queue(source, entry, SpeakerControlC2SPacket.PLACE_NOW, 0);
        }

        @Override
        public void playNext(MediaSource source, MediaSource.Entry entry) {
            queue(source, entry, SpeakerControlC2SPacket.PLACE_NEXT, 0);
        }
    }
}
