package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.core.settings.SettingSearch;
import dev.armadeus.armalib.ui.surface.Synced;
import dev.armadeus.armaweave.bind.UiAction;
import lombok.Getter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

// The receiver page's plain setting rows in the player's language, by group, the actions every row calls, and the one
// search over every setting the player may see.
public final class SettingsPart {
    private static final String SERVER = "server:";
    private static final int RESULT_CAP = 40;

    private record Groups(List<Row> receiver, List<Row> motion, List<Row> station, List<Row> notice,
                          List<Row> meter, List<Row> meterOffset, Map<String, Row> plain) {}

    // A server setting as search reads it; row is what server-row.html draws.
    public record ServerRow(String path, String title, String help, String group, Object row) {}

    // What the part needs of its page.
    public interface Links {
        // The server's settings, empty unless the page holds them.
        List<ServerRow> serverRows();

        String topicName(String topic);

        // Opens the topic and scrolls to the element; an empty anchor opens only the topic.
        void reveal(String topic, String anchor);

        void revealServer(String group, String anchor);

        // The query went from empty to not, or back.
        void searching(boolean on);
    }

    // Everything the search can find, folded once, until the language or the server's rows change.
    private static final class Index {
        final Object language;
        final int signature;
        final SettingSearch search;
        final Map<String, SettingRows.Entry> locals = new HashMap<>();
        final Map<String, String> serverGroups = new HashMap<>();
        // The results for the query last asked, kept so a publish does not make them again.
        final Map<String, Hit> hits = new HashMap<>();
        String asked = "";
        List<String> ids = List.of();

        Index(Object language, int signature, SettingSearch search) {
            this.language = language;
            this.signature = signature;
            this.search = search;
        }
    }

    private final List<SettingRows.Entry> entries;
    private final Function<String, String> words;
    private final Supplier<Object> language;
    private final Links links;
    private final PerChange<Groups> groups = new PerChange<>(this::build);
    private String query = "";
    private Index index;

    public SettingsPart(List<SettingRows.Entry> entries, Function<String, String> words, Supplier<Object> language,
                        Links links) {
        this.entries = entries;
        this.words = words;
        this.language = language;
        this.links = links;
    }

    private Groups build() {
        Map<String, List<Row>> by = new HashMap<>();
        Map<String, Row> plain = new HashMap<>();
        for (SettingRows.Entry e : entries) {
            List<Row> group = by.computeIfAbsent(e.group(), g -> new ArrayList<>());
            String hint = e.hintKey().isEmpty() ? "" : words.apply(e.hintKey());
            String title = words.apply(e.titleKey());
            group.add(new Row(e, title, hint, !group.isEmpty() && !e.tight()));
            plain.put(e.id(), new Row(e, title, hint, false));
        }
        return new Groups(group(by, "receiver"), group(by, "motion"), group(by, "station"), group(by, "notice"),
                group(by, "meter"), group(by, "meter_offset"), plain);
    }

    // Rows read their state live, so they are not frozen data; a publish reads the few in each group.
    private static List<Row> group(Map<String, List<Row>> by, String group) {
        return List.copyOf(by.getOrDefault(group, List.of()));
    }

    private Groups groups() { return groups.get(entries, language.get()); }

    public List<Row> getReceiver() { return groups().receiver(); }

    public List<Row> getMotion() { return groups().motion(); }

    public List<Row> getStation() { return groups().station(); }

    public List<Row> getNotice() { return groups().notice(); }

    public List<Row> getMeter() { return groups().meter(); }

    public List<Row> getMeterOffset() { return groups().meterOffset(); }

    // The query as typed; the same one in every topic.
    public String getQuery() { return query; }

    public boolean isSearching() { return !query.isBlank(); }

    @UiAction
    public void find(String text) {
        boolean was = isSearching();
        query = text == null ? "" : text;
        if (was != isSearching()) links.searching(isSearching());
    }

