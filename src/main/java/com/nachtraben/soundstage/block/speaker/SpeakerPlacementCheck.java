package com.nachtraben.soundstage.block.speaker;

import com.nachtraben.soundstage.core.acoustics.Aim;
import com.nachtraben.soundstage.core.acoustics.model.KindSpec;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.model.Outlet;
import com.nachtraben.soundstage.core.acoustics.model.Placement;
import com.nachtraben.soundstage.network.Coalescer;
import com.nachtraben.soundstage.network.SpeakerSettingsS2CPacket;
import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.platform.block.FaceCoverage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

// Server-thread measurement of a speaker's boundary planes, front muffling and port choke across every block its
// cabinet occupies, coalesced to one check per speaker per tick and never loading a chunk.
public final class SpeakerPlacementCheck {

    public static final int RETRY_TICKS = 20;
    // A speaker's measured placement changes at once, then at most once a second.
    static final int WINDOW_TICKS = 20;

    // Minimum face share a partial block must cover to choke an outlet; excludes thin panes and fences.
    private static final double PORT_CHOKE_COVERAGE = 0.5;
    // Subwoofers stop 0.05-0.2 px shy of their block face to avoid z-fighting; still close enough to choke a port.
    private static final double SPEAKER_FLUSH_EPS = 0.25 / 16.0;

    private static final Direction[] VERTICAL_RUN = {Direction.UP, Direction.DOWN};
    private static final Direction[] HORIZONTAL_RUN = {Direction.NORTH, Direction.SOUTH, Direction.WEST,
            Direction.EAST};

    public record Result(int packed, boolean dirty) {}

    private record Target(ServerLevel level, BlockPos pos) {}

    private static final Coalescer<Target> PENDING = new Coalescer<>();

    private SpeakerPlacementCheck() {}

    public static void schedule(@Nullable Level level, BlockPos pos) {
        if (level instanceof ServerLevel serverLevel) {
            PENDING.add(new Target(serverLevel, pos.immutable()));
        }
    }

