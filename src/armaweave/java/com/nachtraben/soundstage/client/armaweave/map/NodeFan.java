package com.nachtraben.soundstage.client.armaweave.map;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// Where a map's icons and labels go so that none covers another: stacks fan out on the tightest ring that fits, turned
// toward free space or flattened to an arc. Everything is in screen units and does not depend on the pan.
final class NodeFan {
    static final int BELOW = 0, ABOVE = 1, RIGHT = 2, LEFT = 3, NONE = -1;
    static final double ICON_GAP = 4, LABEL_GAP = 1, MIN_GAP = 1;

    // How much of a full ring's step an arc keeps, tightest first; a smaller step needs a wider radius.
    private static final double[] ARCS = {1, 0.7, 0.5, 0.35};
    private static final int TURNS = 24;
    private static final double MAX_RADIUS = 80, CLEARANCE_CAP = 6;
    // Bounds the label search so a crowded map cannot make one layout slow.
    private static final int BUDGET = 600;

    record Rect(double x, double y, double w, double h) {
        // How far apart two rectangles are along the axis they are clearest on; negative when they overlap.
        double gap(Rect o) {
            return Math.max(Math.max(o.x - (x + w), x - (o.x + o.w)), Math.max(o.y - (y + h), y - (o.y + o.h)));
        }
    }

    // The node whose icon or label this is, or -1 - s for stack s's combined label.
    private record Obstacle(Rect rect, int owner) {
    }

    // side is NONE for a node with no label or whose label is folded into its stack's combined one.
    record Result(double[] ax, double[] ay, int[] side, Rect[] label, boolean[] folded, Rect[] combined) {
    }

    private final double icon, lineHeight;

    NodeFan(double icon, double lineHeight) {
        this.icon = icon;
        this.lineHeight = lineHeight;
    }

    // x and y are the true spots, labelWidth the width of each node's label (0 for none). Each stack lists its nodes
    // highest first; combinedWidth is the width of the label that stands for a whole stack.
    Result solve(double[] x, double[] y, double[] labelWidth, int[][] stacks, double[] combinedWidth) {
        return solve(x, y, labelWidth, stacks, combinedWidth, -1);
    }

    // centre is the icon of the receiver's own dot, which a label gives way to before it gives way to anything else.
    Result solve(double[] x, double[] y, double[] labelWidth, int[][] stacks, double[] combinedWidth, int centre) {
        return new Run(x, y, labelWidth, stacks, combinedWidth, centre).solve();
    }

    Rect iconRect(double cx, double cy) {
        return new Rect(cx - icon / 2, cy - icon / 2, icon, icon);
    }

    Rect labelRect(double cx, double cy, double w, int side) {
        double h = icon / 2;
        return switch (side) {
            case BELOW -> new Rect(cx - w / 2, cy + h + LABEL_GAP, w, lineHeight);
            case ABOVE -> new Rect(cx - w / 2, cy - h - LABEL_GAP - lineHeight, w, lineHeight);
            case RIGHT -> new Rect(cx + h + LABEL_GAP, cy - lineHeight / 2, w, lineHeight);
            default -> new Rect(cx - h - LABEL_GAP - w, cy - lineHeight / 2, w, lineHeight);
        };
    }

    // A candidate arrangement of one stack, with the sides its labels would take.
    private record Config(double[] px, double[] py, int[] who, int[] sides, double radius, int moves, double clearance,
                          int order) {
        // Tightest, then fewest labels off their first choice, then the most room, then the order tried.
        boolean beats(Config o) {
            if (o == null) return true;
            int a = (int) Math.floor(radius / 0.75), b = (int) Math.floor(o.radius / 0.75);
            if (a != b) return a < b;
            if (moves != o.moves) return moves < o.moves;
            long c = Math.round(clearance * 4), d = Math.round(o.clearance * 4);
            if (c != d) return c > d;
            return order < o.order;
        }
    }

    private final class Run {
        final int n;
        final double[] x, y, lw, cw;
        final int[][] stacks;
        final int[] stackOf;
        final double[] ax, ay;
        final int[] side;
        final boolean[] folded, placed;
        final Rect[] combined;
        final int centre;

