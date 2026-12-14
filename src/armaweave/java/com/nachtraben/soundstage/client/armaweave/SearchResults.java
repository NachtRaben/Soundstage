package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.api.Entry;
import com.nachtraben.soundstage.audio.media.LibraryBrowseRequests;
import com.nachtraben.soundstage.audio.media.SearchLibrary;
import com.nachtraben.soundstage.client.armaweave.browse.Browser;
import com.nachtraben.soundstage.client.armaweave.browse.MediaSource;
import com.nachtraben.soundstage.network.SpeakerControlC2SPacket;
import dev.armadeus.armaweave.bind.UiAction;
import dev.armadeus.armaweave.bind.UiWritable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

// A search's matches or a playlist's tracks in a dialog over the receiver page, as a Browser over one source; it stays
// open while tracks are queued, so several can be picked, and closes after Play now.
public final class SearchResults implements Browser.Sink {
    private final PageWorld game;
    private final PagePos receiver;
    private final Consumer<Object> send;
    private final BooleanSupplier mayEdit;
    private final Supplier<BrowsePage> session;
    private final Supplier<PageHost> host;
    private Shown shown;
    private Browser list;
    private List<Browser.Row> rowsFor;
    private List<MediaSource.Entry> entriesFor = List.of();
    private String path = "";
    private String words = "";
    private String heading = "";
    // What this dialog queued, shown as checks: the ids added one by one, and whether Add all went through.
    private final QueuedMarks marks;
    private final QueuedMarks.Marks mine;
    private String sourceLabel = "";
    private String draft = "";
    private List<Browser.ShownRow> marksFor;
    private int marksBuilt = -1;
    private List<ResultRow> rows = List.of();

    // One row as the page draws it, with whether this dialog queued it.
    public record ResultRow(int index, String title, String subtitle, String art, String length,
                            MediaSource.Entry entry, boolean queued) {}

    SearchResults(PageWorld game, PagePos receiver, Consumer<Object> send, BooleanSupplier mayEdit,
                  Supplier<BrowsePage> session, Supplier<PageHost> host, QueuedMarks marks) {
        this.marks = marks;
        this.mine = marks.list();
        this.game = game;
        this.receiver = receiver;
        this.send = send;
        this.mayEdit = mayEdit;
        this.session = session;
        this.host = host;
    }

    // The search prefix a text the add bar sends starts with, the text itself for a playlist link, or null when the
    // text is queued as it is; one answer for both the Add button's label and what Add does.
    static String listed(String sent) {
        for (String search : SearchLibrary.SEARCHES) {
            if (!sent.startsWith(search)) continue;
            return SearchLibrary.identifier(search, sent.substring(search.length())) != null ? search : null;
        }
        return sent.length() <= Entry.MAX_ID && SearchLibrary.identifier(sent, "") != null ? sent : null;
    }

    // Opens the dialog for text the add bar would send, when it is a search or a playlist link (at, from listed); false
    // to queue it as is.
    boolean find(String sent, String at, String sourceLabel) {
        if (at == null) return false;
        if (shown != null) host.get().leave(null);
        clearMarks();
        path = at;
        this.sourceLabel = sourceLabel;
        words = at.equals(sent) ? "" : sent.substring(at.length()).strip();
        heading = words.isEmpty() ? game.text("gui.soundstage.page.results.playlist")
                : game.text("gui.soundstage.page.results.search", sourceLabel, words);
        draft = words;
        Found source = new Found(path, words);
        list = new Browser(this, List.of(source));
        list.connect(answers, List.of());
        list.tab(source.name());
        shown = PageHost.present(host.get(), heading, "search.html", this, this::closed);
        return true;
    }

    // The dialog closed itself (its close button, Escape, a click outside) or was left.
    private void closed() {
        shown = null;
        clearMarks();
    }

    private void clearMarks() {
        marks.clear(mine);
    }

    // The dialog's own thread while it shows; otherwise wherever the answer arrives.
    private final Browser.Host answers = new Browser.Host() {
        @Override
        public <T> void await(CompletableFuture<T> work, BiConsumer<T, Throwable> apply) {
            if (shown != null) {
                shown.await(work, apply);
                return;
            }
            work.whenComplete((value, error) -> apply.accept(value,
                    error instanceof CompletionException c && c.getCause() != null ? c.getCause() : error));
        }
    };

    public boolean isOpen() { return shown != null; }
    public Browser getList() { return list; }
    public String getHeading() { return heading; }
    public boolean isPlaylist() { return list != null && words.isEmpty(); }
    public String getDraft() { return draft; }
    @UiWritable
    public void setDraft(String draft) { this.draft = draft; }

    // A new search over the same source, in the same dialog and through the add bar's own request path.
    @UiAction
    public void searchAgain() {
        String again = draft.strip();
        if (isPlaylist() || again.isEmpty() || !mayEdit.getAsBoolean()) return;
        String sent = path + again;
        find(sent, listed(sent), sourceLabel);
    }

