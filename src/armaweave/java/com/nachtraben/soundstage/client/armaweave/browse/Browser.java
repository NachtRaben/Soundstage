package com.nachtraben.soundstage.client.armaweave.browse;

import com.nachtraben.soundstage.client.armaweave.StableList;
import dev.armadeus.armaweave.bind.UiAction;
import lombok.Getter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

// Browses libraries: "/" lists them all, each opens into its folders; a search filters the folder as it's typed,
// or asks the libraries after a short pause at a library's top or across all.
public final class Browser {
    // The tab over every library; the page words it.
    public static final String ALL = "";
    // The count line's words, which the page reads in the player's language with the counts as arguments.
    public static final String LOADING = "gui.soundstage.browse.loading";
    public static final String SHOWING = "gui.soundstage.page.browse.showing";
    public static final String ONE_ITEM = "gui.soundstage.page.browse.one_item";
    public static final String ITEMS = "gui.soundstage.browse.items";
    // The engine's own words on a browser, as a translation key: "%s didn't answer: %s", the library and its reason.
    public static final String NO_ANSWER = "armaweave.browser.no_answer";

    // An entry as shown: the source it came from rides along, so "All" can mix libraries.
    public record Row(int index, MediaSource source, MediaSource.Entry entry, boolean mixed) {
        // The line under the title; in a mix of libraries it also says which one.
        public String getLine() {
            if (!mixed) return entry.subtitle();
            return entry.subtitle().isEmpty() ? source.name() : source.name() + " · " + entry.subtitle();
        }

        public String getTitle() {
            return entry.title();
        }

        public String getSubtitle() {
            return entry.subtitle();
        }

        public String getArt() {
            return entry.art();
        }

        // The library's own notice, on its row at the top of "All" only.
        public String getNotice() {
            return isLibrary() ? source.notice() : "";
        }

        // What the library holds, as its provider words it, on its row at the top of "All" only.
        public String getAbout() {
            return isLibrary() ? source.description() : "";
        }

        // A whole library, listed at the top of "All".
        public boolean isLibrary() {
            return entry.id().isEmpty();
        }

        public boolean isFolder() {
            return entry.folder();
        }

        public boolean isQueues() {
            return source.queues(entry);
        }

        public String getLength() {
            return entry.seconds() > 0 ? time(entry.seconds()) : "";
        }

        public String getSourceName() {
            return source.name();
        }

        public int getHue() {
            return Math.floorMod(entry.id().hashCode(), 360);
        }
    }

    static String time(int s) {
        if (s >= 3600) return s / 3600 + ":" + String.format(Locale.ROOT, "%02d:%02d", s / 60 % 60, s % 60);
        return s / 60 + ":" + String.format(Locale.ROOT, "%02d", s % 60);
    }

    public record Crumb(int depth, String title) {}

    public record Tab(String name, String icon, String description, boolean active, boolean all) {}

    public record Count(String key, int shown, int total) {}

    private record Level(String id, String title) {}

    // What happens to an entry the player picks.
    public interface Sink {
        void enqueue(MediaSource source, MediaSource.Entry entry);

        void playNow(MediaSource source, MediaSource.Entry entry);

        void playNext(MediaSource source, MediaSource.Entry entry);

        // A right-click on a playable entry; the host may open a menu for it.
        default void menu(MediaSource source, MediaSource.Entry entry) {
        }

        // Whether this page queued the entry, shown as a check; marks changes whenever an answer could change.
        default boolean queued(MediaSource source, MediaSource.Entry entry) {
            return false;
        }

        default int marks() {
            return 0;
        }
    }

