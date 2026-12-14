package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.client.armaweave.map.NodeMap;
import dev.armadeus.armaweave.Canvas;
import dev.armadeus.armaweave.Font;
import dev.armadeus.armaweave.embed.View;

import java.util.ArrayList;
import java.util.List;

// One read of a node map: its origin, its spots and labels placed from that origin, and what the grid needs to draw.
// The page moves the whole set with one transform and the canvas draws from the same string, so they cannot differ.
public record MapView(double cx, double cy, List<NodeMap.Spot> spots, List<NodeMap.StackLabel> stacks, String paint) {
    private static final Font LABEL = Font.of("sans-serif", 7, false, false);
    private static final Font NAME = Font.of("sans-serif", 7, true, false);

    public static MapView of(NodeMap map, double nodeWidth, double nodeTop) {
        double cx = map.getCenterX(), cy = map.getCenterY();
        List<NodeMap.Spot> read = map.getSpots();
        List<NodeMap.Spot> spots = new ArrayList<>(read.size());
        StringBuilder fans = new StringBuilder();
        for (NodeMap.Spot s : read) {
            spots.add(new NodeMap.Spot(s.node(), s.left() - cx, s.top() - cy, s.selected(), s.pinned(), s.stacked(),
                    s.label(), s.labelShown(), s.labelLeft() - cx, s.labelTop() - cy, s.labelWidth(), s.labelAlign()));
            if (s.stacked() && !s.pinned()) {
                double hubX = s.node().x() * map.zoom, hubY = s.node().z() * map.zoom;
                fans.append(';').append(hubX).append(',').append(hubY).append(',')
                        .append(s.left() - cx + nodeWidth / 2 - hubX).append(',').append(s.top() - cy + nodeTop - hubY);
            }
        }
        List<NodeMap.StackLabel> stacks = new ArrayList<>();
        for (NodeMap.StackLabel g : map.getStackLabels()) {
            stacks.add(new NodeMap.StackLabel(g.text(), g.left() - cx, g.top() - cy, g.width()));
        }
        String box = map.isBoxing() ? map.boxX + "," + map.boxY + "," + map.boxW + "," + map.boxH : "";
        String paint = map.zoom + "|" + map.ringStep + "|" + map.ringMax + "|" + map.centreLabel + "|" + cx + "|" + cy
                + "|" + fans + "|" + box;
        return new MapView(cx, cy, StableList.frozen(spots), StableList.frozen(stacks), paint);
    }

    // A map's view made again only when the map has changed, so a tick's publish hands the page the same lists.
    public static final class Kept {
        private final NodeMap map;
        private final double nodeWidth, nodeTop;
        private long changes;
        private MapView view;

        public Kept(NodeMap map, double nodeWidth, double nodeTop) {
            this.map = map;
            this.nodeWidth = nodeWidth;
            this.nodeTop = nodeTop;
        }

        public MapView get() {
            long now = map.changes();
            if (view == null || now != changes) {
                view = of(map, nodeWidth, nodeTop);
                changes = now;
            }
            return view;
        }
    }

    public String getTransform() { return "translate(" + cx + "px, " + cy + "px)"; }
    public List<NodeMap.Spot> getSpots() { return spots; }
    public List<NodeMap.StackLabel> getStacks() { return stacks; }
    public String getPaint() { return paint; }

    // The map fits itself to the canvas; the grid, rings, fans, centre and selection box are drawn from the string the
    // page was handed, read once per string, so the canvas and the spots come from one read of the map.
    public static View.SlotPaint slot(NodeMap map, Runnable invalidate) {
        CanvasMetrics metrics = new CanvasMetrics();
        Painted painted = new Painted();
        return (c, x, y, w, h, values) -> {
            if (metrics.canvas == null) {
                metrics.canvas = c;
                map.measure(metrics);
            }
            metrics.canvas = c;
            if (map.viewport(w, h)) invalidate.run();
            if (values.get("data-view") instanceof String text && painted.read(text)) painted.draw(c, x, y, w, h);
        };
    }

    // The labels are measured as the page's canvas measures text: with the page's own fonts.
    private static final class CanvasMetrics implements NodeMap.Metrics {
        volatile Canvas canvas;

        @Override
        public float textWidth(String text, Font font) {
            return canvas.textWidth(text, font);
        }

