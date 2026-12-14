package com.nachtraben.soundstage.client.render;

import com.nachtraben.soundstage.client.audio.ClientSpeaker;
import com.nachtraben.soundstage.core.DrawnCones;
import com.nachtraben.soundstage.core.SpeakerAcoustics;
import com.nachtraben.soundstage.core.WooferKinematics;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.model.KindSpec;

import java.util.IdentityHashMap;
import java.util.Map;

// Each moving part's drawn stroke per unit of its real cone's travel, once per design and kind (DrawnCones holds the
// law): front cones, throat, cardioid rear, side radiator and the trim's parts. Render thread only.
final class CabinetMotion {
    // The cone and surround both carry air; a driver's effective radius lies about midway across its surround.
    static final float EFFECTIVE_RADIUS_UNITS =
            (WooferKinematics.CONE_OUTER_RADIUS + WooferKinematics.SURROUND_OUTER_HALF) * 0.5f;
    private static final float FLANGE_DIAMETER_UNITS = 2f * WooferKinematics.FLANGE_OUTER_HALF;
    private static final float IDLE_EXCURSION_DEADBAND = 5.0e-4f;

    final KindSpec kind;
    final AcousticsData data;
    // Per driver of the design, 0 for one that does not move.
    final float[] front;
    final float throat;
    final float rear;
    final float sideRadiator;
    final float trim;
    final boolean trimRadiates;
    final double rearDelayFrames;
    // The farthest any part moves at its cone's Xmax, in blocks.
    final double strokeBlocks;
    private final float largestFront;

    private CabinetMotion(KindSpec kind, AcousticsData data, float[] front, float throat, float rear,
                          float sideRadiator, float trim, boolean trimRadiates, double rearDelayFrames,
                          double strokeBlocks) {
        this.kind = kind;
        this.data = data;
        this.front = front;
        this.throat = throat;
        this.rear = rear;
        this.sideRadiator = sideRadiator;
        this.trim = trim;
        this.trimRadiates = trimRadiates;
        this.rearDelayFrames = rearDelayFrames;
        this.strokeBlocks = strokeBlocks;
        float largest = Math.max(throat, trimRadiates ? 0f : trim);
        for (float f : front) largest = Math.max(largest, f);
        this.largestFront = largest;
    }

    private static final Map<CabinetDesign, CabinetMotion> BY_DESIGN = new IdentityHashMap<>();

    static CabinetMotion of(CabinetDesign design, SpeakerAcoustics acoustics) {
        AcousticsData data = AcousticsData.current();
        KindSpec kind = data.kinds().of(acoustics);
        CabinetMotion held = BY_DESIGN.get(design);
        if (held != null && held.kind == kind && held.data == data) return held;
        CabinetMotion built = build(design, kind, data);
        BY_DESIGN.put(design, built);
        return built;
    }

    private static CabinetMotion party;

    // The party box draws one woofer of its own, outside any design.
    static CabinetMotion single(float diameterPx, SpeakerAcoustics acoustics) {
        AcousticsData data = AcousticsData.current();
        KindSpec kind = data.kinds().of(acoustics);
        CabinetMotion held = party;
        if (held != null && held.kind == kind && held.data == data) return held;
        float[] d = new float[1];
        DrawnCones.displacements(kind.driver.strokeOfFrame(), kind.driver.count(), new float[]{diameterPx}, 1, d);
        float stroke = DrawnCones.stroke(d[0], diameterPx / FLANGE_DIAMETER_UNITS);
        party = new CabinetMotion(kind, data, new float[]{stroke}, 0f, 0f, 0f, 0f, false, 0.0, d[0] / 16.0);
        return party;
    }

