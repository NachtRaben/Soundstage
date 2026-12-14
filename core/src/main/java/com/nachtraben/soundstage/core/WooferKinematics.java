package com.nachtraben.soundstage.core;

public final class WooferKinematics {
    private WooferKinematics() {}

    public static final float MAX_TRAVEL = 0.050f;
    public static final float FLANGE_OUTER_HALF = 0.482f;
    public static final float FRAME_OPENING_HALF = 0.430f;
    public static final float SURROUND_OUTER_HALF = 0.438f;
    public static final float CONE_THROAT_RADIUS = 0.130f;
    public static final float CONE_OUTER_RADIUS = 0.345f;
    public static final float DIAPHRAGM_THICKNESS = 0.008f;
    public static final float SPIDER_FOLD_AMPLITUDE = 0.017f;
    public static final float SPIDER_FOLDS = 7.0f;
    public static final float FORMER_RADIUS = 0.125f;
    public static final float COIL_RADIUS = 0.138f;
    public static final float TOP_PLATE_GAP_RADIUS = 0.150f;
    public static final float POLE_RADIUS = 0.112f;
    public static final float SPIDER_INNER_RADIUS = 0.133f;
    public static final float SPIDER_COLLAR_OUTER_RADIUS = 0.145f;
    public static final float SPIDER_OUTER_RADIUS = 0.415f;
    public static final float SPIDER_LANDING_INNER_RADIUS = 0.402f;
    public static final float MAGNET_RADIUS = 0.345f;
    public static final float PLATE_RADIUS = 0.360f;
    public static final float TOP_PLATE_FRONT_OFFSET = -0.025f;
    public static final float TOP_PLATE_BACK_OFFSET = 0.030f;
    public static final float SURROUND_OUTER_Z = -0.400f;
    public static final float CONE_REST_OUTER_Z = -0.425f;
    public static final float SURROUND_REST_SAG = 0.030f;
    public static final float SPIDER_SPAN = SPIDER_OUTER_RADIUS - SPIDER_INNER_RADIUS;
    public static final float OUTLINE_STRAIGHT = 0.76f;
    public static final float SOFT_LIMIT_KNEE = 0.82f;
    public static final int SPIDER_CODE = 1;
    public static final int SURROUND_CODE_BASE = 1000;
    public static final int ROUND_SURROUND_CODE_BASE = 3000;
    public static final int SURROUND_CODE_STEPS = 1000;
    public static final float REST_THETA = restRollTheta();
    public static final float REST_RADIUS = restRollRadius();
    public static final float SURROUND_LENGTH = restRollLength();
    public static final float REST_U_R = (CONE_OUTER_RADIUS - SURROUND_OUTER_HALF) / restChord();
    public static final float REST_U_Z = (CONE_REST_OUTER_Z - SURROUND_OUTER_Z) / restChord();
    public static final float REST_P_R = -REST_U_Z;
    public static final float REST_P_Z = REST_U_R;
    public static final float REST_CENTRE_R = SURROUND_OUTER_HALF
            + (CONE_OUTER_RADIUS - SURROUND_OUTER_HALF) * 0.5f - REST_P_R * REST_RADIUS * (float) Math.cos(REST_THETA);
    public static final float REST_CENTRE_Z = SURROUND_OUTER_Z
            + (CONE_REST_OUTER_Z - SURROUND_OUTER_Z) * 0.5f - REST_P_Z * REST_RADIUS * (float) Math.cos(REST_THETA);

    // How far past Xmax any driver goes, as a share of its Xmax: the same for all, so each stops by its own travel.
    public static final float TRAVEL_LIMIT = 1f / SOFT_LIMIT_KNEE;

    // A cone's travel as a share of its Xmax, held by its suspension: linear to Xmax, then stiffening to the limit.
    public static float heldTravel(float travel) {
        return softLimit(travel / TRAVEL_LIMIT) * TRAVEL_LIMIT;
    }

    // The drawn excursion of a cone at a share of its held travel, drawn `stroke` of the full drawn travel at Xmax. The
    // player's own gain is the only multiplier; only past the drawn model's own room does it ease.
    public static float drawnExcursion(float travel, float playerGain, float stroke) {
        if (!(stroke > 0f)) return 0f;
        return softLimit(travel * playerGain * stroke);
    }

    // Smooth mechanical suspension stop: linear through the working stroke, asymptotically approaching +/-1.
    public static float softLimit(float value) {
        return softLimit(value, SOFT_LIMIT_KNEE);
    }

    public static float softLimit(float value, float knee) {
        if (!Float.isFinite(value)) return 0f;
        float abs = Math.abs(value);
        if (abs <= knee) return value;
        float span = 1.0f - knee;
        float limited = knee + span * (float) Math.tanh((abs - knee) / span);
        return value < 0f ? -limited : limited;
    }

    private static float restChord() {
        float dr = CONE_OUTER_RADIUS - SURROUND_OUTER_HALF, dz = CONE_REST_OUTER_Z - SURROUND_OUTER_Z;
        return (float) Math.sqrt(dr * dr + dz * dz);
    }