    private final Sink sink;
    private Host view;
    private final List<MediaSource> sources = new ArrayList<>();
    public String query = "";
    // Under "All", the library being browsed; its own level heads the path, so the crumbs read All / Jellyfin / Movies.
    private MediaSource inside;
    private final List<Level> path = new ArrayList<>();
    private List<Row> rows = List.of();
    private List<Row> shownFor;
    private List<ShownRow> shown;
    private int shownMarks;
    private final StableList<Tab> tabs = new StableList<>();
    @Getter
    private int total;
    // Whether a further page may follow the rows held: a known total says so; an unknown one is assumed while pages
    // come back full.
    private boolean more;
    @Getter
    private boolean loading;
    // Why the last request failed, in the library's words, and the library that failed; both empty when none did.
    @Getter
    private String error = "";
    @Getter
    private String errorSource = "";
    public Row selected;
    // Bumped on every new request, so a slow answer to an old one is dropped.
    private int request;
    // Searching inside a folder filters that folder's own entries; deep asks the library to look beneath it too.
    public boolean deep;
    // Every entry of the folder being browsed, once fetched, so filtering it needs no request.
    private String cachedFolder;
    private List<MediaSource.Entry> cached;

    public Browser(Sink sink, List<MediaSource> own) {
        this.sink = sink;
        sources.addAll(own);
    }

    // What shows the browser: answers to its requests run on the host's own thread.
    public interface Host {
        <T> void await(CompletableFuture<T> work, BiConsumer<T, Throwable> apply);
    }

    public void connect(Host host, List<MediaSource> found) {
        this.view = host;
        sources.addAll(found);
        // A library's logo can arrive after the list of libraries was made; make it again then.
        for (MediaSource s : found) host.await(s.ready(), (v, e) -> {
            if (atAll() && query.isBlank()) load();
        });
        load();
    }

    public List<Tab> getTabs() {
        List<Tab> out = new ArrayList<>();
        // The tabs are shortcuts into one tree, lit by where the tree is now, however it got there.
        out.add(new Tab(ALL, null, "", inside == null, true));
        for (MediaSource s : sources) out.add(new Tab(s.name(), s.icon(), s.description(), s == inside, false));
        return tabs.of(out);
    }

    public List<Row> getRows() {
        return rows;
    }

    // A row as the page reads it, plain values only, so the list crosses to the page's thread as it is; index finds
    // the row.
    public record ShownRow(int index, String title, String line, String subtitle, String art, boolean library,
                           String notice, String about, boolean folder, String length, String sourceName, int hue,
                           boolean queues, MediaSource.Entry entry, boolean queued) {
        static ShownRow of(Row r, boolean queued) {
            return new ShownRow(r.index(), r.getTitle(), r.getLine(), r.getSubtitle(), r.getArt(), r.isLibrary(),
                    r.getNotice(), r.getAbout(), r.isFolder(), r.getLength(), r.getSourceName(), r.getHue(),
                    r.isQueues(),
                    r.entry(), queued);
        }
    }

    // The rows as a page reads them, made once per list: a publish then hands the page the same list.
    public List<ShownRow> getShown() {
        if (shownFor != rows || shownMarks != sink.marks()) {
            shownFor = rows;
            shownMarks = sink.marks();
            List<ShownRow> out = new ArrayList<>(rows.size());
            for (Row r : rows) out.add(ShownRow.of(r, !r.isFolder() && sink.queued(r.source(), r.entry())));
            shown = StableList.frozen(out);
        }
        return shown;
    }

    public int getSelectedIndex() {
        return selected == null ? -1 : selected.index();
    }

    // Every library first (the page names it "All"); then the library; then each folder. depth is how many path levels
    // a crumb keeps, and -1 goes back to every library.
    public List<Crumb> getCrumbs() {
        List<Crumb> out = new ArrayList<>();
        out.add(new Crumb(-1, ""));
        MediaSource s = current();
        if (s == null) return out;
        out.add(new Crumb(1, s.name()));
        for (int i = 1; i < path.size(); i++) out.add(new Crumb(i + 1, path.get(i).title()));
        return out;
    }

    // Inside a folder rather than at a library's top level, whose own level heads the path.
    public boolean isNested() {
        return path.size() > 1;
    }