    // A neighbour change against one block of a soundbar or line-array run affects every speaker in that run.
    public static void scheduleWithRun(@Nullable Level level, BlockPos pos, BlockState state) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        schedule(serverLevel, pos);
        if (!(state.getBlock() instanceof SpeakerBlock block) || block.kind().runGroupSize() <= 1) return;
        SpeakerKind kind = block.kind();
        Direction axis = kind.run().next(state.getValue(AbstractSpeakerBlock.ROTATION));
        if (axis == null) return;
        scheduleAlong(serverLevel, pos, kind, axis);
        scheduleAlong(serverLevel, pos, kind, axis.getOpposite());
    }

    public static void runChanged(SpeakerBlockEntity speaker) {
        if (!(speaker.getLevel() instanceof ServerLevel serverLevel)) return;
        SpeakerKind kind = speaker.kind();
        if (kind.runGroupSize() <= 1) return;
        speaker.forgetRun();
        Direction[] dirs = kind.run().hangs() ? VERTICAL_RUN : HORIZONTAL_RUN;
        BlockPos origin = speaker.getBlockPos();
        for (Direction dir : dirs) {
            for (int k = 1; k <= BlockRun.SCAN_LIMIT; k++) {
                BlockPos at = origin.relative(dir, k);
                if (!(WorldAccess.existingBlockEntity(serverLevel, at) instanceof SpeakerBlockEntity other)
                        || other.kind() != kind) {
                    break;
                }
                other.forgetRun();
                schedule(serverLevel, at);
            }
        }
    }

    public static void flush() {
        for (Target target : PENDING.drain()) {
            check(target.level(), target.pos());
        }
    }

    public static void forgetAll() {
        PENDING.clear();
    }

    public static void check(ServerLevel level, BlockPos pos) {
        if (!(WorldAccess.existingBlockEntity(level, pos) instanceof SpeakerBlockEntity speaker)
                || speaker.isRemoved()) {
            return;
        }
        Result result = measure(level, speaker);
        speaker.applyMeasuredPlacement(result.packed(), result.dirty(), level.getGameTime());
    }

    public static Result measure(ServerLevel level, SpeakerBlockEntity speaker) {
        BlockState state = speaker.getBlockState();
        if (!(state.getBlock() instanceof SpeakerBlock block)) return new Result(Placement.UNMEASURED, false);
        SpeakerKind kind = block.kind();
        // The measurement is saved with the speaker, so it never takes a tuning held only in memory.
        AcousticsData data = AcousticsData.defaults();
        KindSpec spec = data.kinds().of(kind.acoustics());
        SpeakerMount mount = AbstractSpeakerBlock.mountOf(state);
        boolean mirrored = speaker.isMirrored();

        boolean[] dirty = {false};
        List<BlockPos> occupied = occupiedBlocks(level, speaker.getBlockPos(), state, kind, dirty);

        SpeakerSettingsS2CPacket.Placement aim = SpeakerPlacement.of(speaker);
        Direction firing = nearestDirection(Aim.dirX(aim.yawStep(), aim.pitchStep()),
                Aim.dirY(aim.pitchStep()), Aim.dirZ(aim.yawStep(), aim.pitchStep()));
        Direction horizontal = nearestHorizontal(aim.yawStep());

        int planes = 0;
        double frontCoverageSum = 0.0;
        int frontFaceCount = 0;
        boolean portBlocked = false;

        for (int i = 0; i < occupied.size(); i++) {
            BlockPos cell = occupied.get(i);
            for (Direction side : Direction.values()) {
                BlockPos touching = cell.relative(side);
                if (occupied.size() > 1 && occupied.contains(touching)) continue;
                boolean isFiring = side == firing;
                if (isFiring) frontFaceCount++;
                if (level.isOutsideBuildHeight(touching)) continue;
                if (!chunkLoaded(level, touching)) {
                    dirty[0] = true;
                    continue;
                }
                FaceCoverage cov = FaceCoverage.of(level, cell, side);
                if (cov == FaceCoverage.UNKNOWN) {
                    dirty[0] = true;
                    continue;
                }
                BlockState neighbour = level.getBlockState(touching);
                if (isExcluded(neighbour)) continue;
                boolean otherSpeaker = isSpeaker(neighbour);

                if (cov == FaceCoverage.FULL && !otherSpeaker) {
                    planes = Placement.combinePlanes(planes, planeOf(side).bit());
                }

                double area = -1.0;
                if (isFiring) {
                    if (cov == FaceCoverage.FULL) {
                        area = 1.0;
                    } else if (cov != FaceCoverage.NONE) {
                        area = faceArea(neighbour.getCollisionShape(level, touching), side.getOpposite());
                    } else if (otherSpeaker) {
                        // A cabinet stopping just short of the face still stands in front of it, as for the port.
                        area = speakerFaceArea(neighbour.getCollisionShape(level, touching), side.getOpposite());
                    }
                    if (area > 0.0) frontCoverageSum += area;
                }

                if (!portBlocked && spec.ports && spec.chokesOn(localFace(side, firing, horizontal), mirrored)) {
                    if (cov == FaceCoverage.FULL) {
                        portBlocked = true;
                    } else if (cov == FaceCoverage.PARTIAL) {
                        if (area < 0.0) {
                            area = faceArea(neighbour.getCollisionShape(level, touching), side.getOpposite());
                        }
                        if (area >= PORT_CHOKE_COVERAGE) {
                            portBlocked = true;
                        }
                    } else if (otherSpeaker
                            && speakerCoversFace(neighbour.getCollisionShape(level, touching), side.getOpposite())) {
                        portBlocked = true;
                    }
                }
            }
        }

        Placement.Plane firingPlane = planeOf(firing);
        planes = Placement.excludeFiring(Placement.withoutNicheSides(planes, firingPlane), firingPlane);
        double coverage = frontFaceCount > 0 ? frontCoverageSum / frontFaceCount : 0.0;
        double clearance = coverage > 0.0 ? data.placement().clearanceWeight(kind.frontGapBlocks(mount, firing)) : 0.0;
        int packed = Placement.pack(planes, coverage, clearance, portBlocked);
        return new Result(packed, dirty[0]);
    }

    public static boolean isExcluded(BlockState state) {
        return state.is(BlockTags.LEAVES) || state.getBlock() instanceof LeavesBlock
                || state.is(BlockTags.WOOL_CARPETS) || state.getBlock() instanceof CarpetBlock
                || state.getBlock() instanceof LiquidBlock;
    }

    public static boolean isSpeaker(BlockState state) {
        return state.getBlock() instanceof AbstractSpeakerBlock;
    }

    public static double faceArea(VoxelShape shape, Direction face) {
        VoxelShape slice = shape.getFaceShape(face);
        if (slice.isEmpty()) return 0.0;
        double[] area = {0.0};
        Direction.Axis axis = face.getAxis();
        slice.forAllBoxes((x0, y0, z0, x1, y1, z1) -> {
            area[0] += switch (axis) {
                case X -> (y1 - y0) * (z1 - z0);
                case Y -> (x1 - x0) * (z1 - z0);
                case Z -> (x1 - x0) * (y1 - y0);
            };
        });
        return Math.min(1.0, Math.max(0.0, area[0]));
    }

    private static boolean speakerCoversFace(VoxelShape shape, Direction face) {
        return speakerFaceArea(shape, face) >= PORT_CHOKE_COVERAGE;
    }

    private static double speakerFaceArea(VoxelShape shape, Direction face) {
        if (shape.isEmpty()) return 0.0;
        double[] area = {0.0};
        Direction.Axis axis = face.getAxis();
        boolean positive = face.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        shape.forAllBoxes((x0, y0, z0, x1, y1, z1) -> {
            boolean touches = switch (axis) {
                case X -> positive ? x1 >= 1.0 - SPEAKER_FLUSH_EPS : x0 <= SPEAKER_FLUSH_EPS;
                case Y -> positive ? y1 >= 1.0 - SPEAKER_FLUSH_EPS : y0 <= SPEAKER_FLUSH_EPS;
                case Z -> positive ? z1 >= 1.0 - SPEAKER_FLUSH_EPS : z0 <= SPEAKER_FLUSH_EPS;
            };
            if (!touches) return;
            area[0] += switch (axis) {
                case X -> (y1 - y0) * (z1 - z0);
                case Y -> (x1 - x0) * (z1 - z0);
                case Z -> (x1 - x0) * (y1 - y0);
            };
        });
        return Math.min(1.0, area[0]);
    }

    private static List<BlockPos> occupiedBlocks(ServerLevel level, BlockPos origin, BlockState state,
                                                 SpeakerKind kind, boolean[] dirty) {
        int height = kind.heightBlocks();
        List<BlockPos> cells = new ArrayList<>(Math.max(height, kind.runGroupSize()));
        if (kind.runGroupSize() > 1) {
            Direction axis = kind.run().next(state.getValue(AbstractSpeakerBlock.ROTATION));
            if (axis != null) {
                BlockRun.Place place = BlockRun.locate(offset -> {
                    BlockPos target = origin.relative(axis, offset);
                    if (level.isOutsideBuildHeight(target)) return false;
                    if (!chunkLoaded(level, target)) {
                        dirty[0] = true;
                        return false;
                    }
                    return SpeakerRuns.matches(state, level.getBlockState(target), kind);
                }, kind.runGroupSize());
                BlockPos start = origin.relative(axis, -place.index());
                for (int i = 0; i < place.length(); i++) {
                    addColumn(level, cells, start.relative(axis, i), height);
                }
                return cells;
            }
        }
        addColumn(level, cells, origin, height);
        return cells;
    }

    private static void addColumn(ServerLevel level, List<BlockPos> cells, BlockPos base, int height) {
        for (int dy = 0; dy < height; dy++) {
            BlockPos cell = dy == 0 ? base : base.above(dy);
            if (!level.isOutsideBuildHeight(cell)) cells.add(cell);
        }
    }

    private static void scheduleAlong(ServerLevel level, BlockPos origin, SpeakerKind kind, Direction dir) {
        for (int k = 1; k <= BlockRun.SCAN_LIMIT; k++) {
            BlockPos at = origin.relative(dir, k);
            if (!(WorldAccess.existingBlockEntity(level, at) instanceof SpeakerBlockEntity other)
                    || other.kind() != kind) {
                break;
            }
            schedule(level, at);
        }
    }

    private static boolean chunkLoaded(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()),
                SectionPos.blockToSectionCoord(pos.getZ())) != null;
    }

    static Direction nearestDirection(float dx, float dy, float dz) {
        float ax = Math.abs(dx);
        float ay = Math.abs(dy);
        float az = Math.abs(dz);
        if (ay >= ax && ay >= az) {
            return dy >= 0.0f ? Direction.UP : Direction.DOWN;
        }
        if (ax > az) {
            return dx >= 0.0f ? Direction.EAST : Direction.WEST;
        }
        return dz >= 0.0f ? Direction.SOUTH : Direction.NORTH;
    }

    static Direction nearestHorizontal(int yawStep) {
        return switch (((yawStep + 32) >> 6) & 3) {
            case 1 -> Direction.WEST;
            case 2 -> Direction.SOUTH;
            case 3 -> Direction.EAST;
            default -> Direction.NORTH;
        };
    }

    static Outlet.Face localFace(Direction side, Direction firing, Direction horizontal) {
        if (firing.getAxis().isHorizontal()) {
            if (side == firing) return Outlet.Face.FRONT;
            if (side == firing.getOpposite()) return Outlet.Face.BACK;
            if (side == firing.getCounterClockWise()) return Outlet.Face.LEFT;
            if (side == firing.getClockWise()) return Outlet.Face.RIGHT;
            return side == Direction.DOWN ? Outlet.Face.DOWN : Outlet.Face.UP;
        }
        if (firing == Direction.DOWN) {
            if (side == Direction.DOWN) return Outlet.Face.FRONT;
            if (side == Direction.UP) return Outlet.Face.BACK;
            if (side == horizontal) return Outlet.Face.UP;
            if (side == horizontal.getOpposite()) return Outlet.Face.DOWN;
            return side == horizontal.getCounterClockWise() ? Outlet.Face.LEFT : Outlet.Face.RIGHT;
        }
        if (side == Direction.UP) return Outlet.Face.FRONT;
        if (side == Direction.DOWN) return Outlet.Face.BACK;
        if (side == horizontal) return Outlet.Face.DOWN;
        if (side == horizontal.getOpposite()) return Outlet.Face.UP;
        return side == horizontal.getCounterClockWise() ? Outlet.Face.LEFT : Outlet.Face.RIGHT;
    }

    static Placement.Plane planeOf(Direction dir) {
        return switch (dir) {
            case DOWN -> Placement.Plane.DOWN;
            case UP -> Placement.Plane.UP;
            case NORTH -> Placement.Plane.NORTH;
            case SOUTH -> Placement.Plane.SOUTH;
            case WEST -> Placement.Plane.WEST;
            case EAST -> Placement.Plane.EAST;
        };
    }
}