    // Leaving settings drops the query without telling the page, which is already changing.
    public void clearQuery() { query = ""; }

    private static int scopeOrder(SettingRows.Scope scope) { return scope == SettingRows.Scope.SHARED ? 0 : 1; }

    private Index index(List<ServerRow> servers) {
        // The server's words are translated when its rows arrive, so they change later than the language does.
        int signature = servers.size();
        for (ServerRow row : servers) {
            signature = signature * 31 + row.path().hashCode();
            signature = signature * 31 + Objects.hashCode(row.title());
            signature = signature * 31 + Objects.hashCode(row.help());
            signature = signature * 31 + Objects.hashCode(row.group());
        }
        Object lang = language.get();
        if (index != null && index.language == lang && index.signature == signature) return index;
        List<SettingSearch.Item> items = new ArrayList<>();
        Groups g = groups();
        int order = 0;
        for (SettingRows.Entry e : entries) {
            // A tight row only finishes the one above it, so it is not found on its own.
            if (e.tight()) continue;
            Row row = g.plain().get(e.id());
            String hint = e.alsoKey().isEmpty() ? row.hint : row.hint + ' ' + words.apply(e.alsoKey());
            items.add(new SettingSearch.Item(e.id(), row.getTitle(), hint, links.topicName(e.topic()),
                    scopeOrder(e.scope()), order++));
        }
        for (ServerRow row : servers) {
            items.add(new SettingSearch.Item(SERVER + row.path(), row.title(), row.help(), row.group(), 2, order++));
        }
        index = new Index(lang, signature, new SettingSearch(items, RESULT_CAP));
        for (SettingRows.Entry e : entries) index.locals.put(e.id(), e);
        for (ServerRow row : servers) index.serverGroups.put(row.path(), row.group());
        return index;
    }

    // The matches for the query, best first. Rows read their state live; only the ranking and the results wait for the
    // query or a changed index.
    public List<Hit> getHits() {
        if (!isSearching()) return List.of();
        List<ServerRow> servers = links.serverRows();
        Index ix = index(servers);
        if (!query.equals(ix.asked)) {
            ix.ids = ix.search.find(query);
            ix.asked = query;
            ix.hits.clear();
        }
        List<Hit> out = new ArrayList<>(ix.ids.size());
        for (String id : ix.ids) {
            Hit hit = id.startsWith(SERVER) ? serverHit(ix, id, servers) : localHit(ix, id);
            if (hit != null) out.add(hit);
        }
        return out;
    }

    private Hit serverHit(Index ix, String id, List<ServerRow> servers) {
        String path = id.substring(SERVER.length());
        ServerRow server = null;
        for (ServerRow row : servers) {
            if (row.path().equals(path)) {
                server = row;
                break;
            }
        }
        if (server == null) return null;
        Hit hit = ix.hits.get(id);
        if (hit == null || hit.remote.get(0) != server.row()) {
            hit = new Hit(id, server.title(), () -> "", server.group(),
                    words.apply("gui.soundstage.page.settings.tag_server"),
                    false, false, true, List.of(), List.of(server.row()));
            ix.hits.put(id, hit);
        }
        return hit;
    }

    private Hit localHit(Index ix, String id) {
        SettingRows.Entry e = ix.locals.get(id);
        if (e == null || !e.shown().getAsBoolean()) return null;
        Hit hit = ix.hits.get(id);
        if (hit == null) {
            Row row = groups().plain().get(id);
            boolean mine = e.scope() == SettingRows.Scope.PERSONAL;
            boolean custom = e.kind() == SettingRows.Kind.CUSTOM;
            hit = new Hit(id, row.getTitle(), row::getHint, links.topicName(e.topic()),
                    words.apply(mine
                            ? "gui.soundstage.page.settings.tag_you" : "gui.soundstage.page.settings.tag_everyone"),
                    mine, !mine, false, custom ? List.of() : List.of(row), List.of());
            ix.hits.put(id, hit);
        }
        return hit;
    }