    public Count getCount() {
        if (loading) return new Count(LOADING, 0, 0);
        int shown = rows.size();
        if (total > shown) return new Count(SHOWING, shown, total);
        return new Count(shown == 1 ? ONE_ITEM : ITEMS, shown, shown);
    }

    public boolean isMore() {
        return !loading && more && !atAll();
    }

    private boolean atAll() {
        return inside == null;
    }

    // The library being browsed now; null at the top of "All".
    private MediaSource current() {
        return inside;
    }

    private static boolean follows(MediaSource.Page page, int held, MediaSource s) {
        return page.total() >= 0 ? page.total() > held : page.entries().size() >= s.pageSize();
    }

    private String folderId() {
        return path.isEmpty() ? "" : path.get(path.size() - 1).id();
    }


    // Moving somewhere new drops the old rows at once, so a click before the new ones arrive can't act on them.
    private void go() {
        rows = List.of();
        total = 0;
        more = false;
        load();
    }

    private void load() {
        int id = ++request;
        loading = true;
        error = "";
        errorSource = "";
        if (atAll()) {
            if (query.isBlank()) {
                // Every library as a folder of its own, so "All" doubles as the list of libraries.
                List<Row> out = new ArrayList<>();
                for (MediaSource s : sources) {
                    MediaSource.Entry library = new MediaSource.Entry("", true, s.name(), "", 0, false, s.icon(), "");
                    out.add(new Row(out.size(), s, library, false));
                }
                finish(id, out, out.size(), false);
                return;
            }
            List<CompletableFuture<List<Row>>> parts = new ArrayList<>();
            for (MediaSource s : sources) {
                parts.add(s.browse("", query.strip(), 0, 25).handle((page, err) -> {
                    List<Row> out = new ArrayList<>();
                    if (page != null) for (MediaSource.Entry e : page.entries()) out.add(new Row(0, s, e, true));
                    return out;
                }));
            }
            CompletableFuture<List<Row>> all = CompletableFuture.allOf(parts.toArray(CompletableFuture[]::new))
                    .thenApply(v -> {
                        List<Row> merged = new ArrayList<>();
                        for (CompletableFuture<List<Row>> p : parts) {
                            for (Row r : p.join()) merged.add(new Row(merged.size(), r.source(), r.entry(), true));
                        }
                        return merged;
                    });
            await(all, (list, err) -> finish(id, list == null ? List.of() : list, list == null ? 0 : list.size(),
                    false));
            return;
        }
        MediaSource s = current();
        if (s == null) return;
        String folderKey = s.name() + "/" + folderId();
        if (!query.isBlank() && isNested() && !deep && !tooBig.contains(folderKey)) {
            String key = folderKey;
            if (key.equals(cachedFolder) && cached != null) {
                filterCached(id, s);
                return;
            }
            await(everything(s, folderId()), (all, err) -> {
                if (id != request) return;
                if (err != null) {
                    loading = false;
                    failed(s, err);
                    return;
                }
                if (all == null) {
                    tooBig.add(key);
                    load();
                    return;
                }
                cachedFolder = key;
                cached = all;
                filterCached(id, s);
            });
            return;
        }
        await(s.browse(folderId(), query.strip(), 0, s.pageSize()), (page, err) -> {
            if (id != request) return;
            if (err != null) {
                loading = false;
                rows = List.of();
                total = 0;
                more = false;
                failed(s, err);
                return;
            }
            List<Row> out = new ArrayList<>();
            for (MediaSource.Entry e : foldersFirst(page.entries())) out.add(new Row(out.size(), s, e, false));
            finish(id, out, Math.max(page.total(), out.size()), follows(page, out.size(), s));
        });
    }

    private void filterCached(int id, MediaSource s) {
        String q = query.strip().toLowerCase(Locale.ROOT);
        List<Row> out = new ArrayList<>();
        for (MediaSource.Entry e : cached) {
            if (e.title().toLowerCase(Locale.ROOT).contains(q)) out.add(new Row(out.size(), s, e, false));
        }
        finish(id, out, out.size(), false);
    }