        Run(double[] x, double[] y, double[] lw, int[][] stacks, double[] cw, int centre) {
            this.centre = centre;
            this.n = x.length;
            this.x = x;
            this.y = y;
            this.lw = lw;
            this.stacks = stacks;
            this.cw = cw;
            ax = x.clone();
            ay = y.clone();
            side = new int[n];
            folded = new boolean[n];
            placed = new boolean[stacks.length];
            combined = new Rect[stacks.length];
            stackOf = new int[n];
            Arrays.fill(stackOf, -1);
            for (int s = 0; s < stacks.length; s++) for (int i : stacks[s]) stackOf[i] = s;
            for (int i = 0; i < n; i++) side[i] = lw[i] > 0 ? BELOW : NONE;
        }

        Result solve() {
            Integer[] order = new Integer[stacks.length];
            for (int s = 0; s < order.length; s++) order[s] = s;
            // The biggest stacks have the fewest ways to fit, so they choose first.
            Arrays.sort(order, (a, b) -> Integer.compare(stacks[b].length, stacks[a].length));
            for (int pass = 0; pass < 2; pass++) for (int s : order) place(s);
            settleLabels();
            Rect[] labels = new Rect[n];
            for (int i = 0; i < n; i++) {
                if (side[i] != NONE && !folded[i]) labels[i] = labelRect(ax[i], ay[i], lw[i], side[i]);
            }
            return new Result(ax, ay, side, labels, folded, combined);
        }


        void place(int s) {
            int[] members = stacks[s];
            int k = members.length;
            boolean[] inside = new boolean[n];
            for (int i : members) {
                inside[i] = true;
                folded[i] = false;
                if (lw[i] > 0) side[i] = BELOW;
            }
            combined[s] = null;
            List<Obstacle> fixed = around(s, inside);
            double sx = x[members[0]], sy = y[members[0]];
            double ring = 2 * Math.PI / k;
            Config best = null;
            for (int arc = 0; arc < ARCS.length && best == null; arc++) {
                double step = ring * ARCS[arc];
                for (int t = 0; t < TURNS; t++) {
                    Config c = tryConfig(members, fixed, sx, sy, step, arc == 0, t);
                    if (c != null && c.beats(best)) best = c;
                }
            }
            if (best != null) {
                apply(members, best);
            } else {
                foldStack(s, members, fixed, sx, sy, ring);
            }
            placed[s] = true;
        }

        void apply(int[] members, Config c) {
            for (int j = 0; j < members.length; j++) {
                ax[members[j]] = c.px[j];
                ay[members[j]] = c.py[j];
            }
            for (int j = 0; j < c.who.length; j++) side[c.who[j]] = c.sides[j];
        }

        double[][] positions(int k, double sx, double sy, double step, boolean ring, int t) {
            int turn = t == 0 ? 0 : t % 2 == 1 ? (t + 1) / 2 : -t / 2;
            double base = -Math.PI / 2 + turn * Math.PI / 12;
            // A ring starts at its base angle; an arc is centred on it.
            double first = ring ? base : base - (k - 1) / 2.0 * step;
            double[] cos = new double[k], sin = new double[k];
            for (int j = 0; j < k; j++) {
                cos[j] = Math.cos(first + j * step);
                sin[j] = Math.sin(first + j * step);
            }
            double r = 0;
            for (int a = 0; a < k; a++) {
                for (int b = a + 1; b < k; b++) {
                    double along = Math.max(Math.abs(cos[a] - cos[b]), Math.abs(sin[a] - sin[b]));
                    r = Math.max(r, along < 1e-9 ? Double.POSITIVE_INFINITY : (icon + ICON_GAP) / along);
                }
            }
            if (r > MAX_RADIUS) return null;
            double[] px = new double[k], py = new double[k];
            for (int j = 0; j < k; j++) {
                px[j] = sx + r * cos[j];
                py[j] = sy + r * sin[j];
            }
            return new double[][]{px, py, {r}};
        }