        @Override
        public float ascent(Font font) {
            return canvas.ascent(font);
        }
    }

    // The paint string read into numbers once, and drawn from them each frame.
    private static final class Painted {
        private String from;
        private boolean ok;
        private float z, cx, cy;
        private double ringStep, ringMax;
        private String centre;
        private float[] fans = new float[0];
        private float[] box;

        boolean read(String text) {
            if (text.equals(from)) return ok;
            from = text;
            String[] part = text.split("\\|", -1);
            ok = part.length >= 8;
            if (!ok) return false;
            z = (float) Double.parseDouble(part[0]);
            ringStep = Double.parseDouble(part[1]);
            ringMax = Double.parseDouble(part[2]);
            centre = part[3];
            cx = (float) Double.parseDouble(part[4]);
            cy = (float) Double.parseDouble(part[5]);
            List<Float> fan = new ArrayList<>();
            for (String one : part[6].split(";")) {
                if (one.isEmpty()) continue;
                for (String n : one.split(",")) fan.add((float) Double.parseDouble(n));
            }
            fans = new float[fan.size()];
            for (int i = 0; i < fans.length; i++) fans[i] = fan.get(i);
            box = null;
            if (!part[7].isEmpty()) {
                String[] b = part[7].split(",");
                box = new float[]{(float) Double.parseDouble(b[0]), (float) Double.parseDouble(b[1]),
                        (float) Double.parseDouble(b[2]), (float) Double.parseDouble(b[3])};
            }
            return true;
        }

        void draw(Canvas c, float x, float y, float w, float h) {
            float cx = x + this.cx, cy = y + this.cy;
            c.pushClip(x, y, w, h);
            int step = z < 6 ? 8 : z < 14 ? 4 : 1;
            float gap = step * z;
            for (float gx = cx - (float) Math.floor((cx - x) / gap) * gap; gx < x + w; gx += gap) {
                c.fillRect(gx, y, 1, h, Math.round((gx - cx) / z) % 16 == 0 ? 0x1CFFFFFF : 0x0FFFFFFF);
            }
            for (float gy = cy - (float) Math.floor((cy - y) / gap) * gap; gy < y + h; gy += gap) {
                c.fillRect(x, gy, w, 1, Math.round((gy - cy) / z) % 16 == 0 ? 0x1CFFFFFF : 0x0FFFFFFF);
            }
            // Only rings that cross the view: zoomed in, the outer ones are far bigger than it and cost the most.
            float outX = Math.max(0, Math.max(x - cx, cx - (x + w)));
            float outY = Math.max(0, Math.max(y - cy, cy - (y + h)));
            float near = (float) Math.hypot(outX, outY);
            float far = (float) Math.hypot(Math.max(cx - x, x + w - cx), Math.max(cy - y, y + h - cy));
            for (double ring = ringStep; ringStep > 0 && ring <= ringMax; ring += ringStep) {
                float r = (float) ring * z;
                if (r < near - 1 || r > far + 1) continue;
                c.strokeRoundRect(cx - r, cy - r, r * 2, r * 2, r, 1, 0x26FFFFFF);
                String number = (int) ring + "";
                if (cx + r + 2 + c.textWidth(number, LABEL) <= x + w) c.text(number, cx + r + 2, cy - 2, LABEL,
                        0x66FFFFFF);
            }
            for (int i = 0; i + 3 < fans.length; i += 4) {
                float hx = cx + fans[i], hy = cy + fans[i + 1];
                c.line(hx, hy, hx + fans[i + 2], hy + fans[i + 3], 1, 0x80FFFFFF);
                c.fillCircle(hx, hy, 2, 0xB0FFFFFF);
            }
            c.fillCircle(cx, cy, 7, 0xFF48B0FF);
            c.fillCircle(cx, cy, 3, 0xFF0B0E12);
            if (!centre.isEmpty()) c.text(centre, cx + 10, cy + 3, NAME, 0xCCFFFFFF);
            if (box != null) {
                c.fillRect(x + box[0], y + box[1], box[2], box[3], 0x2248B0FF);
                c.strokeRoundRect(x + box[0], y + box[1], box[2], box[3], 0, 1, 0xAA48B0FF);
            }
            c.popClip();
        }
    }
}
