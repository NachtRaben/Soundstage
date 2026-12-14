package com.nachtraben.soundstage.block.speaker;

import com.nachtraben.soundstage.block.PartyBoxBlock;
import com.nachtraben.soundstage.block.PartyBoxBlockEntity;
import com.nachtraben.soundstage.block.PortableMiniBlock;
import com.nachtraben.soundstage.block.PortableMiniBlockEntity;
import com.nachtraben.soundstage.block.speaker.SpeakerBlockSpec.BlockLook;
import com.nachtraben.soundstage.block.speaker.SpeakerBlockSpec.TabGroup;
import com.nachtraben.soundstage.block.speaker.SpeakerBlockSpec.Tool;
import com.nachtraben.soundstage.item.PortableMiniItem;
import org.joml.Quaternionf;
import net.minecraft.core.Direction;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.SpeakerAcoustics;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

public enum SpeakerKind {
    MAIN(
            SpeakerBlockSpec.of("speaker", Looks.WOOD, Tool.AXE),
            SpeakerAcoustics.MAIN,
            new Box(2.25, 0.0, 3.6, 13.75, 14.5, 13.8),
            new Box(2.25, 0.75, 2.4, 13.75, 15.25, 16.0),
            new Box(2.25, 0.0, 3.6, 13.75, 16.0, 13.8),
            SpeakerMount.ALL, true, false,
            Aim.FLAT,
            Finishes.standard(),
            null, 8,
            ChannelMode.MONO, ChannelMode.LEFT, ChannelMode.RIGHT),
    PARTY_BOX(
            SpeakerBlockSpec.of("party_box", Looks.WOOD, Tool.AXE).shownWith(TabGroup.PLAYERS)
                    .madeOf((kind, properties) -> new PartyBoxBlock(properties),
                            (type, pos, state) -> new PartyBoxBlockEntity(pos, state)),
            SpeakerAcoustics.PARTY_BOX,
            Box.fixed(1.5, 0.0, 1.8, 14.5, 16.0, 14.2),
            Box.fixed(1.5, 0.0, 1.8, 14.5, 16.0, 14.2),
            Box.fixed(1.5, 0.0, 1.8, 14.5, 16.0, 14.2),
            SpeakerMount.FLOOR_ONLY, true, false,
            Aim.FLAT,
            Finishes.blackGrille(),
            null, 4,
            ChannelMode.MONO),
    SATELLITE(
            SpeakerBlockSpec.of("satellite_speaker", Looks.WOOD, Tool.AXE),
            SpeakerAcoustics.SATELLITE,
            new Box(4.25, 0.0, 5.4, 11.75, 11.0, 13.5),
            new Box(4.25, 2.5, 4.2, 11.75, 13.5, 16.0),
            new Box(4.25, 3.4, 5.4, 11.75, 16.0, 13.5),
            SpeakerMount.ALL, true, false,
            Aim.FLAT,
            Finishes.standard(),
            null, 8,
            ChannelMode.SURROUND_LEFT, ChannelMode.SURROUND_RIGHT),
    CENTER(
            SpeakerBlockSpec.of("center_speaker", Looks.WOOD, Tool.AXE),
            SpeakerAcoustics.CENTER,
            new Box(0.5, 0.0, 4.4, 15.5, 7.2, 13.6),
            new Box(0.5, 4.4, 3.2, 15.5, 11.6, 16.0),
            new Box(0.5, 7.2, 4.4, 15.5, 16.0, 13.6),
            SpeakerMount.ALL, true, false,
            Aim.FLAT,
            Finishes.standard(),
            null, 8,
            ChannelMode.CENTER),
    SUBWOOFER(
            SpeakerBlockSpec.of("subwoofer", Looks.WOOD, Tool.AXE),
            SpeakerAcoustics.SUBWOOFER,
            new Box(0.0, 0.0, 0.8, 16.0, 16.0, 15.95),
            new Box(0.0, 0.0, 0.8, 16.0, 16.0, 15.95),
            new Box(0.0, 0.0, 0.8, 16.0, 16.0, 15.95),
            SpeakerMount.FLOOR_ONLY, true, false,
            Aim.FLAT,
            Finishes.blackGrille(),
            null, 8,
            ChannelMode.LFE),
    COMPACT_SUBWOOFER(
            SpeakerBlockSpec.of("compact_subwoofer", Looks.WOOD, Tool.AXE).motionThroughGrille(),
            SpeakerAcoustics.COMPACT_SUBWOOFER,
            new Box(2.4, 0.0, 2.0, 13.6, 11.6, 14.05),
            new Box(2.4, 0.0, 2.0, 13.6, 11.6, 14.05),
            new Box(2.4, 0.0, 2.0, 13.6, 11.6, 14.05),
            SpeakerMount.FLOOR_ONLY, false, true,
            Aim.FLAT,
            Finishes.blackGrille(),
            null, 8,
            ChannelMode.LFE),
    SLIM_SUBWOOFER(
            SpeakerBlockSpec.of("slim_subwoofer", Looks.WOOD, Tool.AXE),
            SpeakerAcoustics.SLIM_SUBWOOFER,
            new Box(0.75, 0.0, 10.1, 15.25, 12.9, 15.95),
            new Box(0.75, 1.75, 10.1, 15.25, 14.25, 15.95),
            new Box(0.75, 0.0, 10.1, 15.25, 12.9, 15.95),
            SpeakerMount.FLOOR_AND_WALL, false, false,
            Aim.FLAT,
            Finishes.blackGrille(),
            null, 8,
            ChannelMode.LFE),
    STAGE_SUBWOOFER(
            SpeakerBlockSpec.of("stage_subwoofer", Looks.BLACK_WOOD, Tool.AXE),
            SpeakerAcoustics.STAGE_SUBWOOFER,
            new Box(0.0, 0.0, 0.8, 16.0, 16.0, 15.95),
            new Box(0.0, 0.0, 0.8, 16.0, 16.0, 15.95),
            new Box(0.0, 0.0, 0.8, 16.0, 16.0, 15.95),
            SpeakerMount.FLOOR_ONLY, false, false,
            Aim.FLAT,
            Finishes.blackGrille(),
            null, 8,
            ChannelMode.LFE),
    TOWER(
            SpeakerBlockSpec.of("tower_speaker", Looks.WOOD, Tool.AXE),
            SpeakerAcoustics.TOWER,
            new Box(1.6, 0.0, 2.6, 14.4, 30.0, 14.6),
            new Box(1.6, 0.0, 2.6, 14.4, 30.0, 14.6),
            new Box(1.6, 0.0, 2.6, 14.4, 30.0, 14.6),
            SpeakerMount.FLOOR_ONLY, false, false,
            Aim.FLAT,
            Finishes.standard(),
            new ItemPose(0.5, 0.02, 0.5, 0.0f, 0.56f, -0.5, 0.0, -0.5), 8,
            ChannelMode.MONO, ChannelMode.LEFT, ChannelMode.RIGHT),
    SOUNDBAR(
            SpeakerBlockSpec.of("soundbar", Looks.BLACK_METAL, Tool.AXE)
                    .joins(SpeakerRun.row(SpeakerKind.SOUNDBAR_GROUP)),
            SpeakerAcoustics.SOUNDBAR,
            new Box(0.0, 0.0, 9.8, 16.0, 3.4, 14.6),
            new Box(0.0, 6.3, 11.2, 16.0, 9.7, 16.0),
            new Box(0.0, 11.0, 9.8, 16.0, 16.0, 14.6),
            SpeakerMount.ALL, true, false,
            Aim.FLAT,
            Finishes.standard(),
            null, 8,
            ChannelMode.CENTER, ChannelMode.MONO),
    STUDIO_MONITOR(
            SpeakerBlockSpec.of("studio_monitor", Looks.WOOD, Tool.AXE),
            SpeakerAcoustics.STUDIO_MONITOR,
            new Box(2.75, 0.0, 3.6, 13.25, 13.5, 13.7),
            new Box(2.75, 1.25, 2.4, 13.25, 14.75, 16.0),
            new Box(2.75, 1.0, 3.6, 13.25, 16.0, 13.7),
            SpeakerMount.ALL, true, false,
            Aim.FLAT,
            Finishes.standard(),
            null, 8,
            ChannelMode.MONO, ChannelMode.LEFT, ChannelMode.RIGHT),
    STAGE_MONITOR(
            SpeakerBlockSpec.of("stage_monitor", Looks.BLACK_WOOD, Tool.AXE),
            SpeakerAcoustics.STAGE_MONITOR,
            new Box(0.0, 0.0, 2.2, 16.0, 12.6, 14.2),
            new Box(0.0, 2.4, 2.6, 16.0, 13.6, 16.0),
            new Box(0.0, 4.0, 2.2, 16.0, 16.0, 14.2),
            SpeakerMount.ALL, true, true,
            new Aim(35.0f, -15.0f, -15.0f, 90.0f),
            Finishes.standard(),
            null, 8,
            ChannelMode.MONO, ChannelMode.LEFT, ChannelMode.RIGHT,
            ChannelMode.SURROUND_LEFT, ChannelMode.SURROUND_RIGHT),
    IN_CEILING(
            SpeakerBlockSpec.of("in_ceiling_speaker", Looks.QUARTZ_METAL, Tool.PICKAXE),
            SpeakerAcoustics.IN_CEILING,
            new Box(0.8, 14.0, 0.8, 15.2, 16.0, 15.2),
            new Box(0.8, 0.8, 14.0, 15.2, 15.2, 16.0),
            new Box(0.8, 14.0, 0.8, 15.2, 16.0, 15.2),
            SpeakerMount.WALL_AND_CEILING, true, false,
            new Aim(-90.0f, 0.0f, -90.0f, 15.0f),
            Finishes.of(() -> Blocks.QUARTZ_BLOCK, () -> Blocks.WHITE_WOOL),
            new ItemPose(0.5, 0.50, 0.5, 105.0f, 0.90f, -0.5, -0.94, -0.5), 8,
            ChannelMode.MONO, ChannelMode.LEFT, ChannelMode.RIGHT,
            ChannelMode.SURROUND_LEFT, ChannelMode.SURROUND_RIGHT),
    PA_HORN(
            SpeakerBlockSpec.of("pa_horn_speaker", Looks.METAL, Tool.PICKAXE),
            SpeakerAcoustics.PA_HORN,
            new Box(2.2, 0.0, 1.4, 13.8, 14.2, 14.8),
            new Box(2.2, 2.2, 1.4, 13.8, 13.8, 16.0),
            new Box(2.2, 1.8, 1.4, 13.8, 16.0, 14.8),
            SpeakerMount.ALL, true, false,
            new Aim(0.0f, -15.0f, -15.0f, 90.0f),
            Finishes.of(() -> Blocks.LIGHT_GRAY_CONCRETE, () -> Blocks.GRAY_WOOL),
            null, 8,
            ChannelMode.MONO, ChannelMode.LEFT, ChannelMode.RIGHT),
    LINE_ARRAY(
            SpeakerBlockSpec.of("line_array_speaker", Looks.BLACK_METAL, Tool.PICKAXE)
                    .joins(SpeakerRun.hangingColumn(LineArrayHang.MAX_HANG)),
            SpeakerAcoustics.LINE_ARRAY,
            hangBox(2.2, 13.8),
            hangBox(4.4, 16.0),
            hangBox(2.2, 13.8),
            SpeakerMount.ALL, true, false,
            Aim.FLAT,
            Finishes.of(() -> Blocks.BLACK_CONCRETE, () -> Blocks.GRAY_WOOL),
            null, 8,
            ChannelMode.MONO, ChannelMode.LEFT, ChannelMode.RIGHT),
    HERITAGE_MONITOR(
            SpeakerBlockSpec.of("heritage_monitor", Looks.WOOD, Tool.AXE),
            SpeakerAcoustics.HERITAGE_MONITOR,
            new Box(0.5, 0.0, 2.5, 15.5, 16.0, 13.5),
            new Box(0.5, 0.0, 2.5, 15.5, 16.0, 13.5),
            new Box(0.5, 0.0, 2.5, 15.5, 16.0, 13.5),
            SpeakerMount.FLOOR_ONLY, false, true,
            new Aim(7.0f, 7.0f, 7.0f, 90.0f),
            Finishes.standard(),
            null, 8,
            ChannelMode.MONO, ChannelMode.LEFT, ChannelMode.RIGHT),
    GARDEN_BOLLARD(
            SpeakerBlockSpec.of("garden_bollard", Looks.DEEPSLATE, Tool.PICKAXE).motionThroughGrille(),
            SpeakerAcoustics.GARDEN_BOLLARD,
            new Box(3.9, 0.0, 3.9, 12.1, 16.0, 12.1),
            new Box(3.9, 0.0, 3.9, 12.1, 16.0, 12.1),
            new Box(3.9, 0.0, 3.9, 12.1, 16.0, 12.1),
            SpeakerMount.FLOOR_ONLY, false, false,
            Aim.FLAT,
            Finishes.of(() -> Blocks.DEEPSLATE_TILES, () -> Blocks.BLACK_WOOL),
            null, 8,
            ChannelMode.MONO, ChannelMode.LEFT, ChannelMode.RIGHT),
    PORTABLE_MINI(
            SpeakerBlockSpec.of("portable_mini", Looks.GRAY_WOOL, Tool.AXE).motionThroughGrille()
                    .madeOf((kind, properties) -> new PortableMiniBlock(properties),
                            (type, pos, state) -> new PortableMiniBlockEntity(pos, state))
                    .itemOf((kind, block, properties) -> new PortableMiniItem(block, properties.stacksTo(1))),
            SpeakerAcoustics.PORTABLE_MINI,
            new Box(4.0, 0.0, 6.0, 12.0, 4.0, 10.0),
            new Box(4.0, 0.0, 6.0, 12.0, 4.0, 10.0),
            new Box(4.0, 0.0, 6.0, 12.0, 4.0, 10.0),
            SpeakerMount.FLOOR_ONLY, false, false,
            Aim.FLAT,
            Finishes.of(() -> Blocks.GRAY_CONCRETE, () -> Blocks.GRAY_WOOL),
            new ItemPose(0.5, 0.28, 0.5, 0.0f, 1.45f, -0.5, -0.125, -0.5), 8,
            ChannelMode.MONO),
    PA_TOP_15(
            SpeakerBlockSpec.of("pa_top_15", Looks.BLACK_METAL, Tool.PICKAXE),
            SpeakerAcoustics.PA_TOP_15,
            new Box(1.7, 0.0, 2.0, 14.3, 16.0, 13.6),
            new Box(1.7, 0.0, 0.8, 14.3, 16.0, 16.0),
            new Box(1.7, 0.0, 2.0, 14.3, 16.0, 13.6),
            SpeakerMount.ALL, true, false,
            new Aim(0.0f, -15.0f, -15.0f, 90.0f),
            Finishes.of(() -> Blocks.BLACK_CONCRETE, () -> Blocks.BLACK_WOOL),
            null, 8,
            ChannelMode.MONO, ChannelMode.LEFT, ChannelMode.RIGHT),
    CARDIOID_SUBWOOFER(
            SpeakerBlockSpec.of("cardioid_subwoofer", Looks.BLACK_WOOD, Tool.AXE).motionThroughGrille(),
            SpeakerAcoustics.CARDIOID_SUBWOOFER,
            new Box(0.0, 0.0, 0.5, 16.0, 16.0, 15.2),
            new Box(0.0, 0.0, 0.5, 16.0, 16.0, 15.2),
            new Box(0.0, 0.0, 0.5, 16.0, 16.0, 15.2),
            SpeakerMount.FLOOR_ONLY, false, false,
            Aim.FLAT,
            Finishes.blackGrille(),
            null, 8,
            ChannelMode.LFE),
    HORN_SUBWOOFER(
            SpeakerBlockSpec.of("horn_subwoofer", Looks.BLACK_WOOD, Tool.AXE),
            SpeakerAcoustics.HORN_SUBWOOFER,
            new Box(0.0, 0.0, 0.1, 16.0, 31.0, 15.8),
            new Box(0.0, 0.0, 0.1, 16.0, 31.0, 15.8),
            new Box(0.0, 0.0, 0.1, 16.0, 31.0, 15.8),
            SpeakerMount.FLOOR_ONLY, false, false,
            Aim.FLAT,
            Finishes.blackGrille(),
            new ItemPose(0.5, 0.02, 0.5, 0.0f, 0.54f, -0.5, 0.0, -0.5), 8,
            ChannelMode.LFE),
    SEALED_BOOKSHELF(
            SpeakerBlockSpec.of("sealed_bookshelf", Looks.WOOD, Tool.AXE),
            SpeakerAcoustics.SEALED_BOOKSHELF,
            new Box(3.2, 0.0, 4.4, 12.8, 13.0, 13.8),
            new Box(3.2, 1.5, 3.2, 12.8, 14.5, 16.0),
            new Box(3.2, 1.5, 4.4, 12.8, 16.0, 13.8),
            SpeakerMount.ALL, true, false,
            Aim.FLAT,
            Finishes.standard(),
            null, 8,
            ChannelMode.MONO, ChannelMode.LEFT, ChannelMode.RIGHT);