        Config tryConfig(int[] members, List<Obstacle> fixed, double sx, double sy, double step, boolean ring, int t) {
            int k = members.length;
            double[][] pos = positions(k, sx, sy, step, ring, t);
            if (pos == null) return null;
            double[] px = pos[0], py = pos[1];
            double clearance = CLEARANCE_CAP;
            for (int j = 0; j < k; j++) {
                Rect r = iconRect(px[j], py[j]);
                for (Obstacle o : fixed) {
                    double g = r.gap(o.rect);
                    if (g < MIN_GAP) return null;
                    clearance = Math.min(clearance, g);
                }
            }
            List<Obstacle> all = new ArrayList<>(fixed);
            for (int j = 0; j < k; j++) all.add(new Obstacle(iconRect(px[j], py[j]), members[j]));
            int[] who = withLabels(members);
            double[] cx = new double[who.length], cy = new double[who.length];
            int[][] prefs = new int[who.length][];
            for (int w = 0; w < who.length; w++) {
                int j = indexOf(members, who[w]);
                cx[w] = px[j];
                cy[w] = py[j];
                prefs[w] = preferences(px[j] - sx, py[j] - sy, NONE);
            }
            int[] sides = new int[who.length];
            double[] reach = {clearance};
            if (!pick(who, cx, cy, all, prefs, sides, reach)) return null;
            int moves = 0;
            for (int w = 0; w < who.length; w++) if (sides[w] != prefs[w][0]) moves++;
            return new Config(px, py, who, sides, pos[2][0], moves, reach[0], t);
        }

        int[] withLabels(int[] members) {
            return Arrays.stream(members).filter(i -> lw[i] > 0).toArray();
        }

        int indexOf(int[] members, int node) {
            for (int j = 0; j < members.length; j++) if (members[j] == node) return j;
            return -1;
        }

        // No arrangement keeps every label clear: the tightest ring with the most room, and one label under it.
        void foldStack(int s, int[] members, List<Obstacle> fixed, double sx, double sy, double ring) {
            int k = members.length;
            double[][] best = null;
            long bestKey = Long.MAX_VALUE;
            for (int t = 0; t < TURNS; t++) {
                double[][] pos = positions(k, sx, sy, ring, true, t);
                if (pos == null) continue;
                double clear = CLEARANCE_CAP;
                for (int j = 0; j < k; j++) {
                    Rect r = iconRect(pos[0][j], pos[1][j]);
                    for (Obstacle o : fixed) clear = Math.min(clear, r.gap(o.rect));
                }
                // The tightest rings first, then the most room, then the order tried.
                long key = (long) Math.floor(pos[2][0] / 0.75) * 1_000_000L - Math.round(clear * 4) * 100L + t;
                if (best == null || key < bestKey) {
                    best = pos;
                    bestKey = key;
                }
            }
            if (best == null) return;
            for (int j = 0; j < k; j++) {
                ax[members[j]] = best[0][j];
                ay[members[j]] = best[1][j];
            }
            if (cw[s] <= 0) return;
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
            for (int j = 0; j < k; j++) {
                minX = Math.min(minX, best[0][j] - icon / 2);
                maxX = Math.max(maxX, best[0][j] + icon / 2);
                minY = Math.min(minY, best[1][j] - icon / 2);
                maxY = Math.max(maxY, best[1][j] + icon / 2);
            }
            double w = cw[s], midX = (minX + maxX) / 2, midY = (minY + maxY) / 2;
            Rect[] options = {
                    new Rect(midX - w / 2, maxY + LABEL_GAP, w, lineHeight),
                    new Rect(midX - w / 2, minY - LABEL_GAP - lineHeight, w, lineHeight),
                    new Rect(maxX + LABEL_GAP, midY - lineHeight / 2, w, lineHeight),
                    new Rect(minX - LABEL_GAP - w, midY - lineHeight / 2, w, lineHeight)};
            Rect chosen = options[0];
            double most = Double.NEGATIVE_INFINITY;
            for (Rect option : options) {
                double clear = CLEARANCE_CAP;
                for (Obstacle o : fixed) clear = Math.min(clear, option.gap(o.rect));
                if (clear >= MIN_GAP) {
                    chosen = option;
                    break;
                }
                if (clear > most) {
                    most = clear;
                    chosen = option;
                }
            }
            combined[s] = chosen;
            for (int i : members) {
                folded[i] = true;
                side[i] = NONE;
            }
        }