    // A search names folders (a show, a season) and what's in them; the folders first keep the one asked for on top.
    private static List<MediaSource.Entry> foldersFirst(List<MediaSource.Entry> entries) {
        List<MediaSource.Entry> out = new ArrayList<>();
        for (MediaSource.Entry e : entries) if (e.folder()) out.add(e);
        for (MediaSource.Entry e : entries) if (!e.folder()) out.add(e);
        return out;
    }

    // Folders up to this many pages are fetched whole and filtered as typed; bigger ones are searched by their library
    // instead. The server answers a burst of eight browse requests, then four a second, so six leave room for the rest.
    static final int WHOLE_PAGES = 6;
    private final Set<String> tooBig = new HashSet<>();

    // A folder's every entry, page after page, up to a sane limit.
    private static CompletableFuture<List<MediaSource.Entry>> everything(MediaSource s, String folder) {
        return gather(s, folder, new ArrayList<>());
    }

    private static CompletableFuture<List<MediaSource.Entry>> gather(MediaSource s, String folder,
                                                                     List<MediaSource.Entry> into) {
        int whole = WHOLE_PAGES * s.pageSize();
        return s.browse(folder, "", into.size(), s.pageSize()).thenCompose(page -> {
            into.addAll(page.entries());
            boolean more = !page.entries().isEmpty() && follows(page, into.size(), s);
            if (page.total() > whole || (more && into.size() >= whole)) return CompletableFuture.completedFuture(null);
            return more ? gather(s, folder, into) : CompletableFuture.completedFuture(into);
        });
    }

    private void finish(int id, List<Row> list, int count, boolean follows) {
        if (id != request) return;
        loading = false;
        rows = list;
        total = count;
        more = follows;
        if (selected != null && !rows.contains(selected)) selected = null;
    }

    private <T> void await(CompletableFuture<T> work, BiConsumer<T, Throwable> apply) {
        if (view != null) {
            view.await(work, apply);
            return;
        }
        // Without a view a failed request still reaches its callback, as the view's own await hands it on.
        T value = null;
        Throwable err = null;
        try {
            value = work.join();
        } catch (CompletionException e) {
            err = e.getCause() == null ? e : e.getCause();
        } catch (CancellationException e) {
            err = e;
        }
        apply.accept(value, err);
    }

    private void failed(MediaSource s, Throwable err) {
        errorSource = s.name();
        error = rootMessage(err);
    }

    private static String rootMessage(Throwable t) {
        while (t.getCause() != null) t = t.getCause();
        return t.getMessage() == null || t.getMessage().isBlank() ? t.getClass().getSimpleName() : t.getMessage();
    }


    @UiAction
    public void tab(String name) {
        inside = null;
        for (MediaSource s : sources) if (s.name().equals(name)) inside = s;
        query = "";
        path.clear();
        if (inside != null) path.add(new Level("", inside.name()));
        selected = null;
        go();
    }

    // Runs on Enter, so a remote library isn't asked on every key.
    @UiAction
    public void search(String text) {
        query = text == null ? "" : text;
        selected = null;
        load();
    }

    @UiAction
    public void submit() {
        search(query);
    }

    // Searches as it's typed: at once when it only filters a folder already fetched, after a short pause when it
    // has to ask a library.
    @UiAction
    public void typed(String text) {
        query = text == null ? "" : text;
        selected = null;
        MediaSource s = current();
        boolean local = s != null && isNested() && !deep && (s.name() + "/" + folderId()).equals(cachedFolder);
        if (local || query.isBlank()) {
            load();
            return;
        }
        int id = ++request;
        CompletableFuture<Void> pause = CompletableFuture.runAsync(() -> { },
                CompletableFuture.delayedExecutor(300, TimeUnit.MILLISECONDS));
        await(pause, (v, e) -> {
            if (id == request) load();
        });
    }

    @UiAction
    public void deep(boolean on) {
        deep = on;
        if (!query.isBlank()) load();
    }