    private static float restRollTheta() {
        return 2f * (float) Math.atan(2f * SURROUND_REST_SAG / restChord());
    }

    private static float restRollRadius() {
        return restChord() / (2f * (float) Math.sin(REST_THETA));
    }

    private static float restRollLength() {
        return restChord() * REST_THETA / (float) Math.sin(REST_THETA);
    }

    public static int surroundCode(float s) {
        return SURROUND_CODE_BASE + Math.round(Math.max(0f, Math.min(1f, s)) * SURROUND_CODE_STEPS);
    }

    public static int roundSurroundCode(float s) {
        return ROUND_SURROUND_CODE_BASE + Math.round(Math.max(0f, Math.min(1f, s)) * SURROUND_CODE_STEPS);
    }

    // Low 16 bits carry an approximate linear weight for shadow passes; high 16 bits carry the exact arc parameter.
    public static int surroundOverlay(float s) {
        float clamped = Math.max(0f, Math.min(1f, s));
        return Math.round(clamped * 255f) | (surroundCode(clamped) << 16);
    }

    public static int roundSurroundOverlay(float s) {
        float clamped = Math.max(0f, Math.min(1f, s));
        return Math.round(clamped * 255f) | (roundSurroundCode(clamped) << 16);
    }

    // The surround roll as a circular arc of fixed length from the fixed outer edge to the cone's edge, in (radius, z).
    public static final class Roll {
        private float ar, az, ur, uz, pr, pz, cr, cz, radius, theta, chordR, chordZ;
        private boolean straight;

        public Roll set(float moving) {
            ar = SURROUND_OUTER_HALF;
            az = SURROUND_OUTER_Z;
            chordR = CONE_OUTER_RADIUS - ar;
            chordZ = CONE_REST_OUTER_Z + moving - az;
            float chord = (float) Math.sqrt(chordR * chordR + chordZ * chordZ);
            ur = chordR / chord;
            uz = chordZ / chord;
            pr = -uz;
            pz = ur;
            float k = chord / SURROUND_LENGTH;
            straight = k >= 0.9999f;
            if (straight) return this;
            theta = solveHalfAngle(k);
            radius = chord / (2f * (float) Math.sin(theta));
            float offset = radius * (float) Math.cos(theta);
            cr = ar + chordR * 0.5f - pr * offset;
            cz = az + chordZ * 0.5f - pz * offset;
            return this;
        }

        public void at(float s, float[] out) {
            if (straight) {
                out[0] = ar + chordR * s;
                out[1] = az + chordZ * s;
                out[2] = pr;
                out[3] = pz;
                return;
            }
            float phi = theta * (2f * s - 1f);
            float sin = (float) Math.sin(phi), cos = (float) Math.cos(phi);
            float nr = sin * ur + cos * pr, nz = sin * uz + cos * pz;
            out[0] = cr + radius * nr;
            out[1] = cz + radius * nz;
            out[2] = nr;
            out[3] = nz;
        }
    }

    static float solveHalfAngle(float k) {
        float t = (float) Math.sqrt(6f * (1f - k));
        for (int i = 0; i < 5; i++) {
            float sin = (float) Math.sin(t), cos = (float) Math.cos(t);
            float f = sin / t - k;
            float df = (t * cos - sin) / (t * t);
            t = Math.max(1e-3f, Math.min(3.1f, t - f / df));
        }
        return t;
    }