    private static CabinetMotion build(CabinetDesign design, KindSpec kind, AcousticsData data) {
        CabinetTrim trim = design.trim();
        DriverRenderer.Driver[] drivers = design.drivers();
        int elements = trim.elementsPerBlock();
        // Every drawn cone the speaker stands for, its diameter as the flange's: the front cones in each element,
        // then a throat, a rear and a trim's own cone.
        float[] diameters = new float[drivers.length * elements + 3];
        int count = 0;
        for (int e = 0; e < elements; e++) {
            for (DriverRenderer.Driver d : drivers) if (d.isMoving()) diameters[count++] = d.size();
        }
        int firstExtra = count;
        CabinetDesign.RecessedDriver throatDriver = design.throatDriver();
        if (throatDriver != null) diameters[count++] = throatDriver.driver().size();
        if (design.rearDriver() != null) diameters[count++] = design.rearDriver().size();
        boolean trimRadiates = trim.ownRadiatorAreaPx() > 0f;
        if (trim.ownConePx() > 0f) diameters[count++] = trim.ownConePx();
        int modelled = kind.driver.count() * design.speakersDrawn();
        float[] displacement = new float[count];
        DrawnCones.displacements(kind.driver.strokeOfFrame(), modelled, diameters, count, displacement);

        float[] front = new float[drivers.length];
        float largest = 0f;
        int at = 0;
        for (int i = 0; i < drivers.length; i++) {
            if (!drivers[i].isMoving()) continue;
            front[i] = DrawnCones.stroke(displacement[at], drivers[i].size() / FLANGE_DIAMETER_UNITS);
            largest = Math.max(largest, displacement[at]);
            at++;
        }
        at = firstExtra;
        float throat = 0f;
        if (throatDriver != null) {
            throat = DrawnCones.stroke(displacement[at], throatDriver.driver().size() / FLANGE_DIAMETER_UNITS);
            largest = Math.max(largest, displacement[at++]);
        }
        float rear = 0f;
        if (design.rearDriver() != null) {
            rear = DrawnCones.stroke(displacement[at], design.rearDriver().size() / FLANGE_DIAMETER_UNITS);
            largest = Math.max(largest, displacement[at++]);
        }
        float trimStroke = 0f;
        if (trim.ownConePx() > 0f) {
            trimStroke = DrawnCones.stroke(displacement[at], trim.ownUnitPx());
            largest = Math.max(largest, displacement[at]);
        }

        // A radiator's trace is its travel per unit of cone area over its own: drawn at the cones' drawn scale, with
        // the drawn cones' area against the drawn radiator's.
        double meanSquare = 0.0;
        for (int i = 0; i < count; i++) meanSquare += (double) diameters[i] * diameters[i];
        double meanDiameter = count == 0 ? 0.0 : Math.sqrt(meanSquare / count);
        double coneArea = modelled * Math.PI
                * Math.pow(EFFECTIVE_RADIUS_UNITS * meanDiameter / FLANGE_DIAMETER_UNITS, 2.0);
        double perRadiator = kind.driver.strokeOfFrame() * meanDiameter;
        float sideRadiator = 0f;
        CabinetRenderer.SideCutout side = design.sideRadiator();
        if (side != null) {
            double unitPx = 16.0 * CabinetRenderer.passiveScale(side.radius());
            double radiatorArea = Math.PI * Math.pow(EFFECTIVE_RADIUS_UNITS * unitPx, 2.0);
            double d = perRadiator * coneArea / radiatorArea;
            sideRadiator = DrawnCones.stroke(d, unitPx);
            largest = (float) Math.max(largest, d);
        }
        if (trimRadiates) {
            double d = perRadiator * coneArea / trim.ownRadiatorAreaPx();
            trimStroke = DrawnCones.stroke(d, trim.ownUnitPx());
            largest = (float) Math.max(largest, d);
        }

        double rearDelay = 0.0;
        if (design.rearDriver() != null) {
            double depthMetres = (design.layout().z1() - design.layout().z0()) / 16.0;
            rearDelay = DrawnCones.rearDelayFrames(depthMetres, data.soundSpeed());
        }
        return new CabinetMotion(kind, data, front, throat, rear, sideRadiator, trimStroke, trimRadiates, rearDelay,
                largest / 16.0);
    }

    // One part's drawn excursion: its travel, a share of its cone's Xmax, at the part's stroke.
    static float drawn(float travel, float stroke) {
        return WooferKinematics.drawnExcursion(travel, 1f, stroke);
    }

    // Whether any part moves visibly at these travels (ClientSpeaker's MOTION_ order).
    boolean moving(float[] travel) {
        float front = Math.abs(travel[ClientSpeaker.MOTION_FRONT]) * largestFront;
        float back = Math.abs(travel[ClientSpeaker.MOTION_REAR]) * rear;
        float radiator = Math.abs(travel[ClientSpeaker.MOTION_RADIATOR])
                * Math.max(sideRadiator, trimRadiates ? trim : 0f);
        return Math.max(front, Math.max(back, radiator)) >= IDLE_EXCURSION_DEADBAND;
    }
}