        // What is already on the map around stack s: other nodes' icons and labels, other stacks' combined labels.
        List<Obstacle> around(int s, boolean[] inside) {
            List<Obstacle> out = new ArrayList<>();
            for (int j = 0; j < n; j++) {
                if (inside[j]) continue;
                int t = stackOf[j];
                if (t >= 0 && !placed[t]) {
                    // A stack not placed yet is one icon and one label at its spot.
                    if (stacks[t][0] != j) continue;
                    out.add(new Obstacle(iconRect(ax[j], ay[j]), j));
                    if (lw[j] > 0) out.add(new Obstacle(labelRect(ax[j], ay[j], lw[j], BELOW), j));
                    continue;
                }
                out.add(new Obstacle(iconRect(ax[j], ay[j]), j));
                if (side[j] != NONE && !folded[j]) out.add(new Obstacle(labelRect(ax[j], ay[j], lw[j], side[j]), j));
            }
            for (int t = 0; t < stacks.length; t++) {
                if (t != s && combined[t] != null) out.add(new Obstacle(combined[t], -1 - t));
            }
            return out;
        }


        // Every node's label on a side where it touches no icon and no other label, moving as few as it can.
        void settleLabels() {
            List<Integer> who = new ArrayList<>();
            for (int i = 0; i < n; i++) if (side[i] != NONE && !folded[i]) who.add(i);
            if (who.isEmpty()) return;
            List<Obstacle> obstacles = new ArrayList<>();
            for (int i = 0; i < n; i++) obstacles.add(new Obstacle(iconRect(ax[i], ay[i]), i));
            for (int t = 0; t < stacks.length; t++) {
                if (combined[t] != null) obstacles.add(new Obstacle(combined[t], -1 - t));
            }
            int m = who.size();
            Rect[] reach = new Rect[m];
            for (int a = 0; a < m; a++) {
                int i = who.get(a);
                Rect r = iconRect(ax[i], ay[i]);
                for (int s = 0; s < 4; s++) r = union(r, labelRect(ax[i], ay[i], lw[i], s));
                reach[a] = r;
            }
            int[] parent = new int[m];
            for (int a = 0; a < m; a++) parent[a] = a;
            for (int a = 0; a < m; a++) {
                for (int b = a + 1; b < m; b++) {
                    if (reach[a].gap(reach[b]) < MIN_GAP) parent[find(parent, a)] = find(parent, b);
                }
            }
            for (int root = 0; root < m; root++) {
                List<Integer> part = new ArrayList<>();
                for (int a = 0; a < m; a++) if (find(parent, a) == root) part.add(a);
                if (part.isEmpty()) continue;
                int[] ids = part.stream().mapToInt(who::get).toArray();
                double[] cx = new double[ids.length], cy = new double[ids.length];
                int[][] prefs = new int[ids.length][];
                for (int a = 0; a < ids.length; a++) {
                    int i = ids[a];
                    cx[a] = ax[i];
                    cy[a] = ay[i];
                    int s = stackOf[i];
                    double ox = s < 0 ? 0 : ax[i] - x[i], oy = s < 0 ? 0 : ay[i] - y[i];
                    prefs[a] = preferences(ox, oy, side[i]);
                }
                int[] sides = new int[ids.length];
                if (!pick(ids, cx, cy, obstacles, prefs, sides, new double[]{CLEARANCE_CAP})) {
                    leastBad(ids, cx, cy, obstacles, prefs, sides);
                }
                for (int a = 0; a < ids.length; a++) side[ids[a]] = sides[a];
            }
        }