    public static void outlineNormal(float x, float y, float halfExtent, float[] out) {
        float edge = OUTLINE_STRAIGHT * halfExtent;
        float dx = x - Math.max(-edge, Math.min(edge, x));
        float dy = y - Math.max(-edge, Math.min(edge, y));
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length < 1e-6f) {
            length = (float) Math.sqrt(x * x + y * y);
            dx = x;
            dy = y;
        }
        out[0] = length < 1e-6f ? 0f : dx / length;
        out[1] = length < 1e-6f ? 0f : dy / length;
    }

    // Moves one rest vertex of a driver's moving parts to a displacement; the vertex shaders do the same per vertex.
    public static final class Deformer {
        private static final float[] REST = restTable();
        private final Roll live = new Roll();
        private final float[] livePoints = new float[(SURROUND_CODE_STEPS + 1) * 4];
        private final int[] liveStamps = new int[SURROUND_CODE_STEPS + 1];
        private final float[] point = new float[4];
        private final float[] outline = new float[2];
        private float moving;
        private int stamp;

        private static float[] restTable() {
            Roll roll = new Roll().set(0f);
            float[] table = new float[(SURROUND_CODE_STEPS + 1) * 4];
            float[] point = new float[4];
            for (int i = 0; i <= SURROUND_CODE_STEPS; i++) {
                roll.at(i / (float) SURROUND_CODE_STEPS, point);
                System.arraycopy(point, 0, table, i * 4, 4);
            }
            return table;
        }

        public Deformer set(float moving) {
            this.moving = moving;
            live.set(moving);
            stamp++;
            return this;
        }

        public void apply(float x, float y, float z, float nx, float ny, float nz, int weight, int code, float[] out) {
            if (Math.abs(moving) < 1e-6f) {
                out[0] = x;
                out[1] = y;
                out[2] = z;
                out[3] = nx;
                out[4] = ny;
                out[5] = nz;
                return;
            }
            if (code >= SURROUND_CODE_BASE) {
                boolean circular = code >= ROUND_SURROUND_CODE_BASE;
                int step = Math.min(code - (circular ? ROUND_SURROUND_CODE_BASE : SURROUND_CODE_BASE),
                        SURROUND_CODE_STEPS);
                int at = step * 4;
                if (liveStamps[step] != stamp) {
                    live.at(step / (float) SURROUND_CODE_STEPS, point);
                    System.arraycopy(point, 0, livePoints, at, 4);
                    liveStamps[step] = stamp;
                }
                float restR = REST[at], scale = livePoints[at] / restR;
                if (circular) {
                    float planar = (float) Math.sqrt(x * x + y * y);
                    outline[0] = planar < 1e-6f ? 0f : x / planar;
                    outline[1] = planar < 1e-6f ? 0f : y / planar;
                } else {
                    outlineNormal(x, y, restR, outline);
                }
                float tx = -outline[1], ty = outline[0];
                float ribSin = nx * tx + ny * ty;
                float ribSlope = ribSin / (float) Math.sqrt(Math.max(1e-4f, 1f - ribSin * ribSin));
                float side = nz > 0f ? -1f : 1f;
                out[0] = x * scale;
                out[1] = y * scale;
                out[2] = z + livePoints[at + 1] - REST[at + 1];
                float outNx = side * outline[0] * livePoints[at + 2] + tx * ribSlope;
                float outNy = side * outline[1] * livePoints[at + 2] + ty * ribSlope;
                float outNz = side * livePoints[at + 3];
                float len = (float) Math.sqrt(outNx * outNx + outNy * outNy + outNz * outNz);
                if (len > 1e-6f) {
                    outNx /= len;
                    outNy /= len;
                    outNz /= len;
                }
                out[3] = outNx;
                out[4] = outNy;
                out[5] = outNz;
                return;
            }
            out[0] = x;
            out[1] = y;
            out[2] = z + weight / 255f * moving;
            if (code == SPIDER_CODE && Math.abs(nz) > 1e-4f) {
                float planar = (float) Math.sqrt(x * x + y * y);
                float cx = planar < 1e-6f ? 0f : x / planar, cy = planar < 1e-6f ? 0f : y / planar;
                float slope = -(nx * cx + ny * cy) / nz - moving / SPIDER_SPAN;
                float length = (float) Math.sqrt(slope * slope + 1f);
                float side = nz > 0f ? -1f : 1f;
                out[3] = side * slope * cx / length;
                out[4] = side * slope * cy / length;
                out[5] = -side / length;
                return;
            }
            out[3] = nx;
            out[4] = ny;
            out[5] = nz;
        }
    }

    public record Pose(
            float displacement,
            float frameZ,
            float surroundOuterZ,
            float surroundInnerZ,
            float coneOuterZ,
            float coneInnerZ,
            float dustCenterZ,
            float formerFrontZ,
            float formerBackZ,
            float coilFrontZ,
            float coilBackZ,
            float spiderOuterZ,
            float spiderInnerZ,
            float magnetFrontZ,
            float magnetBackZ) {
    }

    public static float coneBackZ(Pose pose, float radius) {
        float t = (CONE_OUTER_RADIUS - radius) / (CONE_OUTER_RADIUS - CONE_THROAT_RADIUS);
        t = Math.max(0.0f, Math.min(1.0f, t));
        return pose.coneOuterZ() + (pose.coneInnerZ() - pose.coneOuterZ()) * t + DIAPHRAGM_THICKNESS;
    }

    public static float spiderFrontZ(Pose pose, float radius) {
        float t = (radius - SPIDER_INNER_RADIUS) / (SPIDER_OUTER_RADIUS - SPIDER_INNER_RADIUS);
        t = Math.max(0.0f, Math.min(1.0f, t));
        return pose.spiderInnerZ() + (pose.spiderOuterZ() - pose.spiderInnerZ()) * t - SPIDER_FOLD_AMPLITUDE;
    }

    public static Pose atExcursion(float excursion) {
        return atDisplacement(displacement(excursion));
    }

    public static float displacement(float excursion) {
        float clamped = Math.max(-1.0f, Math.min(1.0f, excursion));
        return -clamped * MAX_TRAVEL;
    }

    public static Pose atDisplacement(float moving) {
        return new Pose(
                moving,
                -0.405f,
                SURROUND_OUTER_Z,
                CONE_REST_OUTER_Z + moving,
                CONE_REST_OUTER_Z + moving,
                -0.300f + moving,
                -0.336f + moving,
                -0.290f + moving,
                -0.050f + moving,
                -0.140f + moving,
                -0.060f + moving,
                -0.200f,
                -0.205f + moving,
                -0.095f,
                 0.205f);
    }
}