    // A line-array box's outline follows the cabinet's height, rigging rails included.
    private static Box hangBox(double z0, double z1) {
        return new Box(0.0, Math.max(0.0, LineArrayHang.BOX_BOTTOM_PX - 0.3), z0,
                16.0, Math.min(16.0, LineArrayHang.BOX_TOP_PX + 0.3), z1);
    }

    // A box that does not turn with the block's rotation keeps its outline at every angle.
    private record Box(double x0, double y0, double z0, double x1, double y1, double z1, boolean turns) {
        Box(double x0, double y0, double z0, double x1, double y1, double z1) {
            this(x0, y0, z0, x1, y1, z1, true);
        }

        static Box fixed(double x0, double y0, double z0, double x1, double y1, double z1) {
            return new Box(x0, y0, z0, x1, y1, z1, false);
        }

        boolean isFullBlock() {
            return x0 <= 0 && y0 <= 0 && z0 <= 0 && x1 >= 16 && y1 >= 16 && z1 >= 16;
        }
    }

    private record Aim(float floor, float wall, float ceiling, float maxUser) {
        static final Aim FLAT = new Aim(0.0f, 0.0f, 0.0f, 90.0f);

        float base(SpeakerMount mount) {
            return switch (mount) {
                case FLOOR -> floor;
                case WALL -> wall;
                case CEILING -> ceiling;
            };
        }
    }

