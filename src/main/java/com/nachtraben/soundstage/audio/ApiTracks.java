package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.util.PlayerMessage;
import com.nachtraben.soundstage.addon.Addons;
import com.nachtraben.soundstage.addon.ReceiverHooks;
import com.nachtraben.soundstage.api.receiver.EndReason;
import com.nachtraben.soundstage.api.receiver.Loop;
import com.nachtraben.soundstage.api.receiver.Placement;
import com.nachtraben.soundstage.api.receiver.QueuedTrack;
import com.nachtraben.soundstage.api.receiver.ReceiverKey;
import com.nachtraben.soundstage.api.receiver.StartRequest;
import com.nachtraben.soundstage.api.receiver.Track;
import com.nachtraben.soundstage.api.receiver.Verdict;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.core.SourceKey;
import com.nachtraben.soundstage.core.TrackText;
import com.nachtraben.soundstage.hive365.StationsLibrary;
import com.nachtraben.soundstage.network.ReceiverNoticeS2CPacket.Severity;
import com.nachtraben.soundstage.util.ServerTasks;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

// Soundstage's tracks as the add-on API describes them, and the events and gate questions one receiver sends.
final class ApiTracks implements ReceiverEvents {
    static final String NOT_ALLOWED = PlayerMessage.NOT_ALLOWED;
    static final String BROADCAST_PREFIX = "soundstage-broadcast:";

    private final ServerLevel level;
    private final BlockPos pos;
    private final ReceiverKey key;

    // One scheduler serves one receiver, so its events keep one key, even after a carried speaker is put away.
    ApiTracks(ServerLevel level, BlockPos pos) {
        this.level = level;
        this.pos = pos.immutable();
        this.key = ReceiverDirectory.key(level, this.pos);
    }

    private ReceiverHandle handle() {
        return ReceiverDirectory.handle(level, pos, key);
    }

    static Track of(AudioTrack track, @Nullable UUID addedBy) {
        AudioTrackInfo info = track.getInfo();
        String identifier = info.identifier == null ? "" : info.identifier;
        boolean addon = Addons.resolverFor(identifier) != null;
        String link = addon || info.uri == null ? identifier : info.uri;
        return Track.builder(TrackText.title(info))
                .artist(TrackText.artist(info))
                .source(source(track, identifier, addon))
                .link(track instanceof LiveInputTrack && !identifier.startsWith(BROADCAST_PREFIX) ? "" : link)
                .lengthMillis(info.isStream || info.length == Long.MAX_VALUE ? Track.UNKNOWN_LENGTH : info.length)
                .live(info.isStream)
                .addedBy(addedBy)
                .build();
    }

    private static String source(AudioTrack track, String identifier, boolean addon) {
        if (track instanceof LiveInputTrack) return identifier.startsWith(BROADCAST_PREFIX) ? "broadcast" : "share";
        AudioTrackInfo info = track.getInfo();
        if (StationsLibrary.takesOver(info.uri) || StationsLibrary.takesOver(identifier)) return "station";
        if (addon) return addonSource(identifier);
        String key = SourceKey.forUrl(info.uri != null ? info.uri : identifier);
        return key.equals(SourceKey.OTHER) || key.equals(SourceKey.UNKNOWN) ? "web" : key;
    }

    // An add-on library's <addon>:<library>, else the claiming resolver's prefix without its closing colon.
    static String addonSource(String identifier) {
        int second = identifier.indexOf(':', identifier.indexOf(':') + 1);
        if (second > 0 && Addons.enabledLibrary(identifier.substring(0, second)) != null) {
            return identifier.substring(0, second);
        }
        Addons.Resolver resolver = Addons.resolverFor(identifier);
        String prefix = resolver == null ? identifier : resolver.prefix();
        return prefix.endsWith(":") && prefix.length() > 1 ? prefix.substring(0, prefix.length() - 1) : prefix;
    }

    static int place(Placement placement) {
        return switch (placement) {
            case END -> AudioManager.PLACE_END;
            case NEXT -> AudioManager.PLACE_NEXT;
            case NOW -> AudioManager.PLACE_NOW;
        };
    }

    static Loop loop(int mode) {
        return switch (mode) {
            case 1 -> Loop.TRACK;
            case 2 -> Loop.QUEUE;
            default -> Loop.OFF;
        };
    }

    static int loopMode(Loop loop) {
        return switch (loop) {
            case OFF -> 0;
            case TRACK -> 1;
            case QUEUE -> 2;
        };
    }

    // An add-on's reason, shown as written; a blank one is Soundstage's own "not allowed" line.
    static PlayerText reason(Verdict verdict) {
        PlayerText text = reasonText(verdict.reason());
        return text != null ? text : PlayerText.of(NOT_ALLOWED);
    }

    static @Nullable PlayerText reasonText(@Nullable String reason) {
        if (reason == null || reason.isBlank()) return null;
        StringBuilder plain = new StringBuilder(Math.min(reason.length(), Verdict.MAX_REASON));
        for (int i = 0; i < reason.length() && plain.length() < Verdict.MAX_REASON; i++) {
            char c = reason.charAt(i);
            plain.append(Character.isISOControl(c) ? ' ' : c);
        }
        return PlayerText.literal(plain.toString().strip());
    }

    @Override
    public @Nullable PlayerText refusal(AudioTrack track, Start start) {
        if (!ReceiverHooks.hasStartGates()) return null;
        Verdict verdict = ReceiverHooks.start(new StartRequest(handle(),
                of(track, start.addedBy()), start.cause(), start.asker()));
        return verdict.allowed() ? null : reason(verdict);
    }

    @Override
    public void refused(TrackScheduler scheduler, Start start, PlayerText text) {
        UUID asker = start.asker();
        ServerTasks.post(level.getServer(), () -> {
            ServerPlayer player = asker == null ? null : level.getServer().getPlayerList().getPlayer(asker);
            if (player != null) scheduler.refuse(player, text);
            else AudioManager.get().notifyReceiver(pos, level, scheduler, text, Severity.REFUSED);
        });
    }

    @Override
    public void started(AudioTrack track, Start start) {
        if (!ReceiverHooks.hasListeners()) return;
        Track value = of(track, start.addedBy());
        ReceiverHooks.post("started", listener -> listener.started(handle(), value,
                start.cause()));
    }

    @Override
    public void paused(AudioTrack track, @Nullable UUID addedBy) {
        if (!ReceiverHooks.hasListeners()) return;
        Track value = of(track, addedBy);
        ReceiverHooks.post("paused", listener -> listener.paused(handle(), value));
    }

    @Override
    public void resumed(AudioTrack track, @Nullable UUID addedBy) {
        if (!ReceiverHooks.hasListeners()) return;
        Track value = of(track, addedBy);
        ReceiverHooks.post("resumed", listener -> listener.resumed(handle(), value));
    }

    @Override
    public void ended(AudioTrack track, @Nullable UUID addedBy, EndReason reason) {
        if (!ReceiverHooks.hasListeners()) return;
        Track value = of(track, addedBy);
        ReceiverHooks.post("ended", listener -> listener.ended(handle(), value, reason));
    }

    @Override
    public void queued(long entryId, AudioTrack track, @Nullable UUID addedBy) {
        if (!ReceiverHooks.hasListeners()) return;
        QueuedTrack entry = new QueuedTrack(entryId, of(track, addedBy));
        ReceiverHooks.post("queued", listener -> listener.queued(handle(), entry));
    }
}
