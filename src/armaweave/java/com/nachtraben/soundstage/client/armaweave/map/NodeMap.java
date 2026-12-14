package com.nachtraben.soundstage.client.armaweave.map;

import dev.armadeus.armaweave.Font;
import dev.armadeus.armaweave.bind.UiAction;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Supplier;

// A map of nodes seen from above: drag to pan, wheel to zoom, click or shift-drag a box to pick. The page draws each
// node and label as an element; <canvas is="node-map"> draws the grid, rings and centre. Node coordinates are blocks.
public final class NodeMap {
    // A node at x, z blocks from the centre, y high. Placed nodes can be picked; others are only shown, dimmed. data is
    // what the page shows for it; label is the text under its icon, which the map keeps clear of its neighbours.
    public record Node(String id, double x, double z, double y, boolean placed, Object data, String label) {
        public Node(String id, double x, double z, double y, boolean placed, Object data) {
            this(id, x, z, y, placed, data, null);
        }

        public Node(String id, double x, double z, boolean placed, Object data) {
            this(id, x, z, 0, placed, data, null);
        }
    }

    // Where a node sits on screen from the map's top left; pinned at the edge when off the map, stacked when it shares
    // a spot. left and top are the icon's element; the label has its own place, where the map found room for it.
    public record Spot(Node node, double left, double top, boolean selected, boolean pinned, boolean stacked,
                       String label, boolean labelShown, double labelLeft, double labelTop, double labelWidth,
                       String labelAlign) {
        public Spot(Node node, double left, double top, boolean selected, boolean pinned, boolean stacked) {
            this(node, left, top, selected, pinned, stacked, "", false, left, top, 0, "center");
        }

        public String getId() {
            return node.id();
        }

        // Where a label's text sits in its box: a flex box keeps centred text centred when it runs wider than the box.
        public String getLabelJustify() {
            return labelAlign.equals("left") ? "flex-start" : labelAlign.equals("right") ? "flex-end" : "center";
        }

        // The node's height as a page shows it: "64", or "64.5" when it is not whole.
        public String getHeight() {
            return heightText(node.y());
        }

        public Object getData() {
            return node.data();
        }

        public int getDistance() {
            return (int) Math.round(Math.hypot(node.x(), node.z()));
        }
    }

    // One label for a whole stack, drawn when its nodes' own labels would not fit apart.
    public record StackLabel(String text, double left, double top, double width) {
    }

    // What labels are measured with: the canvas the page draws on measures as the page does.
    public interface Metrics {
        float textWidth(String text, Font font);

        float ascent(Font font);
    }

    private static final double SAME_SPOT = 1e-3;
    // Room added to a measured label, since a page's own font can run a little wider than the one measured.
    private static final double LABEL_SLACK = 2;

    // Where a stacked node was last placed from its true spot, for the lines the canvas draws back to it.
    private record Fan(double x, double z, double dx, double dy) {}

    // What the spots and the view read besides the layout: pan, size, rings, the centre's name and the picks.
    private record Seen(double panX, double panY, double width, double height, double ringStep, double ringMax,
                        String centre, Set<String> picked, boolean boxing, double boxX, double boxY, double boxW,
                        double boxH) {
    }

    // A layout of every node and label at one zoom, kept while nothing it depends on changes.
    private record Plan(List<Node> nodes, double zoom, double icon, double line, List<String> texts,
            List<String> stackTexts,
                        Font font, Metrics measure, int[][] stacks, boolean[] stacked, NodeFan.Result result) {
    }

    private final Supplier<List<Node>> nodes;
    private final double nodeWidth, nodeTop;
    public final Set<String> selected = new LinkedHashSet<>();
    public double zoom = 10, panX, panY;
    public double ringStep = 8, ringMax = 64;
    public String centreLabel = "";
    // The size of a node's icon, and the font, line height and wording of the labels the page puts under them. The
    // page's label style must use the same line-height, since a page's own default is taller.
    public double iconSize, labelHeight = 7;
    public Font labelFont = Font.of("sans-serif", 6, false, false);
    // A stacked node's label, from its own label and its height; the page shows the text the map hands it.
    public BiFunction<String, String, String> heightLabel = (label, height) -> label + " \u00b7 y " + height;
    // A box in the bottom-right corner that Fit keeps nodes clear of: the page's zoom bar.
    public double clearWidth, clearHeight;
    private volatile Metrics measure;
    private Plan plan;
    private List<Node> planFrom;
    private Seen seen;
    private long changes;
    private double width = 600, height = 360;
    // touched once the player pans or zooms; until then the map keeps itself fitted as its size changes.
    private boolean fitted, touched, panning, boxing, moved;
    private double downX, downY, lastX, lastY;
    private volatile List<Fan> fans = List.of();
    public double boxX, boxY, boxW, boxH;