    // `tilt` is the turn about X made once, so drawing the item builds no quaternion; null when there is none.
    public record ItemPose(double x, double y, double z, float rotateXDegrees, float scale,
                           double backX, double backY, double backZ, Quaternionf tilt) {
        public ItemPose(double x, double y, double z, float rotateXDegrees, float scale,
                        double backX, double backY, double backZ) {
            this(x, y, z, rotateXDegrees, scale, backX, backY, backZ, rotateXDegrees == 0f ? null
                    : new Quaternionf().rotationX((float) Math.toRadians(rotateXDegrees)));
        }
    }

    private static final class Finishes {
        static Supplier<SpeakerFinish> standard() {
            return () -> SpeakerFinish.DEFAULT;
        }

        static Supplier<SpeakerFinish> blackGrille() {
            return () -> SpeakerFinish.DEFAULT.withGrille(Blocks.BLACK_WOOL);
        }

        static Supplier<SpeakerFinish> of(Supplier<Block> casing, Supplier<Block> grille) {
            return () -> SpeakerFinish.DEFAULT.withCasing(casing.get()).withGrille(grille.get());
        }
    }

    private static final class Looks {
        static final BlockLook WOOD = new BlockLook(() -> MapColor.WOOD, () -> SoundType.WOOD, 1.5f, 6.0f);
        static final BlockLook BLACK_WOOD = new BlockLook(() -> MapColor.COLOR_BLACK, () -> SoundType.WOOD, 1.5f,
                6.0f);
        static final BlockLook BLACK_METAL = new BlockLook(() -> MapColor.COLOR_BLACK, () -> SoundType.METAL, 1.5f,
                6.0f);
        static final BlockLook QUARTZ_METAL = new BlockLook(() -> MapColor.QUARTZ, () -> SoundType.METAL, 1.5f, 6.0f);
        static final BlockLook METAL = new BlockLook(() -> MapColor.METAL, () -> SoundType.METAL, 1.5f, 6.0f);
        static final BlockLook DEEPSLATE = new BlockLook(() -> MapColor.DEEPSLATE, () -> SoundType.STONE, 2.0f, 6.0f);
        static final BlockLook GRAY_WOOL = new BlockLook(() -> MapColor.COLOR_GRAY, () -> SoundType.WOOL, 1.0f, 4.0f);
    }

