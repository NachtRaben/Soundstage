package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.block.SpeakerEndpoint;
import com.nachtraben.soundstage.core.dsp.SpeakerCrossovers;
import com.nachtraben.soundstage.core.view.ReceiverView;
import com.nachtraben.soundstage.network.SpeakerControlC2SPacket;
import dev.armadeus.armaweave.Font;
import dev.armadeus.armaweave.bind.UiAction;
import com.nachtraben.soundstage.client.armaweave.map.NodeMap;
import lombok.Getter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

// The receiver's Speakers tab: its linked speakers on a map and in a narrow list that share one selection, each
// opening its settings in a window, and where the bass goes.
public final class SpeakersPart {
    private static final long HELD_NANOS = 4_000_000_000L;
    private static final double NODE_WIDTH = 14, NODE_TOP = 7;
    private final PagePos pos;
    private final Supplier<ReceiverView> server;
    private final Consumer<Object> send;
    private final BooleanSupplier editable;
    @Getter
    private final NodeMap map;
    private final MapView.Kept view;
    private final PerChange<Built> built = new PerChange<>(this::build);
    private final PerChange<List<Row>> rows = new PerChange<>(this::rows);
    // A pressed crossover is shown until the server agrees, or for four seconds if it never does (a refusal).
    private Integer crossoverSent;
    private long crossoverSentAt;
    // A speaker's own window opens only for one this game has loaded; otherwise the page says so for a few seconds.
    private long refusedAt;
    private PageHost host = PageHost.GAME;

    // A speaker the server has not read yet has only its place and distance: no name or channel.
    public record Speaker(String id, String name, String channel, boolean loaded, int dx, int dz, int y, String where,
                          String line) {
    }

    // One line of the list: the speaker's name, its channel and distance, and whether it is chosen.
    public record Row(String id, String name, String line, boolean loaded, boolean selected) {
    }

    // What an Edit opens, from the speakers asked for and whether this game has each one's block loaded: one speaker's
    // own window, or the several-speakers one, and how many asked for were too far away for this game to hold.
    public record Edit(List<String> open, int leftOut) {
        public static Edit of(Collection<String> asked, Predicate<String> here) {
            List<String> open = new ArrayList<>();
            for (String id : asked) if (here.test(id)) open.add(id);
            return new Edit(List.copyOf(open), asked.size() - open.size());
        }

        public boolean refused() { return leftOut > 0; }
    }

    // How the windows open, so a test can watch what an Edit opens.
    interface Windows {
        void speaker(PageHost host, SpeakerSettingsModel model);

        void several(PageHost host, SeveralSpeakersModel model);
    }

    private static final Windows SCREENS = new Windows() {
        @Override
        public void speaker(PageHost host, SpeakerSettingsModel model) { ArmaWeaveScreens.openSpeaker(host, model); }

        @Override
        public void several(PageHost host, SeveralSpeakersModel model) { ArmaWeaveScreens.openSeveral(host, model); }
    };

    private record Built(List<Speaker> list, List<NodeMap.Node> nodes, Map<String, PagePos> places, int unloaded,
                         boolean sub) {
    }

    private final PageWorld game;
    private final Windows windows;

    SpeakersPart(PageWorld game, PagePos pos, Supplier<ReceiverView> server, Consumer<Object> send,
                 BooleanSupplier editable) {
        this(game, pos, server, send, editable, SCREENS);
    }

    SpeakersPart(PageWorld game, PagePos pos, Supplier<ReceiverView> server, Consumer<Object> send,
                 BooleanSupplier editable, Windows windows) {
        this.windows = windows;
        this.game = game;
        this.pos = pos;
        this.server = server;
        this.send = send;
        this.editable = editable;
        this.map = map(game, this::nodes);
        this.view = new MapView.Kept(map, NODE_WIDTH, NODE_TOP);
    }

    static NodeMap map(PageWorld game, Supplier<List<NodeMap.Node>> nodes) {
        NodeMap map = new NodeMap(nodes, NODE_WIDTH, NODE_TOP);
        // The page draws these labels in 7 units of Noto Sans on an 8 unit line (receiver.css, .puck-name).
        map.labelFont = Font.of("Noto Sans", 7f, false, false);
        map.labelHeight = 8;
        map.heightLabel = (label, height) -> game.text("gui.soundstage.page.speakers.at_height", label, height);
        // The zoom bar's box with its margin (receiver.css, .map-zoom:
        // three 20 unit buttons, 15 tall, 4 from the edges).
        map.clearWidth = 74;
        map.clearHeight = 24;
        return map;
    }

    static MapView view(PageWorld game, List<NodeMap.Node> nodes) {
        return MapView.of(map(game, () -> nodes), NODE_WIDTH, NODE_TOP);
    }

    void host(PageHost host) { this.host = host; }

    public MapView getView() { return view.get(); }

    List<NodeMap.Node> nodes() { return built().nodes(); }
    public List<Speaker> getList() { return built().list(); }
    public int getUnloadedCount() { return built().unloaded(); }
    public boolean isRefused() { return refusedAt != 0 && System.nanoTime() - refusedAt < HELD_NANOS; }
    public boolean isSub() { return built().sub(); }

