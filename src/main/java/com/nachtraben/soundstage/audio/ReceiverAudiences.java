package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.audio.link.MemberSource;
import com.nachtraben.soundstage.audio.link.ReceiverMembers;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.block.ReceiverBlockEntity;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.IdentityScopedKey;
import com.nachtraben.soundstage.core.acoustics.ReachLimit;
import com.nachtraben.soundstage.core.acoustics.VoiceRules;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.link.Admission;
import com.nachtraben.soundstage.core.link.MemberTable;
import com.nachtraben.soundstage.core.dsp.SpeakerCrossovers;
import dev.armadeus.armalib.platform.Players;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

// Playing receivers' audiences, rechecked every four ticks spread by position, their members checked when due; every
// four ticks and as one starts, each player takes those their client's voice budget would voice (Admission).
public final class ReceiverAudiences {

    // Players where a receiver's level has them. One who left that level is gone at once: the same player object comes
    // back from a dimension change, and their game has forgotten the receiver's speakers meanwhile.
    private record InLevel(ServerLevel level) implements ReceiverAudience.Places<ServerPlayer> {
        @Override
        public double x(ServerPlayer player) {
            return player.getX();
        }

        @Override
        public double y(ServerPlayer player) {
            return player.getEyeY();
        }

        @Override
        public double z(ServerPlayer player) {
            return player.getZ();
        }

        @Override
        public boolean test(ServerPlayer player) {
            return player.isRemoved() || player.hasDisconnected() || Players.level(player) != level;
        }
    }

    private static final MemberSource NONE = () -> MemberTable.Snapshot.EMPTY;

    private static final class Session {
        final IdentityScopedKey<ServerLevel, BlockPos> key;
        final ServerLevel level;
        final BlockPos pos;
        final @Nullable IAudioReceiver receiver;
        final AudioPlayer player;
        final ReceiverAudience<ServerPlayer> audience;
        boolean active;

        Session(IdentityScopedKey<ServerLevel, BlockPos> key, @Nullable IAudioReceiver receiver, AudioPlayer player) {
            this.key = key;
            this.level = key.scope();
            this.pos = key.local();
            this.receiver = receiver;
            this.player = player;
            this.audience = new ReceiverAudience<>(receiver == null ? NONE : receiver.members(), new InLevel(level));
        }
    }

    private static final Map<IdentityScopedKey<ServerLevel, BlockPos>, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final Map<ServerPlayer, Admission<Session>> ADMISSIONS = new WeakHashMap<>();
    // The rules the admissions above were made with; a tuned model's rules make them again.
    private static VoiceRules admissionRules;
    private static volatile int limit = ReachLimit.DEFAULT;

    private ReceiverAudiences() {
    }

    static ReceiverAudience<ServerPlayer> start(IdentityScopedKey<ServerLevel, BlockPos> key,
                                                @Nullable IAudioReceiver receiver, AudioPlayer player) {
        Session session = new Session(key, receiver, player);
        SESSIONS.put(key, session);
        return session.audience;
    }

    static void stop(IdentityScopedKey<ServerLevel, BlockPos> key) {
        SESSIONS.remove(key);
    }

    public static void forgetAll() {
        SESSIONS.clear();
        ADMISSIONS.clear();
    }

    // The server's limit as its thread last read it, for the encoders' threads.
    public static int limit() {
        return limit;
    }

    @Nullable
    public static ReceiverAudience<ServerPlayer> of(ServerLevel level, BlockPos pos) {
        Session session = SESSIONS.get(IdentityScopedKey.of(level, pos));
        return session == null ? null : session.audience;
    }

    public static Set<ServerPlayer> hearers(ServerLevel level, BlockPos pos) {
        ReceiverAudience<ServerPlayer> audience = of(level, pos);
        return audience == null ? Set.of() : audience.hearers();
    }

    public static void tick(MinecraftServer server) {
        int now = ReachLimit.of(SoundstageConfig.get().reachCap());
        limit = now;
        boolean started = false;
        for (Session session : SESSIONS.values()) {
            boolean hasTrack = session.player.getPlayingTrack() != null;
            boolean active = hasTrack && !session.player.isPaused();
            boolean was = session.active;
            session.active = hasTrack;
            started |= hasTrack && !was;
            if (!hasTrack) {
                if (was) session.audience.clear();
                continue;
            }
            long tick = session.level.getGameTime();
            if (ReceiverAudience.due(true, was, tick, session.pos.asLong())) {
                int volume = session.receiver == null ? IAudioReceiver.DEFAULT_VOLUME : session.receiver.getVolume();
                int crossover = session.receiver == null ? SpeakerCrossovers.DEFAULT_HZ
                        : session.receiver.getCrossoverHz();
                session.audience.recheck(tick, session.level.players(), volume, now, WorldNight.of(session.level),
                        crossover);
                AudioManager.get().restartEncoder(session.key, false);
            }
            if (active && session.receiver instanceof ReceiverBlockEntity block
                    && ReceiverMembers.due(session.level, session.pos)) {
                block.checkMembers(session.level);
            }
        }
        if (started || server.getTickCount() % ReceiverAudience.RECHECK_TICKS == 0) {
            admit(server);
        }
    }

    // Each player's playing receivers in their level, ranked by how far over the floors each is heard; every playing
    // receiver is then told which players take it.
    private static void admit(MinecraftServer server) {
        VoiceRules rules = AcousticsData.current().voices();
        if (rules != admissionRules) {
            ADMISSIONS.clear();
            admissionRules = rules;
        }
        Map<Session, Set<ServerPlayer>> taken = new HashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Admission<Session> admission = ADMISSIONS.computeIfAbsent(player, p -> new Admission<>(rules));
            admission.clear();
            ServerLevel level = Players.level(player);
            for (Session session : SESSIONS.values()) {
                if (!session.active || session.level != level) continue;
                double heard = session.audience.heardDb(player);
                if (!Double.isNaN(heard)) admission.offer(session, heard, session.audience.voices());
            }
            for (Session session : admission.decide()) taken.computeIfAbsent(session, s -> new HashSet<>()).add(player);
        }
        for (Session session : SESSIONS.values()) {
            if (!session.active) continue;
            session.audience.admit(taken.getOrDefault(session, Set.of()), session.level.getGameTime());
        }
    }
}