    public static final int SOUNDBAR_GROUP = 4;

    private final SpeakerBlockSpec spec;

    private final SpeakerAcoustics acoustics;
    private final Box[] boxes;
    // Built on first use, so the kind's plain data can be read without the game's classes loaded.
    private volatile VoxelShape[][] shapes;
    private final SpeakerMount[] allowedMounts;
    private final boolean supportsTilt;
    private final boolean supportsMirror;
    private final Aim aim;
    private final Supplier<SpeakerFinish> defaultFinish;
    private final ItemPose itemPose;
    private final int placementFacings;
    private final ChannelMode[] modes;

    SpeakerKind(SpeakerBlockSpec spec, SpeakerAcoustics acoustics, Box floor, Box wall, Box ceiling,
                SpeakerMount[] allowedMounts, boolean supportsTilt, boolean supportsMirror, Aim aim,
                Supplier<SpeakerFinish> defaultFinish, ItemPose itemPose, int placementFacings, ChannelMode... modes) {
        this.spec = spec;
        this.acoustics = acoustics;
        this.allowedMounts = allowedMounts;
        this.supportsTilt = supportsTilt;
        this.supportsMirror = supportsMirror;
        this.aim = aim;
        this.defaultFinish = defaultFinish;
        this.itemPose = itemPose;
        this.placementFacings = placementFacings;
        this.modes = modes;
        this.boxes = new Box[]{floor, wall, ceiling};
    }

