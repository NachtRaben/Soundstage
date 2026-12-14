package com.nachtraben.soundstage.core.video;

import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class PicturePressure {

    public static final double BUSY = ProcessorLoad.BUSY;

    // Growth needs headroom under the busy line, or a grown copy's own burst shrinks it straight back.
    public static final double GROW_MARGIN = 0.05;

    public static final double SATURATED = 0.97;

    // Ticks in a row a conversion must be behind, so one slow second changes nothing.
    public static final int BEHIND_READINGS = 2;

    public static final int LEVEL_READINGS = 3;

    public static final long SETTLE_NANOS = 3_000_000_000L;

    public static final long LONGEST_SETTLE_NANOS = 10_000_000_000L;

    public static final long FILLING_MILLIS_PER_SECOND = 500;

    public static final long ROOM_LASTS_NANOS = 30_000_000_000L;

    public static final long GROW_AFTER_SHRINK_NANOS = 60_000_000_000L;

    public static final long REST_AFTER_HOLD_OUT_NANOS = 60_000_000_000L;

    public static final long WAITING_NANOS = 2_500_000_000L;

    public static final long COST_KEPT_NANOS = 10L * 60 * 1_000_000_000L;

    public static final long STALE_NANOS = 5_000_000_000L;

    public static final double SEED_CORES_PER_MEGAPIXEL = 0.025;

    public static final double RESIZE_SEED_CORES_PER_MEGAPIXEL = 0.01;

    public static final long LEAST_MEASURED_PIXELS = 1_000_000;

    // Below this share of the processors, a copy that is behind is slow for its own reasons, not for sharing them.
    public static final double SHARED_FROM = 0.60;

    // A growth that is taken back within this long did not hold; its size is not tried again for the next span.
    public static final long GROWTH_TRIAL_NANOS = 180_000_000_000L;

    public static final long FAILED_GROWTH_KEPT_NANOS = 600_000_000_000L;

    public static final int FULL = PictureSize.AS_WANTED;

    public static final double FRAME_RATE = 30;

    public record Copy(Object key, int run, long pixelsPerSecond, int height, long wantedPixelsPerSecond,
                       int wantedHeight, boolean adjustable, long admittedNanos, CopyPace.Reading frames) {
        public boolean heldBack() {
            return frames.heldBack();
        }

        public boolean behind() {
            return frames.behind();
        }

        public long aheadMillis() {
            return frames.aheadMillis();
        }

        public CopyPace.Path path() {
            return frames.path();
        }

        int shrinkTo() {
            return adjustable ? PictureSize.stepBelow(height) : 0;
        }

        int growTo() {
            return adjustable ? PictureSize.stepAbove(height, wantedHeight) : PictureSize.NO_STEP_UP;
        }

        long pixelsAt(int step) {
            return perSecond(step, wantedPixelsPerSecond, frames.filmRate());
        }

        int reachedBy(int step) {
            return step == PictureSize.AS_WANTED ? wantedHeight : step;
        }
    }

    // `seed` is the cores per megapixel of copy a second its path is expected to cost, 0 for the processor's.
    // `returning` is a picture this server took off for want of room: it comes back only with room, even alone.
    public record Wish(long pixelsPerSecond, int height, double frameRate, double seed, CopyPace.Path path,
                       boolean returning) {
        public static final Wish UNKNOWN = new Wish(-1, 0, FRAME_RATE);

        public Wish(long pixelsPerSecond, int height, double frameRate, double seed, CopyPace.Path path) {
            this(pixelsPerSecond, height, frameRate, seed, path, false);
        }

        public Wish(long pixelsPerSecond, int height, double frameRate) {
            this(pixelsPerSecond, height, frameRate, 0, CopyPace.Path.PROCESSOR);
        }

        long pixelsAt(int step) {
            return perSecond(step, pixelsPerSecond, frameRate);
        }

        public boolean known() {
            return pixelsPerSecond > 0;
        }
    }

    public enum Change {
        NONE,
        ADMIT,
        SHRINK,
        GROW,
        HOLD_OUT,
        OUTSIDE
    }

    public record Decision(Change change, Object key, int height, ProcessorLoad.Reading reading) {
        public static final Decision NONE = new Decision(Change.NONE, null, FULL, ProcessorLoad.Reading.NONE);
    }

    private static final class Pending {
        final Change change;
        final Object key;
        final CopyPace.Path path;
        final int run;
        final long atNanos;
        final double loadBefore;
        final long pixelsBefore;
        final Set<Object> keysBefore;
        boolean settled;
        boolean measured;

        Pending(Change change, Object key, CopyPace.Path path, int run, long atNanos, double loadBefore,
                long pixelsBefore, Set<Object> keysBefore) {
            this.change = change;
            this.key = key;
            this.path = path;
            this.run = run;
            this.atNanos = atNanos;
            this.loadBefore = loadBefore;
            this.pixelsBefore = pixelsBefore;
            this.keysBefore = keysBefore;
        }
    }

    private final int processors;
    private final double seedPerPixel;
    private final double resizeSeedPerPixel;
    // What a change cost, learned for each path apart: a card's copy and a processor's cost the processors unalike.
    private final Map<CopyPace.Path, ArrayDeque<double[]>> admitCosts = new EnumMap<>(CopyPace.Path.class);
    private final Map<CopyPace.Path, ArrayDeque<double[]>> resizeCosts = new EnumMap<>(CopyPace.Path.class);
    private final Map<CopyPace.Path, Integer> pressed = new EnumMap<>(CopyPace.Path.class);
    private final ArrayDeque<Double> level = new ArrayDeque<>();
    private final Map<Object, Long> shrunk = new HashMap<>();
    private final Map<Object, long[]> grown = new HashMap<>();
    private final Map<Object, long[]> failedGrowth = new HashMap<>();
    private List<Copy> copies = List.of();
    private Map<Object, long[]> aheads = Map.of();
    private ProcessorLoad.Reading reading = ProcessorLoad.Reading.NONE;
    private long readNanos;
    private boolean everRead;
    private boolean room;
    private long roomSinceNanos;
    private Pending pending;
    private boolean heldOutBefore;
    private long heldOutNanos;
    private boolean waiting;
    private boolean waitingForRoom;
    private long waitingNanos;
    private Wish waitingFor = Wish.UNKNOWN;

    public PicturePressure(int processors) {
        this.processors = Math.max(1, processors);
        this.seedPerPixel = SEED_CORES_PER_MEGAPIXEL / 1e6 / Math.max(1, processors);
        this.resizeSeedPerPixel = RESIZE_SEED_CORES_PER_MEGAPIXEL / 1e6 / Math.max(1, processors);
        for (CopyPace.Path path : CopyPace.Path.values()) {
            admitCosts.put(path, new ArrayDeque<>());
            resizeCosts.put(path, new ArrayDeque<>());
            pressed.put(path, 0);
        }
    }

    // `hint` is how much of the processors the server's own work uses, or NONE; the conversions' pace decides.
    public synchronized Decision tick(long nowNanos, ProcessorLoad.Reading hint, List<Copy> copies) {
        this.copies = List.copyOf(copies);
        boolean filling = filling(nowNanos);
        forgetOldChanges(nowNanos);
        boolean settling = settling(nowNanos, filling);
        this.reading = hint;
        if (hint.measured()) {
            this.readNanos = nowNanos;
            this.everRead = true;
        } else {
            everRead = false;
            level.clear();
        }
        if (settling) {
            unpress();
            room = false;
            return Decision.NONE;
        }
        if (hint.measured()) {
            addLevel(hint.used());
            learn(nowNanos, LEVEL_READINGS);
        }
        for (CopyPace.Path path : CopyPace.Path.values()) {
            pressed.put(path, sharedTrouble(nowNanos, path) != null ? pressed.get(path) + 1 : 0);
        }
        Decision decision = decide(nowNanos);
        if (decision.change() != Change.NONE) {
            Copy changed = find(decision.key());
            begin(decision.change(), decision.key(), changed == null ? null : changed.path(),
                    changed == null ? 0 : changed.run(), nowNanos, decision.height());
        }
        return decision;
    }

    public synchronized PictureAdmission.Answer admit(long nowNanos, int taken, Wish wish, PictureAdmission.Room room) {
        // A first picture's safety net is its step-down; one that already fell through it waits for room instead.
        if (taken == 0 && !wish.returning()) {
            if (fresh(nowNanos) && reading.busy() && !room.everyCopyHeldBack()) {
                return refused(nowNanos, wish, PictureAdmission.Kind.CATCHING_UP, reading);
            }
            // A copy that just gave itself up on busy processors is evidence the next would too, until that settles.
            if (fresh(nowNanos) && reading.busy() && pending != null && !pending.settled) {
                return refused(nowNanos, wish, PictureAdmission.Kind.SETTLING, null);
            }
            return admitted(nowNanos, FULL, null, wish.path());
        }
        Wish asked = wish.known() ? wish : new Wish(perSecond(1080, Long.MAX_VALUE, FRAME_RATE), 1080, FRAME_RATE,
                0, wish.path(), wish.returning());
        if (pending != null && !pending.settled) return refused(nowNanos, asked, PictureAdmission.Kind.SETTLING, null);
        if (heldOutBefore && nowNanos - heldOutNanos < REST_AFTER_HOLD_OUT_NANOS) {
            return refused(nowNanos, asked, PictureAdmission.Kind.RESTING, reading);
        }
        if (!room.copiesHeldBack()) return refused(nowNanos, asked, PictureAdmission.Kind.COPY_BEHIND, null);
        // Without a processor figure the pictures decide: every copy keeps its margin before another starts.
        if (!fresh(nowNanos)) return admitted(nowNanos, FULL, ProcessorLoad.Reading.NONE, asked.path());
        if (level.isEmpty()) return refused(nowNanos, asked, PictureAdmission.Kind.SETTLING, null);
        double now = level();
        if (reading.busy() || pressed.get(asked.path()) > 0 || now >= BUSY) {
            return refused(nowNanos, asked, PictureAdmission.Kind.BUSY, reading);
        }
        double cost = cost(admitCosts.get(asked.path()), nowNanos, asked);
        for (int step : sizesFor(asked)) {
            if (now + cost * asked.pixelsAt(step) < BUSY) return admitted(nowNanos, step, reading, asked.path());
        }
        return refused(nowNanos, asked, PictureAdmission.Kind.NO_ROOM, reading);
    }

    private PictureAdmission.Answer refused(long nowNanos, Wish wish, PictureAdmission.Kind kind,
                                            ProcessorLoad.Reading reading) {
        waitingNanos = nowNanos;
        waitingFor = wish;
        waitingForRoom = kind == PictureAdmission.Kind.NO_ROOM;
        waiting = true;
        return new PictureAdmission.Answer(kind, reading);
    }

    public synchronized void outside(long nowNanos, Object key, int run) {
        Copy copy = find(key);
        begin(Change.OUTSIDE, key, copy == null ? null : copy.path(), run, nowNanos, 0);
    }

    // For an operator's panel: the last change the controller made, whether it is still settling, whether it rests.
    public record Status(Change last, boolean settling, boolean resting) {
    }

    public synchronized Status status(long nowNanos) {
        boolean settles = pending != null && !pending.settled;
        boolean rests = heldOutBefore && nowNanos - heldOutNanos < REST_AFTER_HOLD_OUT_NANOS;
        return new Status(pending == null ? Change.NONE : pending.change, settles, rests);
    }

    // Whether the controller, not the copy itself, answers for this one when it falls behind: it shares what it is
    // made with and the trouble is not its own.
    public synchronized boolean arbitrates(long nowNanos, Object key) {
        Copy copy = find(key);
        return copy != null && !ownProblem(copy, nowNanos);
    }

    // What the processor's copies cost, as learned or seeded.
    public synchronized double admitCost(long nowNanos) {
        return cost(admitCosts.get(CopyPace.Path.PROCESSOR), nowNanos, Wish.UNKNOWN);
    }

    public synchronized double resizeCost(long nowNanos) {
        return resizeCostAt(nowNanos, CopyPace.Path.PROCESSOR);
    }

    public double seedCost() {
        return seedPerPixel;
    }

    public double resizeSeedCost() {
        return resizeSeedPerPixel;
    }

    private PictureAdmission.Answer admitted(long nowNanos, int step, ProcessorLoad.Reading reading,
                                             CopyPace.Path path) {
        waiting = false;
        begin(Change.ADMIT, null, path, 0, nowNanos, step);
        return new PictureAdmission.Answer(PictureAdmission.Kind.ADMITTED, reading, step);
    }

    // Each path is weighed on its own: its trouble shrinks or holds out only its copies, a wait shrinks only the
    // waiting picture's path, and growth goes to the copy furthest below that can grow.
    private Decision decide(long nowNanos) {
        for (CopyPace.Path path : CopyPace.Path.values()) {
            if (pressed.get(path) < BEHIND_READINGS || sharedTrouble(nowNanos, path) == null) continue;
            Copy largest = largestShrinkable(path);
            if (largest != null) return new Decision(Change.SHRINK, largest.key(), largest.shrinkTo(), reading);
            Copy recent = mostRecentlyAdmitted(path);
            if (recent != null) return new Decision(Change.HOLD_OUT, recent.key(), FULL, reading);
        }
        if (waiting && nowNanos - waitingNanos <= WAITING_NANOS) {
            room = false;
            CopyPace.Path path = waitingFor.path();
            if (!waitingForRoom || pressed.get(path) > 0) return Decision.NONE;
            double cost = cost(admitCosts.get(path), nowNanos, waitingFor);
            if (level() + cost * waitingFor.pixelsAt(smallest()) < BUSY) return Decision.NONE;
            Copy largest = largestShrinkable(path);
            return largest == null ? Decision.NONE
                    : new Decision(Change.SHRINK, largest.key(), largest.shrinkTo(), reading);
        }
        waiting = false;
        if (growable(nowNanos, false) == null) {
            room = false;
            return Decision.NONE;
        }
        if (!room) {
            room = true;
            roomSinceNanos = nowNanos;
        }
        if (nowNanos - roomSinceNanos < ROOM_LASTS_NANOS) return Decision.NONE;
        Copy eligible = growable(nowNanos, true);
        if (eligible == null) return Decision.NONE;
        return new Decision(Change.GROW, eligible.key(), eligible.growTo(), reading);
    }

    // The conversion on this path furthest behind whose trouble comes of sharing what it is made with, if any.
    private Copy sharedTrouble(long nowNanos, CopyPace.Path path) {
        Copy worst = null;
        for (Copy copy : copies) {
            if (copy.path() != path || !copy.behind() || ownProblem(copy, nowNanos)) continue;
            if (worst == null || copy.frames().speed() < worst.frames().speed()) worst = copy;
        }
        return worst;
    }

    private boolean ownProblem(Copy copy, long nowNanos) {
        int sharing = 0;
        for (Copy other : copies) {
            if (other.path() == copy.path()) sharing++;
        }
        if (sharing < 2) return true;
        return copy.path() == CopyPace.Path.PROCESSOR && fresh(nowNanos) && reading.used() < SHARED_FROM;
    }

    private boolean everyCopyKeepsAhead(CopyPace.Path path) {
        for (Copy copy : copies) {
            if (copy.path() == path && !copy.heldBack()) return false;
        }
        return true;
    }

    // The copy furthest below what it wants whose growth fits, on a path not in trouble whose copies keep ahead.
    private Copy growable(long nowNanos, boolean eligibleOnly) {
        Copy furthest = null;
        double furthestRatio = 1;
        for (Copy copy : copies) {
            if (copy.growTo() == PictureSize.NO_STEP_UP || copy.pixelsPerSecond() <= 0) continue;
            Long shrank = shrunk.get(copy.key());
            if (eligibleOnly && shrank != null && nowNanos - shrank < GROW_AFTER_SHRINK_NANOS) continue;
            double ratio = (double) copy.wantedPixelsPerSecond() / copy.pixelsPerSecond();
            if (ratio <= furthestRatio || pressed.get(copy.path()) > 0) continue;
            if (!growthFits(copy, nowNanos) || !everyCopyKeepsAhead(copy.path())) continue;
            furthest = copy;
            furthestRatio = ratio;
        }
        return furthest;
    }

    private boolean growthFits(Copy copy, long nowNanos) {
        long[] failed = failedGrowth.get(copy.key());
        if (failed != null && nowNanos - failed[1] < FAILED_GROWTH_KEPT_NANOS
                && copy.reachedBy(copy.growTo()) >= failed[0]) {
            return false;
        }
        if (!fresh(nowNanos)) return true;
        long more = Math.max(0, copy.pixelsAt(copy.growTo()) - copy.pixelsPerSecond());
        return level() + resizeCostAt(nowNanos, copy.path()) * more < BUSY - GROW_MARGIN;
    }

    private Copy largestShrinkable(CopyPace.Path path) {
        Copy largest = null;
        for (Copy copy : copies) {
            if (copy.shrinkTo() <= 0 || path != null && copy.path() != path) continue;
            if (largest == null || copy.pixelsPerSecond() > largest.pixelsPerSecond()
                    || (copy.pixelsPerSecond() == largest.pixelsPerSecond()
                    && copy.admittedNanos() - largest.admittedNanos() > 0)) {
                largest = copy;
            }
        }
        return largest;
    }

    private Copy mostRecentlyAdmitted(CopyPace.Path path) {
        Copy recent = null;
        for (Copy copy : copies) {
            if (!copy.adjustable() || copy.path() != path) continue;
            if (recent == null || copy.admittedNanos() - recent.admittedNanos() > 0) recent = copy;
        }
        return recent;
    }

    private static int smallest() {
        return PictureSize.STEPS[PictureSize.STEPS.length - 1];
    }

    private static int[] sizesFor(Wish wish) {
        int[] sizes = new int[PictureSize.STEPS.length + 1];
        int count = 0;
        sizes[count++] = FULL;
        for (int step : PictureSize.STEPS) {
            if (step < wish.height() * PictureSize.MOST_OF_A_STEP) sizes[count++] = step;
        }
        int[] fitted = new int[count];
        System.arraycopy(sizes, 0, fitted, 0, count);
        return fitted;
    }

    private void begin(Change change, Object key, CopyPace.Path path, int run, long nowNanos, int height) {
        learn(nowNanos, 2);
        if (change == Change.HOLD_OUT) {
            heldOutBefore = true;
            heldOutNanos = nowNanos;
        }
        pending = new Pending(change, key, path, run, nowNanos, level.isEmpty() ? Double.NaN : level(),
                totalPixels(), keys());
        if (change == Change.GROW) {
            Copy copy = find(key);
            if (copy != null) grown.put(key, new long[] {copy.reachedBy(height), nowNanos});
        }
        if (change == Change.SHRINK || change == Change.OUTSIDE) {
            long[] up = grown.remove(key);
            if (up != null && nowNanos - up[1] < GROWTH_TRIAL_NANOS) {
                failedGrowth.put(key, new long[] {up[0], nowNanos});
            }
            shrunk.put(key, nowNanos);
        }
        level.clear();
        unpress();
        room = false;
    }

    private void unpress() {
        for (CopyPace.Path path : CopyPace.Path.values()) pressed.put(path, 0);
    }

    private boolean settling(long nowNanos, boolean filling) {
        if (pending == null || pending.settled) return false;
        long since = nowNanos - pending.atNanos;
        if (since < SETTLE_NANOS) return true;
        if (since < LONGEST_SETTLE_NANOS && (filling || !changedCopySettled(pending))) return true;
        pending.settled = true;
        level.clear();
        return true;
    }

    private boolean changedCopySettled(Pending change) {
        switch (change.change) {
            case ADMIT -> {
                for (Copy copy : copies) {
                    if (!change.keysBefore.contains(copy.key())) return copy.heldBack();
                }
                return false;
            }
            case HOLD_OUT -> {
                Copy copy = find(change.key);
                return copy == null || copy.run() != change.run;
            }
            default -> {
                Copy copy = find(change.key);
                return copy == null || (copy.run() != change.run && copy.heldBack());
            }
        }
    }

    private boolean filling(long nowNanos) {
        boolean filling = false;
        Map<Object, long[]> seen = new HashMap<>();
        for (Copy copy : copies) {
            long[] before = aheads.get(copy.key());
            long elapsed = before == null ? 0 : nowNanos - before[2];
            if (before == null || before[0] != copy.run() || elapsed <= 0) {
                filling = true;
            } else if ((copy.aheadMillis() - before[1]) * 1e9 / elapsed > FILLING_MILLIS_PER_SECOND) {
                filling = true;
            }
            seen.put(copy.key(), new long[] {copy.run(), copy.aheadMillis(), nowNanos});
        }
        aheads = seen;
        return filling;
    }

    private void learn(long nowNanos, int readings) {
        Pending change = pending;
        if (change == null || !change.settled || change.measured || level.size() < readings) return;
        change.measured = true;
        double after = level();
        if (Double.isNaN(change.loadBefore) || after >= SATURATED || change.loadBefore >= SATURATED) return;
        Set<Object> keysAfter = keys();
        boolean consistent = switch (change.change) {
            case ADMIT -> keysAfter.containsAll(change.keysBefore)
                    && keysAfter.size() == change.keysBefore.size() + 1;
            case HOLD_OUT -> !keysAfter.contains(change.key) && change.keysBefore.containsAll(keysAfter)
                    && keysAfter.size() == change.keysBefore.size() - 1;
            case SHRINK, GROW -> keysAfter.equals(change.keysBefore);
            default -> false;
        };
        if (!consistent) return;
        long pixels = totalPixels() - change.pixelsBefore;
        if (Math.abs(pixels) < LEAST_MEASURED_PIXELS) return;
        double perPixel = (after - change.loadBefore) / pixels;
        if (!(perPixel > 0) || change.path == null) return;
        perPixel = Math.max(seedPerPixel / 50, Math.min(seedPerPixel * 8, perPixel));
        Map<CopyPace.Path, ArrayDeque<double[]>> costs = change.change == Change.ADMIT
                || change.change == Change.HOLD_OUT ? admitCosts : resizeCosts;
        costs.get(change.path).addLast(new double[] {nowNanos, perPixel});
    }

    private double cost(ArrayDeque<double[]> costs, long nowNanos, Wish wish) {
        double most = measured(costs, nowNanos);
        if (most > 0) return most;
        return wish.seed() > 0 ? wish.seed() / 1e6 / processors : seedPerPixel;
    }

    private double resizeCostAt(long nowNanos, CopyPace.Path path) {
        double most = measured(resizeCosts.get(path), nowNanos);
        return most > 0 ? most : Math.min(resizeSeedPerPixel, cost(admitCosts.get(path), nowNanos, Wish.UNKNOWN));
    }

    private static double measured(ArrayDeque<double[]> costs, long nowNanos) {
        Iterator<double[]> it = costs.iterator();
        double most = -1;
        while (it.hasNext()) {
            double[] measured = it.next();
            if (nowNanos - (long) measured[0] > COST_KEPT_NANOS) {
                it.remove();
            } else {
                most = Math.max(most, measured[1]);
            }
        }
        return most;
    }

    private boolean fresh(long nowNanos) {
        return everRead && reading.measured() && nowNanos - readNanos <= STALE_NANOS;
    }

    private void addLevel(double used) {
        level.addLast(used);
        while (level.size() > LEVEL_READINGS) level.removeFirst();
    }

    private double level() {
        if (level.isEmpty()) return reading.measured() ? reading.used() : 0;
        double sum = 0;
        for (double used : level) sum += used;
        return sum / level.size();
    }

    private void forgetOldChanges(long nowNanos) {
        shrunk.values().removeIf(at -> nowNanos - at >= GROW_AFTER_SHRINK_NANOS);
        grown.values().removeIf(at -> nowNanos - at[1] >= GROWTH_TRIAL_NANOS);
        failedGrowth.values().removeIf(at -> nowNanos - at[1] >= FAILED_GROWTH_KEPT_NANOS);
    }

    private Copy find(Object key) {
        for (Copy copy : copies) {
            if (copy.key() == key) return copy;
        }
        return null;
    }

    private long totalPixels() {
        long total = 0;
        for (Copy copy : copies) total += copy.pixelsPerSecond();
        return total;
    }

    private Set<Object> keys() {
        Set<Object> keys = new HashSet<>();
        for (Copy copy : copies) keys.add(copy.key());
        return keys;
    }

    static long perSecond(int step, long wantedPixelsPerSecond, double frameRate) {
        if (step <= 0) return wantedPixelsPerSecond;
        double rate = frameRate > 0 ? frameRate : FRAME_RATE;
        return Math.min(wantedPixelsPerSecond, Math.round(PictureSize.pixelsAt(step, Long.MAX_VALUE) * rate));
    }
}