    // Only where the source can keep a search inside the open folder; elsewhere the box would promise a scope the
    // source can't keep.
    public boolean isDeepOffered() {
        MediaSource s = current();
        return isNested() && !query.isBlank() && s != null && s.searchReach() == MediaSource.SearchReach.FOLDER;
    }

    public String getSourceName() {
        MediaSource s = current();
        return s == null ? "" : s.name();
    }

    // True when the results come from a search of the whole source rather than the open folder: a folder too big to
    // filter here, in a source whose search ignores the folder.
    public boolean isSearchingWholeSource() {
        MediaSource s = current();
        return s != null && isNested() && !query.isBlank() && s.searchReach() == MediaSource.SearchReach.SOURCE
                && tooBig.contains(s.name() + "/" + folderId());
    }

    @UiAction
    public void clearSearch() {
        search("");
    }

    @UiAction
    public void open(int index) {
        if (index < 0 || index >= rows.size()) return;
        Row r = rows.get(index);
        if (!r.isFolder()) {
            selected = r;
            return;
        }
        if (atAll()) {
            // Into a library without leaving "All"; a folder found by a search opens beneath its library.
            inside = r.source();
            path.clear();
            path.add(new Level("", inside.name()));
            if (!r.entry().id().isEmpty()) path.add(new Level(r.entry().id(), r.getTitle()));
        } else {
            path.add(new Level(r.entry().id(), r.getTitle()));
        }
        query = "";
        selected = null;
        go();
    }

    @UiAction
    public void crumb(int depth) {
        if (depth < 0) {
            tab(ALL);
            return;
        }
        if (depth == path.size()) return;
        while (path.size() > depth) path.remove(path.size() - 1);
        if (path.isEmpty()) inside = null;
        query = "";
        selected = null;
        go();
    }

    @UiAction
    public void back() {
        if (isNested()) crumb(path.size() - 1);
        else if (current() != null) crumb(-1);
    }

    @UiAction
    public void more() {
        MediaSource s = current();
        if (s == null) return;
        int id = ++request;
        loading = true;
        String at = folderId();
        List<Row> before = rows;
        await(s.browse(at, query.strip(), before.size(), s.pageSize()), (page, err) -> {
            if (id != request) return;
            loading = false;
            if (err != null) {
                failed(s, err);
                return;
            }
            List<Row> out = new ArrayList<>(before);
            for (MediaSource.Entry e : page.entries()) out.add(new Row(out.size(), s, e, false));
            rows = out;
            total = Math.max(page.total(), out.size());
            more = !page.entries().isEmpty() && follows(page, out.size(), s);
        });
    }

    // A source that does not queue, such as a station, plays whatever way it is picked.
    private void add(Row r) {
        if (r.isQueues()) sink.enqueue(r.source(), r.entry());
        else sink.playNow(r.source(), r.entry());
    }

    @UiAction
    public void enqueue(int index) {
        if (index < 0 || index >= rows.size() || rows.get(index).isFolder()) return;
        add(rows.get(index));
    }

    @UiAction
    public void playAt(int index) {
        if (index < 0 || index >= rows.size() || rows.get(index).isFolder()) return;
        Row r = rows.get(index);
        sink.playNow(r.source(), r.entry());
    }

    // A double-click plays a track and opens a folder, as in any player.
    @UiAction
    public void activate(int index) {
        if (index < 0 || index >= rows.size()) return;
        if (rows.get(index).isFolder()) open(index);
        else playAt(index);
    }

    @UiAction
    public void playNow() {
        if (selected != null) sink.playNow(selected.source(), selected.entry());
    }

    @UiAction
    public void playNext() {
        if (selected != null && selected.isQueues()) sink.playNext(selected.source(), selected.entry());
    }

    @UiAction
    public void addSelected() {
        if (selected != null) add(selected);
    }

    @UiAction
    public void menu(int index) {
        if (index < 0 || index >= rows.size() || rows.get(index).isFolder()) return;
        selected = rows.get(index);
        if (selected.isQueues()) sink.menu(selected.source(), selected.entry());
    }
}