    private VoxelShape[][] shapes() {
        VoxelShape[][] built = shapes;
        if (built == null) {
            synchronized (this) {
                built = shapes;
                if (built == null) {
                    built = new VoxelShape[16][3 * heightBlocks()];
                    for (int rot = 0; rot < 16; rot++) {
                        for (int m = 0; m < 3; m++) {
                            for (int part = 0; part < heightBlocks(); part++) {
                                built[rot][part * 3 + m] = rotatedShape(boxes[m], rot, part);
                            }
                        }
                    }
                    shapes = built;
                }
            }
        }
        return built;
    }

    public VoxelShape shape() {
        return shapes()[0][0];
    }

    // part counts the blocks up from the speaker's own: a kind taller than one block has a shape in each. The
    // outline is the collision too, each block holding its own part of the cabinet up to the drawn top.
    public VoxelShape shape(int rotation, SpeakerMount mount, int part) {
        return shapes()[rotation & 15][shapeIndex(mount, part)];
    }

    private int shapeIndex(SpeakerMount mount, int part) {
        int m = (mount != null && allowsMount(mount)) ? mount.ordinal() : defaultMount().ordinal();
        return Math.max(0, Math.min(heightBlocks() - 1, part)) * 3 + m;
    }

    public SpeakerBlockSpec spec() {
        return spec;
    }