    // nodeWidth is the width of a node's element, nodeTop how far its anchor sits below the element's top.
    public NodeMap(Supplier<List<Node>> nodes, double nodeWidth, double nodeTop) {
        this.nodes = nodes;
        this.nodeWidth = nodeWidth;
        this.nodeTop = nodeTop;
        this.iconSize = nodeTop * 2;
    }

    // Labels are measured from the first canvas the map is drawn on, so a stale estimate is laid out only until then.
    public void measure(Metrics metrics) {
        this.measure = metrics;
    }

    // Fits the map to a canvas of this size; true when that moved anything.
    public boolean viewport(double w, double h) {
        if (Math.abs(w - width) < 0.5 && Math.abs(h - height) < 0.5 && fitted) return false;
        width = w;
        height = h;
        if (!fitted || !touched) {
            fitted = true;
            fit();
        }
        return true;
    }

    private double sx(double x) {
        return width / 2 + panX + x * zoom;
    }

    private double sz(double z) {
        return height / 2 + panY + z * zoom;
    }

    public double getCenterX() {
        return width / 2 + panX;
    }

    public double getCenterY() {
        return height / 2 + panY;
    }

    public boolean isBoxing() {
        return boxing && moved;
    }

    public double getZoom() {
        return zoom;
    }

    // The text of a height as a page shows it: "64", or "64.5" when it is not whole.
    private static String heightText(double y) {
        return y == Math.rint(y) ? Long.toString((long) y) : Double.toString(Math.round(y * 10) / 10.0);
    }

    private static boolean same(Node a, Node b) {
        return a.x() == b.x() && a.z() == b.z() && a.y() == b.y() && a.placed() == b.placed() && a.id().equals(b.id());
    }

    private double labelWidth(String text) {
        if (text.isEmpty()) return 0;
        Metrics m = measure;
        return (m == null ? text.length() * labelFont.size() * 0.55 : m.textWidth(text, labelFont)) + LABEL_SLACK;
    }

    // What a page shows under each node, which nodes share a spot (each stack highest first) and what a whole stack's
    // one label reads when its nodes' own cannot stand apart.
    private record Labels(String[] texts, boolean[] stacked, int[][] stacks, List<String> stackTexts) {
    }