    public boolean isAllAdded() { return mine.all(); }

    // A search counts results where a playlist keeps the browser's own words for its items.
    public Browser.Count getCount() {
        Browser.Count count = list.getCount();
        if (isPlaylist() || !Browser.ITEMS.equals(count.key()) && !Browser.ONE_ITEM.equals(count.key())) return count;
        return new Browser.Count(count.shown() == 1 ? "gui.soundstage.page.results.count_one"
                : "gui.soundstage.page.results.count_many", count.shown(), count.shown());
    }

    public String getAddedText() { return game.text("gui.soundstage.page.results.added_all", list.getCount().total()); }

    // The rows with their checks, rebuilt only when the list or a mark changes.
    public List<ResultRow> getRows() {
        List<Browser.ShownRow> from = list.getShown();
        if (marksFor != from || marksBuilt != marks.version()) {
            marksFor = from;
            marksBuilt = marks.version();
            List<ResultRow> out = new ArrayList<>(from.size());
            for (Browser.ShownRow r : from) {
                out.add(new ResultRow(r.index(), r.title(), r.subtitle(), r.art(), r.length(), r.entry(),
                        mine.has(r.entry().id())));
            }
            rows = StableList.frozen(out);
        }
        return rows;
    }

    public boolean isEditable() { return mayEdit.getAsBoolean(); }

    public boolean isEmpty() {
        return list != null && !list.isLoading() && list.getError().isEmpty() && list.getRows().isEmpty();
    }

    public String getEmptyText() {
        return game.text(isPlaylist() ? "gui.soundstage.page.results.empty_playlist"
                : "gui.soundstage.page.results.nothing");
    }

    // The rows whose pictures the session keeps while they show.
    List<MediaSource.Entry> entries() {
        if (list == null || shown == null) return List.of();
        if (rowsFor != list.getRows()) {
            rowsFor = list.getRows();
            List<MediaSource.Entry> out = new ArrayList<>(rowsFor.size());
            for (Browser.Row row : rowsFor) out.add(row.entry());
            entriesFor = out;
        }
        return entriesFor;
    }

    @UiAction
    public void close() {
        if (shown != null) host.get().leave(null);
        shown = null;
    }

    @UiAction
    public void addAll() {
        if (mine.all() || !mayEdit.getAsBoolean()) return;
        long request = marks.queuedAll(mine);
        if (isPlaylist()) {
            place(path, SpeakerControlC2SPacket.PLACE_END, request);
        } else {
            // The server queues what it kept for this search, so no second fetch and the same order as listed.
            send.accept(new SpeakerControlC2SPacket(PageGame.block(receiver),
                    SpeakerControlC2SPacket.Action.QUEUE_FOUND, SearchLibrary.identifier(path, words), 0, request));
        }
    }

    @Override
    public void menu(MediaSource source, MediaSource.Entry entry) {
        if (shown != null && mayEdit.getAsBoolean()) {
            PageMenus.open(shown, "entry-menu.html", new PageMenus.EntryMenu(this, source, entry));
        }
    }

    @Override
    public void enqueue(MediaSource source, MediaSource.Entry entry) {
        if (!mayEdit.getAsBoolean()) return;
        place(entry.id(), SpeakerControlC2SPacket.PLACE_END, marks.queued(mine, entry.id()));
    }

    // The server answered: its line shows over this dialog, and a check it refused is already taken back.
    void answered() {
        if (shown != null) shown.refresh();
    }

    @Override
    public void playNow(MediaSource source, MediaSource.Entry entry) {
        if (!mayEdit.getAsBoolean()) return;
        place(entry.id(), SpeakerControlC2SPacket.PLACE_NOW, 0);
        close();
    }

    @Override
    public void playNext(MediaSource source, MediaSource.Entry entry) {
        place(entry.id(), SpeakerControlC2SPacket.PLACE_NEXT, 0);
    }

    // request numbers an add whose check the server's answer settles, or is 0.
    private void place(String identifier, int placement, long request) {
        if (!mayEdit.getAsBoolean()) return;
        send.accept(new SpeakerControlC2SPacket(PageGame.block(receiver), SpeakerControlC2SPacket.Action.QUEUE,
                identifier, placement, request));
    }

    // The one search the list shows, asked of the server's search library through the receiver page's session.
    private final class Found implements MediaSource {
        private final String at;
        private final String query;

        Found(String at, String query) {
            this.at = at;
            this.query = query;
        }

        @Override
        public String name() { return heading; }

        @Override
        public int pageSize() { return LibraryBrowseRequests.PAGE_SIZE; }

        @Override
        public CompletableFuture<Page> browse(String folder, String typed, int offset, int limit) {
            return session.get().ask(SearchLibrary.KEY, at, query, offset).thenApply(page -> {
                if (isPlaylist() && !page.title().isBlank()) heading = page.title();
                return page;
            });
        }
    }
}