    // The block's, the item's and the block entity type's id.
    public String id() {
        return spec.id();
    }

    public SpeakerRun run() {
        return spec.run();
    }

    // Kinds in the order registration and the creative tab list them within a group.
    public static List<SpeakerKind> inTabGroup(TabGroup group) {
        List<SpeakerKind> kinds = new ArrayList<>();
        for (SpeakerKind kind : values()) {
            if (kind.spec.tabGroup() == group) kinds.add(kind);
        }
        return List.copyOf(kinds);
    }

    public SpeakerAcoustics acoustics() {
        return acoustics;
    }

    public boolean isSubwoofer() {
        return acoustics.isSubwoofer();
    }

    public boolean allowsMount(SpeakerMount mount) {
        for (SpeakerMount m : allowedMounts) {
            if (m == mount) return true;
        }
        return false;
    }

    public SpeakerMount defaultMount() {
        return allowedMounts[0];
    }

    public SpeakerMount[] allowedMounts() {
        return allowedMounts.clone();
    }

    public float basePitch(SpeakerMount mount) {
        return aim.base(mount != null && allowsMount(mount) ? mount : defaultMount());
    }

    public float maxUserPitch() {
        return aim.maxUser();
    }

    // A step that divides the range, so the slider can always land on level.
    public float pitchStep() {
        return aim.maxUser() % 22.5f == 0.0f ? 22.5f : 7.5f;
    }

