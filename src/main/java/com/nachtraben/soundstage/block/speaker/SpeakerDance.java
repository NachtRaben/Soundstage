package com.nachtraben.soundstage.block.speaker;

import com.nachtraben.soundstage.core.acoustics.ReachLimit;
import com.nachtraben.soundstage.audio.ReceiverAudience;
import com.nachtraben.soundstage.audio.ReceiverAudiences;
import com.nachtraben.soundstage.audio.AudioManagerState;
import com.nachtraben.soundstage.audio.TrackScheduler;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.core.PlayedLevel;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.model.Ambient;
import com.nachtraben.soundstage.core.acoustics.model.Volume;
import com.nachtraben.soundstage.util.WorldAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;

public final class SpeakerDance {

    private SpeakerDance() {}

    // What this game last heard of a receiver it plays: the client registers its own, a dedicated server none.
    public interface Readings {
        double master(BlockPos receiver);

        int limit(BlockPos receiver);
    }

    private static final Readings UNHEARD = new Readings() {
        @Override
        public double master(BlockPos receiver) {
            return 1.0;
        }

        @Override
        public int limit(BlockPos receiver) {
            return ReachLimit.DEFAULT;
        }
    };

    private static volatile Readings heard = UNHEARD;

    public static void listenWith(Readings readings) {
        heard = readings;
    }

    private static final int EVENT_INTERVAL_TICKS = 20;

    private static final double JUKEBOX_EVENT_RADIUS = 10.0;

    private static final double PARROT_RADIUS = 3.46;
    // Mobs dance to a speaker only this near, however far its sound carries, so one entity query stays small.
    private static final double MAX_DANCE_RANGE = 32.0;

    private static boolean wasAnnouncing(SpeakerBlockEntity speaker) {
        return speaker.danceAnnouncing;
    }

    // Mobs and listening blocks hear a playing speaker, not one turned down to nothing; buffering keeps them going.
    static void serverTick(ServerLevel level, BlockPos pos, SpeakerBlockEntity speaker) {
        boolean transport = isProducingAudio(level, speaker);
        speaker.setPlayingSynced(transport);
        boolean playing = transport && sounds(level, speaker);

        if (Math.floorMod(level.getGameTime() + pos.asLong(), EVENT_INTERVAL_TICKS) != 0) return;
        if (!playing && !wasAnnouncing(speaker)) return;
        speaker.danceAnnouncing = playing;

        BlockState state = level.getBlockState(pos);
        level.gameEvent(playing ? GameEvent.JUKEBOX_PLAY : GameEvent.JUKEBOX_STOP_PLAY, pos,
                GameEvent.Context.of(state));

        double radius = Math.max(danceRange(level, speaker), JUKEBOX_EVENT_RADIUS);
        for (Allay allay : level.getEntitiesOfClass(Allay.class, new AABB(pos).inflate(radius))) {
            allay.setJukeboxPlaying(pos, playing);
        }
    }

    static void clientTick(Level level, BlockPos pos, SpeakerBlockEntity speaker) {
        if (Math.floorMod(level.getGameTime() + pos.asLong(), EVENT_INTERVAL_TICKS) != 0) return;
        boolean playing = speaker.isPlaying() && sounds(level, speaker);
        if (!playing && !wasAnnouncing(speaker)) return;
        speaker.danceAnnouncing = playing;

        double radius = Math.max(danceRange(level, speaker), PARROT_RADIUS);
        for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class,
                new AABB(pos).inflate(radius))) {
            entity.setRecordPlayingNearby(pos, playing);
        }
    }

    // How far the music carries for mobs: where the speaker alone is clearly noticed on a clear day at its receiver's
    // volume now, up to a fixed bound.
    public static double danceRange(Level level, SpeakerBlockEntity speaker) {
        BlockPos receiver = speaker.getReceiverPos();
        double master = receiver == null ? 1.0 : masterOf(level, receiver);
        int limit = level instanceof ServerLevel ? ReachLimit.of(ReceiverAudiences.limit()) : heard.limit(receiver);
        AcousticsData data = AcousticsData.current();
        double masterDb = master <= 0.0 ? Double.NEGATIVE_INFINITY
                : 20.0 * Math.log10(Math.min(master, data.volume().maxMaster()));
        double trimDb = Volume.trimDb(speaker.getVolumePercent() / 100.0);
        return Math.min(MAX_DANCE_RANGE, speaker.danceReach.blocks(data, data.kinds().of(speaker.kind().acoustics()),
                masterDb, trimDb, Ambient.CLEAR_DAY, limit, data.reach().rules().noticeDb()));
    }

    public static boolean sounds(Level level, SpeakerBlockEntity speaker) {
        BlockPos receiver = speaker.getReceiverPos();
        double master = receiver == null ? 1.0 : masterOf(level, receiver);
        return Volume.sounds(master, speaker.getVolumePercent() / 100.0);
    }

    private static double masterOf(Level level, BlockPos receiver) {
        if (level.isClientSide()) return heard.master(receiver);
        if (!(WorldAccess.blockEntityIfLoaded(level, receiver) instanceof IAudioReceiver held)) return 1.0;
        ReceiverAudience<ServerPlayer> audience = ReceiverAudiences.of((ServerLevel) level, receiver);
        int lift = audience == null ? 0 : audience.liftSteps();
        return AcousticsData.current().volume().playedGain(held.getVolume(), PlayedLevel.db(lift));
    }

    private static boolean isProducingAudio(ServerLevel level, SpeakerBlockEntity speaker) {
        BlockPos receiverPos = speaker.getReceiverPos();
        if (receiverPos == null) return false;
        TrackScheduler scheduler = AudioManagerState.scheduler(receiverPos, level);
        return scheduler != null && scheduler.isActivelyPlaying();
    }
}
