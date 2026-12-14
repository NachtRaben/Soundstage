package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.audio.link.MemberSource;
import com.nachtraben.soundstage.core.PlayedLevel;
import com.nachtraben.soundstage.core.SpeakerAcoustics;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.link.AudienceHold;
import com.nachtraben.soundstage.core.link.DeliveryBound;
import com.nachtraben.soundstage.core.link.MemberBoxes;
import com.nachtraben.soundstage.core.link.MemberEntry;
import com.nachtraben.soundstage.core.link.MemberTable;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

// A playing receiver's hearers, within its bound and margin of its nearest member and admitted by their voice slots,
// and its screens' viewers. The bound and boxes are rebuilt only on a change; a recheck costs a distance per player.
public final class ReceiverAudience<P> {
    public static final double SCREEN_RANGE = 128.0;
    public static final int RECHECK_TICKS = 4;

    public interface Places<P> extends Predicate<P> {
        double x(P listener);

        double y(P listener);

        double z(P listener);
    }

    private final MemberSource source;
    private final Places<P> places;
    // Built from the sound model in use; a new model rebuilds it and declares the members into it again.
    private DeliveryBound bound = new DeliveryBound(AcousticsData.current());
    private AcousticsData boundFrom = AcousticsData.current();
    private final MemberBoxes speakers = new MemberBoxes();
    private final MemberBoxes screens = new MemberBoxes();
    private final AudienceHold<P> hearers = new AudienceHold<>();
    private final AudienceHold<P> viewers = new AudienceHold<>();
    private Set<P> admitted = Set.of();
    private MemberTable.Snapshot seen;
    private MemberTable.Snapshot placed;
    private int volume = Integer.MIN_VALUE;
    private int limit = Integer.MIN_VALUE;
    private double night = Double.NaN;
    private int crossover = Integer.MIN_VALUE;
    private int lift = Integer.MIN_VALUE;
    private double reach;
    // What the receiver's stream plays over 100% (PlayedLevel's steps), as its encoder last measured it.
    private volatile int liftSteps;

    public ReceiverAudience(MemberSource source, Places<P> places) {
        this.source = source;
        this.places = places;
    }

    public MemberSource source() {
        return source;
    }

    // The encoder's thread tells it what its stream plays over 100%, which the bound and the speakers' settings take.
    public void lift(int steps) {
        liftSteps = steps;
    }

    public int liftSteps() {
        return liftSteps;
    }

    public Set<P> hearers() {
        return hearers.view();
    }

    public Set<P> viewers() {
        return viewers.view();
    }

    // How far from the nearest member the sound is sent, before the margin.
    public double reach() {
        return reach;
    }

    // Whether a receiver is rechecked on this tick: never while idle, at once when it starts playing, then every
    // RECHECK_TICKS, spread by position so receivers take turns.
    public static boolean due(boolean playing, boolean wasPlaying, long tick, long packedPos) {
        if (!playing) return false;
        return !wasPlaying || Math.floorMod(tick + packedPos, RECHECK_TICKS) == 0;
    }

    public void clear() {
        hearers.clear();
        viewers.clear();
        admitted = Set.of();
    }

    // How far over the floors with no weather a listener here hears the receiver, as the bound has it at the nearest
    // member; NaN outside the bound and its margin, where the sound is not sent at all.
    public double heardDb(P listener) {
        double d = Math.sqrt(speakers.distanceSq(places.x(listener), places.y(listener), places.z(listener)));
        return d <= reach + bound.marginBlocks() ? bound.heardDb(d) : Double.NaN;
    }

    // Where its speakers stand, for the control rule: the layout the rechecks keep, laid out again here only when its
    // members changed while it was not playing.
    public MemberBoxes speakerBoxes() {
        MemberTable.Snapshot now = source.snapshot();
        if (now != placed || source.moves()) place(now.members());
        return speakers;
    }

    // The speakers a listener's engine would voice for it.
    public int voices() {
        return bound.count();
    }

    // The listeners whose voice slots take this receiver; each joins at once, and one left out leaves when its hold
    // runs out.
    public void admit(Set<P> listeners, long tick) {
        admitted = listeners;
        for (P listener : listeners) hearers.pass(listener, tick);
        hearers.prune(tick, places);
    }

    // night is the level's time of day (WorldNight), which the client's planner reads too; crossoverHz the receiver's.
    public void recheck(long tick, List<? extends P> present, int volumePercent, int limitBlocks, double night,
                        int crossoverHz) {
        refresh(volumePercent, limitBlocks, night, crossoverHz);
        double soundRadius = reach + bound.marginBlocks();
        boolean hasScreens = screens.boxes() > 0;
        for (int i = 0; i < present.size(); i++) {
            P listener = present.get(i);
            double x = places.x(listener), y = places.y(listener), z = places.z(listener);
            if (admitted.contains(listener) && speakers.within(x, y, z, soundRadius)) hearers.pass(listener, tick);
            if (hasScreens && screens.within(x, y, z, SCREEN_RANGE)) viewers.pass(listener, tick);
        }
        hearers.prune(tick, places);
        viewers.prune(tick, places);
    }

    private void refresh(int volumePercent, int limitBlocks, double nightNow, int crossoverHz) {
        MemberTable.Snapshot now = source.snapshot();
        boolean membersChanged = now != seen;
        AcousticsData model = AcousticsData.current();
        boolean modelChanged = model != boundFrom;
        if (modelChanged) {
            bound = new DeliveryBound(model);
            boundFrom = model;
        }
        int liftNow = liftSteps;
        if (membersChanged || modelChanged || volumePercent != volume || liftNow != lift || limitBlocks != limit
                || nightNow != night || crossoverHz != crossover) {
            if (membersChanged || modelChanged) declare(now.members());
            bound.crossover(crossoverHz);
            reach = bound.blocks(volumePercent, PlayedLevel.db(liftNow), limitBlocks, nightNow);
            volume = volumePercent;
            lift = liftNow;
            limit = limitBlocks;
            night = nightNow;
            crossover = crossoverHz;
        }
        if (membersChanged || source.moves()) place(now.members());
        seen = now;
    }

    // The validated speakers and bars, each from its own block as the client's copy takes them; screens add nothing.
    private void declare(List<MemberEntry> members) {
        bound.clear();
        for (int i = 0; i < members.size(); i++) {
            MemberEntry entry = members.get(i);
            if (!entry.audio() || !entry.validated()) continue;
            long pos = entry.pos();
            bound.add(SpeakerAcoustics.named(entry.kind()), entry.trim(), entry.channel(), entry.delayFrames(),
                    entry.placement(), BlockPos.getX(pos) + 0.5, BlockPos.getY(pos) + 0.5, BlockPos.getZ(pos) + 0.5);
        }
    }

    private void place(List<MemberEntry> members) {
        placed = source.snapshot();
        speakers.clear();
        screens.clear();
        for (int i = 0; i < members.size(); i++) {
            MemberEntry entry = members.get(i);
            if (!entry.validated()) continue;
            long at = source.soundsFrom(entry);
            MemberBoxes boxes = entry.audio() ? speakers : screens;
            boxes.add(BlockPos.getX(at), BlockPos.getY(at), BlockPos.getZ(at));
        }
        speakers.finish();
        screens.finish();
    }
}