    // Takes the player to the setting: the query ends, so the topic's own page shows it.
    @UiAction
    public void show(String id) {
        if (id.startsWith(SERVER)) {
            String path = id.substring(SERVER.length());
            String group = index == null ? null : index.serverGroups.get(path);
            query = "";
            // Reveal first: the page already holds the server's settings, and ending the search would drop them.
            if (group != null) links.revealServer(group, "row-" + path);
            links.searching(false);
            return;
        }
        SettingRows.Entry e = entry(id);
        if (e == null) return;
        query = "";
        links.searching(false);
        links.reveal(e.topic(), e.anchor());
    }

    private SettingRows.Entry entry(String id) {
        for (SettingRows.Entry e : entries) if (e.id().equals(id)) return e;
        return null;
    }

    @UiAction
    public void set(String id, boolean on) {
        SettingRows.Entry e = entry(id);
        if (e != null && e.kind() == SettingRows.Kind.SWITCH && e.editable().getAsBoolean()) e.set().accept(on);
    }

    // A range is held while it is dragged and changed once, on release.
    @UiAction
    public void commit(String id) {
        SettingRows.Entry e = entry(id);
        if (e != null && e.kind() == SettingRows.Kind.RANGE) e.cell().get().commit();
    }

    // One result: who the setting is for, where it lives, and the live row (a
    // switch or range), or for a setting laid by hand its words and a Show button.
    public static final class Hit {
        @Getter
        private final String id;
        @Getter
        private final String title;
        private final Supplier<String> hint;
        @Getter
        private final String place;
        @Getter
        private final String tag;
        @Getter
        private final boolean yours;
        @Getter
        private final boolean shared;
        @Getter
        private final boolean server;
        @Getter
        private final List<Row> local;
        @Getter
        private final List<Object> remote;

        Hit(String id, String title, Supplier<String> hint, String place, String tag, boolean yours, boolean shared,
            boolean server, List<Row> local, List<Object> remote) {
            this.id = id;
            this.title = title;
            this.hint = hint;
            this.place = place;
            this.tag = tag;
            this.yours = yours;
            this.shared = shared;
            this.server = server;
            this.local = local;
            this.remote = remote;
        }

        public String getHint() { return hint.get(); }

        // A setting that has its own controls in a topic: the result shows its words and takes the player there.
        public boolean isCustom() { return local.isEmpty() && remote.isEmpty(); }
    }

    // One setting as a row shows it: the words are the language's, everything else is read when shown.
    public static final class Row {
        private final SettingRows.Entry entry;
        @Getter
        private final String title;
        private final String hint;
        @Getter
        private final boolean ruled;

        Row(SettingRows.Entry entry, String title, String hint, boolean ruled) {
            this.entry = entry;
            this.title = title;
            this.hint = hint;
            this.ruled = ruled;
        }

        public String getId() { return entry.id(); }

        public String getIcon() { return entry.icon(); }

        public boolean isCustom() { return entry.kind() == SettingRows.Kind.CUSTOM; }

        public boolean isToggle() { return entry.kind() == SettingRows.Kind.SWITCH; }

        public boolean isRange() { return entry.kind() == SettingRows.Kind.RANGE; }

        public boolean isOn() { return isToggle() && entry.on().getAsBoolean(); }

        public boolean isEditable() { return entry.editable().getAsBoolean(); }

        public boolean isShown() { return entry.shown().getAsBoolean(); }

        public String getHint() { return entry.liveHint() != null ? entry.liveHint().get() : hint; }

        public Synced<Integer> getCell() { return isRange() ? entry.cell().get() : null; }

        public int getMin() { return isRange() ? entry.range().min() : 0; }

        public int getMax() { return isRange() ? entry.range().max() : 0; }

        public int getStep() { return isRange() ? entry.range().step() : 0; }

        public boolean isCentred() { return isRange() && entry.range().centred(); }

        public String getUnit() { return isRange() ? entry.range().unit() : ""; }
    }
}