    private Built built() {
        return built.get(server.get().members(), game.language());
    }

    // The server's list of linked speakers, built again only when the server sends a changed one.
    private Built build() {
        List<Speaker> list = new ArrayList<>();
        List<NodeMap.Node> nodes = new ArrayList<>();
        Map<String, PagePos> places = new HashMap<>();
        int unloaded = 0;
        boolean sub = false;
        for (ReceiverView.Member member : server.get().members()) {
            PagePos at = PageGame.unpack(member.pos());
            String title = member.kind().isEmpty() ? "" : game.memberTitle(member.kind());
            Speaker s = speaker(at, title, member);
            list.add(s);
            places.put(s.id(), at);
            if (title.isEmpty()) unloaded++;
            else sub |= game.subwooferKind(member.kind());
            String label = s.loaded() ? s.channel() : game.text("gui.soundstage.page.speakers.not_loaded");
            nodes.add(new NodeMap.Node(s.id(), s.dx(), s.dz(), s.y(), s.loaded(), s, label));
        }
        return new Built(StableList.frozen(list), StableList.frozen(nodes), Map.copyOf(places), unloaded, sub);
    }

    private Speaker speaker(PagePos at, String title, ReceiverView.Member member) {
        int distance = (int) Math.round(at.distance(pos));
        String where = game.text(distance == 1 ? "gui.soundstage.receiver.speaker_where_one"
                : "gui.soundstage.armaweave.speaker_where", at.x(), at.y(), at.z(), distance);
        if (title.isEmpty()) {
            return new Speaker(at.id(), "", "", false, at.x() - pos.x(), at.z() - pos.z(), at.y(), where,
                    game.text("gui.soundstage.speaker.distance_value", distance));
        }
        String channel = SpeakerSettingsModel.label(game, member.channel());
        String line = game.text(distance == 1 ? "gui.soundstage.page.speakers.row_one"
                : "gui.soundstage.page.speakers.row", channel, distance);
        return new Speaker(at.id(), title, channel, true, at.x() - pos.x(), at.z() - pos.z(), at.y(), where, line);
    }

    // The list with the map's selection, built again when the speakers, the language or the map change.
    public List<Row> getRows() { return rows.get(built(), game.language(), map.changes()); }

    private List<Row> rows() {
        String notLoaded = game.text("gui.soundstage.page.speakers.not_loaded");
        List<Row> out = new ArrayList<>();
        for (Speaker s : built().list()) {
            out.add(new Row(s.id(), s.loaded() ? s.name() : notLoaded, s.line(), s.loaded(),
                    map.selected.contains(s.id())));
        }
        return StableList.frozen(out);
    }

    // A row and a puck pick alike: alone, or added to the selection with shift or control.
    @UiAction
    public void pick(String id, boolean add) { map.pick(id, add); }

    // The Speakers tab with these speakers, and only these, chosen.
    void show(List<PagePos> speakers) {
        map.clearSelection();
        for (PagePos speaker : speakers) map.pick(speaker.id(), true);
    }

    // The speakers chosen on the map or in the list, in the server's order.
    @UiAction
    public void editSelected() {
        List<String> chosen = new ArrayList<>();
        for (Speaker s : built().list()) if (map.selected.contains(s.id())) chosen.add(s.id());
        open(chosen);
    }

    // One speaker, whatever is chosen: a double click or a right click on its puck or row.
    @UiAction
    public void edit(String id) {
        if (built().places().containsKey(id)) open(List.of(id));
    }

    private void open(List<String> ids) {
        Map<String, SpeakerEndpoint> blocks = new HashMap<>();
        for (String id : ids) {
            SpeakerEndpoint block = game.speaker(built().places().get(id));
            if (block != null) blocks.put(id, block);
        }
        Edit edit = Edit.of(ids, blocks::containsKey);
        if (edit.refused()) refusedAt = System.nanoTime();
        List<SpeakerSettingsModel> picked = new ArrayList<>();
        for (String id : edit.open()) picked.add(new SpeakerSettingsModel(game,
                blocks.get(id)).leftOut(edit.leftOut()));
        if (picked.size() == 1) {
            windows.speaker(host, picked.get(0));
        } else if (!picked.isEmpty()) {
            windows.several(host, new SeveralSpeakersModel(game, picked).leftOut(edit.leftOut()));
        }
    }

    public int getCrossover() {
        int actual = server.get().controls().crossoverHz();
        if (crossoverSent != null && crossoverSent != actual && System.nanoTime() - crossoverSentAt < HELD_NANOS) {
            return crossoverSent;
        }
        crossoverSent = null;
        return actual;
    }

    public List<Integer> getCrossovers() {
        List<Integer> hz = new ArrayList<>();
        for (int choice : SpeakerCrossovers.choices()) hz.add(choice);
        return hz;
    }

    @UiAction
    public void crossover(int hz) {
        if (!editable.getAsBoolean() || !getCrossovers().contains(hz)) return;
        crossoverSent = hz;
        crossoverSentAt = System.nanoTime();
        send.accept(new SpeakerControlC2SPacket(PageGame.block(pos), SpeakerControlC2SPacket.Action.SET_CROSSOVER, "",
                hz));
    }
}