    public SpeakerMount mountForFace(Direction face) {
        SpeakerMount wanted = switch (face) {
            case DOWN -> SpeakerMount.CEILING;
            case UP -> SpeakerMount.FLOOR;
            default -> SpeakerMount.WALL;
        };
        return allowsMount(wanted) ? wanted : defaultMount();
    }

    public int runGroupSize() {
        return spec.run().size();
    }

    public int heightBlocks() {
        return Math.max(1, (int) Math.ceil(boxes[0].y1() / 16.0));
    }

    // Distance from the cabinet's front face to the shared block plane on the firing side, in blocks.
    double frontGapBlocks(SpeakerMount mount, Direction firing) {
        int m = (mount != null && allowsMount(mount)) ? mount.ordinal() : defaultMount().ordinal();
        Box b = boxes[m];
        double px = switch (firing) {
            case DOWN -> b.y0();
            case UP -> heightBlocks() * 16.0 - b.y1();
            default -> b.z0();
        };
        return Math.max(0.0, px) / 16.0;
    }

    // Kinds drawn outside their own block, which must not be culled with it.
    public boolean drawsBeyondBlock() {
        return runGroupSize() > 1 || boxes[0].y1() > 16.0;
    }

    // Cabinets whose drivers show outside the front grille, so their motion is drawn whatever the finish.
    public boolean movesBehindGrille() {
        return spec.movesBehindGrille();
    }

    public SpeakerFinish defaultFinish() {
        return defaultFinish.get();
    }

    public ItemPose itemPose() {
        return itemPose;
    }

    public int placementFacings() {
        return placementFacings;
    }

    public boolean supportsTilt() {
        return supportsTilt;
    }

    public boolean supportsMirror() {
        return supportsMirror;
    }

    public String profileKey() {
        return "gui.soundstage.speaker.profile." + name().toLowerCase(Locale.ROOT);
    }

    public ChannelMode[] validModes() {
        return modes.clone();
    }

    private static VoxelShape rotatedShape(Box b, int rotation, int part) {
        double bottom = Math.max(0.0, b.y0() - 16.0 * part);
        double top = Math.min(16.0, b.y1() - 16.0 * part);
        if (top <= bottom) return Shapes.empty();
        if (part == 0 && b.isFullBlock()) return Shapes.block();
        double rad = Math.toRadians(rotation * 22.5);
        double cos = Math.cos(rad);
        double sin = Math.sin(rad);
        double[] xs = {b.x0(), b.x1()};
        double[] zs = {b.z0(), b.z1()};
        double minX = 16.0;
        double maxX = 0.0;
        double minZ = 16.0;
        double maxZ = 0.0;
        for (double x : xs) {
            for (double z : zs) {
                double dx = x - 8.0;
                double dz = z - 8.0;
                double rx = b.turns() ? 8.0 + dx * cos + dz * sin : x;
                double rz = b.turns() ? 8.0 - dx * sin + dz * cos : z;
                if (rx < minX) minX = rx;
                if (rx > maxX) maxX = rx;
                if (rz < minZ) minZ = rz;
                if (rz > maxZ) maxZ = rz;
            }
        }
        minX = clampCoord(minX);
        maxX = clampCoord(maxX);
        minZ = clampCoord(minZ);
        maxZ = clampCoord(maxZ);
        if (maxX <= minX) {
            minX = 0.0;
            maxX = 16.0;
        }
        if (maxZ <= minZ) {
            minZ = 0.0;
            maxZ = 16.0;
        }
        return Shapes.box(minX / 16.0, bottom / 16.0, minZ / 16.0, maxX / 16.0, top / 16.0, maxZ / 16.0);
    }

    private static double clampCoord(double v) {
        return Math.max(0.0, Math.min(16.0, v));
    }
}