    private Labels labels(List<Node> all) {
        int n = all.size();
        Map<String, List<Integer>> groups = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            Node node = all.get(i);
            groups.computeIfAbsent(Math.round(node.x() / SAME_SPOT) + "," + Math.round(node.z() / SAME_SPOT),
                    k -> new ArrayList<>()).add(i);
        }
        String[] texts = new String[n];
        boolean[] stacked = new boolean[n];
        List<int[]> stacks = new ArrayList<>();
        List<String> stackTexts = new ArrayList<>();
        for (List<Integer> group : groups.values()) {
            if (group.size() == 1) {
                int i = group.get(0);
                texts[i] = all.get(i).label() == null ? "" : all.get(i).label();
                continue;
            }
            group.sort((a, b) -> Double.compare(all.get(b).y(), all.get(a).y()));
            stacks.add(group.stream().mapToInt(Integer::intValue).toArray());
            List<String> names = new ArrayList<>();
            List<Double> heights = new ArrayList<>();
            for (int i : group) {
                Node node = all.get(i);
                stacked[i] = true;
                String label = node.label() == null ? "" : node.label();
                texts[i] = label.isEmpty() ? "" : heightLabel.apply(label, heightText(node.y()));
                if (!label.isEmpty() && !names.contains(label)) names.add(label);
                if (!heights.contains(node.y())) heights.add(node.y());
            }
            heights.sort(Double::compare);
            stackTexts.add(names.isEmpty() ? "" : heightLabel.apply(String.join(", ", names),
                    String.join(", ", heights.stream().map(NodeMap::heightText).toList())));
        }
        return new Labels(texts, stacked, stacks.toArray(new int[0][]), stackTexts);
    }

    // Fans nodes that share a spot (the highest first) and finds a place for every icon and label. The layout is kept
    // until the nodes, the zoom or a label change, so panning costs nothing.
    private Plan plan() {
        List<Node> all = nodes.get();
        Plan kept = plan;
        boolean sameView = kept != null && kept.zoom == zoom && kept.font.equals(labelFont) && kept.measure == measure
                && kept.icon == iconSize && kept.line == labelHeight;
        // The nodes come as a new list whenever they change, so the same list needs no labels made to compare.
        if (sameView && all == planFrom) return kept;
        int n = all.size();
        Labels found = labels(all);
        List<String> text = Arrays.asList(found.texts());
        if (sameView && kept.texts.equals(text) && kept.stackTexts.equals(found.stackTexts())
                && kept.nodes.size() == n) {
            boolean unchanged = true;
            for (int i = 0; unchanged && i < n; i++) unchanged = same(all.get(i), kept.nodes.get(i));
            if (unchanged) {
                planFrom = all;
                return kept;
            }
        }
        // One more icon with no label at the centre, so no label covers the receiver's own dot.
        double[] x = new double[n + 1], y = new double[n + 1], width = new double[n + 1];
        for (int i = 0; i < n; i++) {
            x[i] = all.get(i).x() * zoom;
            y[i] = all.get(i).z() * zoom;
            width[i] = labelWidth(found.texts()[i]);
        }
        double[] combinedWidth = new double[found.stacks().length];
        for (int s = 0; s < combinedWidth.length; s++) combinedWidth[s] = labelWidth(found.stackTexts().get(s));
        NodeFan.Result result = new NodeFan(iconSize, labelHeight).solve(x, y, width, found.stacks(), combinedWidth, n);
        plan = new Plan(List.copyOf(all), zoom, iconSize, labelHeight, text, found.stackTexts(), labelFont, measure,
                found.stacks(),
                found.stacked(), result);
        planFrom = all;
        changes++;
        return plan;
    }

    // Moves whenever what the spots, the stack labels or the centre would read has: the layout, the view or the picks.
    public long changes() {
        plan();
        boolean box = isBoxing();
        Seen now = new Seen(panX, panY, width, height, ringStep, ringMax, centreLabel, selected, box, boxX, boxY, boxW,
                boxH);
        if (!now.equals(seen)) {
            seen = new Seen(panX, panY, width, height, ringStep, ringMax, centreLabel, Set.copyOf(selected), box, boxX,
                    boxY, boxW, boxH);
            changes++;
        }
        return changes;
    }

    public List<Spot> getSpots() {
        Plan p = plan();
        NodeFan.Result r = p.result;
        double cx = getCenterX(), cy = getCenterY();
        List<Spot> out = new ArrayList<>();
        List<Fan> lines = new ArrayList<>();
        for (int i = 0; i < p.nodes.size(); i++) {
            Node n = p.nodes.get(i);
            double dx = r.ax()[i] - n.x() * zoom, dy = r.ay()[i] - n.z() * zoom;
            double left = cx + r.ax()[i] - nodeWidth / 2, top = cy + r.ay()[i] - nodeTop;
            double moveX = 0, moveY = 0;
            boolean pinned = false;
            if (!n.placed()) {
                double l = Math.max(2, Math.min(width - nodeWidth - 2, left)),
                        t = Math.max(2, Math.min(height - 30, top));
                pinned = l != left || t != top;
                moveX = l - left;
                moveY = t - top;
                left = l;
                top = t;
            }
            if (p.stacked[i] && !pinned) lines.add(new Fan(n.x(), n.z(), dx, dy));
            NodeFan.Rect label = r.label()[i];
            String text = p.texts.get(i);
            if (label == null) {
                out.add(new Spot(n, left, top, selected.contains(n.id()), pinned, p.stacked[i], text, false, left, top,
                        0, "center"));
                continue;
            }
            String align = r.side()[i] == NodeFan.RIGHT ? "left" : r.side()[i] == NodeFan.LEFT ? "right" : "center";
            double labelLeft = cx + label.x() + moveX;
            // A speaker pinned to the edge keeps its whole label inside the map too.
            if (pinned) labelLeft = Math.max(2, Math.min(width - label.w() - 2, labelLeft));
            out.add(new Spot(n, left, top, selected.contains(n.id()), pinned, p.stacked[i], text, true,
                    labelLeft, cy + label.y() + moveY, label.w(), align));
        }
        fans = lines;
        return out;
    }

    // The combined labels of the stacks whose own labels would not fit apart, each under its spot.
    public List<StackLabel> getStackLabels() {
        Plan p = plan();
        double cx = getCenterX(), cy = getCenterY();
        List<StackLabel> out = new ArrayList<>();
        for (int s = 0; s < p.stacks.length; s++) {
            NodeFan.Rect box = p.result.combined()[s];
            if (box != null) out.add(new StackLabel(p.stackTexts.get(s), cx + box.x(), cy + box.y(), box.w()));
        }
        return out;
    }

    public int getSelectedCount() {
        return selected.size();
    }


    @UiAction
    public void pick(String id, boolean add) {
        if (add) {
            if (!selected.remove(id)) selected.add(id);
        } else {
            selected.clear();
            selected.add(id);
        }
    }

    @UiAction
    public void selectAll() {
        for (Node n : nodes.get()) if (n.placed()) selected.add(n.id());
    }

    @UiAction
    public void clearSelection() {
        selected.clear();
    }


    @UiAction
    public void down(double x, double y, double w, double h, boolean add) {
        width = w;
        height = h;
        downX = lastX = x;
        downY = lastY = y;
        moved = false;
        boxing = add;
        panning = !add;
        boxX = x;
        boxY = y;
        boxW = boxH = 0;
    }

    @UiAction
    public void move(double x, double y) {
        if (Math.hypot(x - downX, y - downY) > 3) moved = true;
        if (panning) {
            if (moved) touched = true;
            panX += x - lastX;
            panY += y - lastY;
        } else if (boxing) {
            boxX = Math.min(downX, x);
            boxY = Math.min(downY, y);
            boxW = Math.abs(x - downX);
            boxH = Math.abs(y - downY);
        }
        lastX = x;
        lastY = y;
    }

    @UiAction
    public void up(double x, double y) {
        if (boxing && moved) {
            for (Node n : nodes.get()) {
                if (!n.placed()) continue;
                double px = sx(n.x()), pz = sz(n.z());
                if (px >= boxX && px <= boxX + boxW && pz >= boxY && pz <= boxY + boxH) selected.add(n.id());
            }
        } else if (!moved && !boxing) {
            // A plain click on empty map lets go of the selection.
            selected.clear();
        }
        panning = boxing = moved = false;
    }

    @UiAction
    public void wheel(double x, double y, double delta, double w, double h) {
        width = w;
        height = h;
        zoomTo(zoom * Math.pow(1.15, -delta), x, y);
    }

    @UiAction
    public void zoom(double value) {
        zoomTo(value, width / 2, height / 2);
    }

    @UiAction
    public void zoomBy(double factor) {
        zoomTo(zoom * factor, width / 2, height / 2);
    }

    // Zooms about a point, so the spot under it stays put.
    private void zoomTo(double next, double x, double y) {
        touched = true;
        next = Math.max(3, Math.min(40, next));
        double wx = (x - width / 2 - panX) / zoom, wz = (y - height / 2 - panY) / zoom;
        zoom = next;
        panX = x - width / 2 - wx * zoom;
        panY = y - height / 2 - wz * zoom;
    }

    // Frames every placed node and the centre, with room for the nodes' labels.
    @UiAction
    public void fit() {
        touched = false;
        double minX = 0, maxX = 0, minZ = 0, maxZ = 0;
        for (Node n : nodes.get()) {
            if (!n.placed()) continue;
            minX = Math.min(minX, n.x());
            maxX = Math.max(maxX, n.x());
            minZ = Math.min(minZ, n.z());
            maxZ = Math.max(maxZ, n.z());
        }
        double spanX = Math.max(1, maxX - minX), spanZ = Math.max(1, maxZ - minZ);
        // A label can be wider than its icon and may sit beside it, so each side keeps room for the widest.
        double widest = 0;
        for (String text : labels(nodes.get()).texts()) widest = Math.max(widest, labelWidth(text));
        double room = Math.max(nodeWidth / 2, iconSize / 2 + NodeFan.LABEL_GAP + widest);
        // The top and bottom each keep room for a node's icon and the label under it.
        double rows = (iconSize + labelHeight) * 2;
        double plain = Math.min((width - room * 2) / spanX, (height - rows) / spanZ);
        zoom = Math.max(3, Math.min(40, plain));
        panX = -(minX + maxX) / 2 * zoom;
        panY = -(minZ + maxZ) / 2 * zoom;
        if (!underBox()) return;
        // The nodes sit beside the corner box or above it, whichever lets them be drawn larger.
        double beside = Math.min((width - clearWidth - room * 2) / spanX, (height - rows) / spanZ);
        double above = Math.min((width - room * 2) / spanX, (height - clearHeight - rows) / spanZ);
        boolean side = beside >= above;
        zoom = Math.max(3, Math.min(40, Math.max(beside, above)));
        panX = -(minX + maxX) / 2 * zoom - (side ? clearWidth / 2 : 0);
        panY = -(minZ + maxZ) / 2 * zoom - (side ? 0 : clearHeight / 2);
    }

    // Whether the framing as it stands puts an icon, a label or the centre under the corner box.
    private boolean underBox() {
        if (clearWidth <= 0 || clearHeight <= 0) return false;
        double left = width - clearWidth, top = height - clearHeight;
        if (getCenterX() + nodeWidth / 2 > left && getCenterY() + nodeTop > top) return true;
        for (Spot s : getSpots()) {
            if (!s.node().placed()) continue;
            if (s.left() + nodeWidth > left && s.top() + iconSize > top) return true;
            if (s.labelShown() && s.labelLeft() + s.labelWidth() > left
                    && s.labelTop() + labelHeight > top) return true;
        }
        for (StackLabel g : getStackLabels()) if (g.left() + g.width() > left
                && g.top() + labelHeight > top) return true;
        return false;
    }
}