        // When no side fits all of them: each takes the side with the most room, one after another, and one that
        // keeps off the receiver's dot beats any that does not.
        void leastBad(int[] ids, double[] cx, double[] cy, List<Obstacle> obstacles, int[][] prefs, int[] sides) {
            Rect[] chosen = new Rect[ids.length];
            for (int a = 0; a < ids.length; a++) {
                double most = Double.NEGATIVE_INFINITY;
                boolean offCentre = false;
                for (int side : prefs[a]) {
                    Rect r = labelRect(cx[a], cy[a], lw[ids[a]], side);
                    double clear = CLEARANCE_CAP;
                    boolean off = true;
                    for (Obstacle o : obstacles) {
                        if (o.owner == ids[a]) continue;
                        clear = Math.min(clear, r.gap(o.rect));
                        if (o.owner == centre && r.gap(o.rect) < MIN_GAP) off = false;
                    }
                    for (int b = 0; b < a; b++) clear = Math.min(clear, r.gap(chosen[b]));
                    if ((off && !offCentre) || (off == offCentre && clear > most + 1e-9)) {
                        offCentre = off;
                        most = clear;
                        sides[a] = side;
                        chosen[a] = r;
                    }
                }
            }
        }

        // Depth-first over the sides each label may take, in order of preference. False when none fits or the
        // search ran out of budget. reach starts as the room left so far and ends as the least room any label has.
        boolean pick(int[] who, double[] cx, double[] cy, List<Obstacle> obstacles, int[][] prefs, int[] sides,
                     double[] reach) {
            Rect[] rects = new Rect[who.length];
            int[] visits = {0};
            if (!descend(0, who, cx, cy, obstacles, prefs, sides, rects, visits)) return false;
            double clear = reach[0];
            for (int a = 0; a < who.length; a++) {
                for (Obstacle o : obstacles) if (o.owner != who[a]) clear = Math.min(clear, rects[a].gap(o.rect));
                for (int b = 0; b < a; b++) clear = Math.min(clear, rects[a].gap(rects[b]));
            }
            reach[0] = clear;
            return true;
        }

        boolean descend(int a, int[] who, double[] cx, double[] cy, List<Obstacle> obstacles, int[][] prefs,
                        int[] sides, Rect[] rects, int[] visits) {
            if (a == who.length) return true;
            for (int side : prefs[a]) {
                if (++visits[0] > BUDGET) return false;
                Rect r = labelRect(cx[a], cy[a], lw[who[a]], side);
                if (!clear(r, who[a], obstacles, rects, a)) continue;
                sides[a] = side;
                rects[a] = r;
                if (descend(a + 1, who, cx, cy, obstacles, prefs, sides, rects, visits)) return true;
            }
            return false;
        }

        boolean clear(Rect r, int owner, List<Obstacle> obstacles, Rect[] chosen, int count) {
            for (Obstacle o : obstacles) if (o.owner != owner && r.gap(o.rect) < MIN_GAP) return false;
            for (int b = 0; b < count; b++) if (r.gap(chosen[b]) < MIN_GAP) return false;
            return true;
        }
    }

    // The four sides in the order a label should try them: the one it already has, if any, then outward from its
    // stack's spot, then below, above, right and left.
    static int[] preferences(double outX, double outY, int current) {
        double[] score = {outY, -outY, outX, -outX};
        Integer[] sides = {BELOW, ABOVE, RIGHT, LEFT};
        Arrays.sort(sides, (a, b) -> Double.compare(score[b], score[a]));
        int[] out = new int[4];
        int at = 0;
        if (current >= 0) out[at++] = current;
        for (int s : sides) if (s != current) out[at++] = s;
        return out;
    }

    private static Rect union(Rect a, Rect b) {
        double x = Math.min(a.x, b.x), y = Math.min(a.y, b.y);
        return new Rect(x, y, Math.max(a.x + a.w, b.x + b.w) - x, Math.max(a.y + a.h, b.y + b.h) - y);
    }

    private static int find(int[] parent, int a) {
        while (parent[a] != a) {
            parent[a] = parent[parent[a]];
            a = parent[a];
        }
        return a;
    }
}
