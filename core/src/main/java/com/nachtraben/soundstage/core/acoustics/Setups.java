package com.nachtraben.soundstage.core.acoustics;

import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.SpeakerAcoustics;
import com.nachtraben.soundstage.core.acoustics.AcousticsPlanner.Receiver;
import com.nachtraben.soundstage.core.acoustics.AcousticsPlanner.Speaker;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.model.Placement;
import com.nachtraben.soundstage.core.acoustics.model.Placement.Plane;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

// The standard setups the speakers are made for (setups.txt), as the planner's speakers and receiver: the table the
// tuning page walks out from.
public final class Setups {
    private static final String FILE = "/soundstage/acoustics/setups.txt";
    // The game cuts a column's run of line-array boxes into hangs of this many.
    private static final int HANG = 4;
    private static final int LIMIT = 512;
    private static final List<Setup> STANDARD = parse(read());

    public record Member(SpeakerAcoustics kind, int x, int y, int z, int rot, ChannelMode channel, int trim,
                         float pitch, int planes) {
    }

    public record Setup(String name, int crossoverHz, String about, List<Member> members) {
        public boolean linked() {
            for (Member m : members) {
                if (m.kind().isSubwoofer()) return true;
            }
            return false;
        }
    }

    private Setups() {
    }

    public static List<Setup> standard() {
        return STANDARD;
    }

    public static Setup named(String name) {
        for (Setup s : STANDARD) {
            if (s.name().equals(name)) return s;
        }
        throw new IllegalArgumentException("no setup " + name);
    }

    // The receiver as the showcase plays it at volume percent.
    public static Receiver receiver(AcousticsData data, Setup setup, int volume) {
        Receiver r = new Receiver();
        r.master = (float) data.volume().masterGain(volume);
        r.limit = LIMIT;
        r.subwooferLinked = setup.linked();
        r.crossoverHz = setup.crossoverHz();
        return r;
    }

    public static Speaker[] speakers(Setup setup) {
        Speaker[] ss = new Speaker[setup.members().size()];
        for (int i = 0; i < ss.length; i++) {
            Member m = setup.members().get(i);
            Speaker s = new Speaker();
            s.identify(m.kind(), m.trim(), m.channel(), 0, Placement.pack(m.planes(), 0.0, 0.0, false));
            s.hang = hang(setup, m);
            s.x = m.x() + 0.5;
            s.y = m.y() + 0.5;
            s.z = m.z() + 0.5;
            int yaw = Aim.yawStep(m.rot() * 22.5f);
            int pitch = Aim.pitchStep(m.pitch());
            s.dirX = Aim.dirX(yaw, pitch);
            s.dirY = Aim.dirY(pitch);
            s.dirZ = Aim.dirZ(yaw, pitch);
            ss[i] = s;
        }
        return ss;
    }

    // The game cuts a column's run of line-array boxes into hangs of four from its top.
    static int hang(Setup setup, Member m) {
        if (m.kind() != SpeakerAcoustics.LINE_ARRAY) return 1;
        int above = 0;
        while (box(setup, m, m.y() + above + 1)) above++;
        int below = 0;
        while (box(setup, m, m.y() - below - 1)) below++;
        int start = above / HANG * HANG;
        return Math.min(HANG, above + below + 1 - start);
    }

    private static boolean box(Setup setup, Member m, int y) {
        for (Member other : setup.members()) {
            if (other.kind() == m.kind() && other.rot() == m.rot() && other.x() == m.x() && other.y() == y
                    && other.z() == m.z()) {
                return true;
            }
        }
        return false;
    }

    static List<Setup> parse(String text) {
        List<Setup> out = new ArrayList<>();
        String name = null;
        int crossover = 0;
        String about = "";
        List<Member> members = new ArrayList<>();
        int lineNo = 0;
        for (String raw : text.split("\n")) {
            lineNo++;
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\\s+");
            try {
                if (f[0].equals("@")) {
                    if (name != null) out.add(new Setup(name, crossover, about, List.copyOf(members)));
                    name = f[1];
                    crossover = Integer.parseInt(f[2]);
                    about = String.join(" ", List.of(f).subList(3, f.length));
                    members = new ArrayList<>();
                    continue;
                }
                members.add(new Member(SpeakerAcoustics.valueOf(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2]),
                        Integer.parseInt(f[3]), Integer.parseInt(f[4]), ChannelMode.valueOf(f[5]),
                        Integer.parseInt(f[6]), Float.parseFloat(f[7]), planes(f[8])));
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("setups.txt line " + lineNo + ": " + line, e);
            }
        }
        if (name != null) out.add(new Setup(name, crossover, about, List.copyOf(members)));
        return List.copyOf(out);
    }

    private static int planes(String letters) {
        int bits = 0;
        for (int i = 0; i < letters.length(); i++) {
            bits |= switch (letters.charAt(i)) {
                case 'D' -> Plane.DOWN.bit();
                case 'U' -> Plane.UP.bit();
                case 'N' -> Plane.NORTH.bit();
                case 'S' -> Plane.SOUTH.bit();
                case 'W' -> Plane.WEST.bit();
                case 'E' -> Plane.EAST.bit();
                case '-' -> 0;
                default -> throw new IllegalArgumentException("plane " + letters.charAt(i));
            };
        }
        return bits;
    }

    private static String read() {
        try (InputStream in = Setups.class.getResourceAsStream(FILE)) {
            if (in == null) throw new IllegalStateException(FILE + " is not bundled");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
