package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.view.ReceiverView;
import com.nachtraben.soundstage.client.armaweave.map.NodeMap;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.CompletableFuture;

// Made and read the first time the player aims at a receiver after the game starts, then dropped: a page's first open
// paid for this code's first run (its classes loading, about 20 ms), not for its work, a fraction of a millisecond.
final class ReceiverPrep {
    private static boolean warmed;
    // One step a tick, so that first run is spread over the aim instead of landing in one frame.
    private static final ArrayDeque<Runnable> steps = new ArrayDeque<>();

    private ReceiverPrep() {
    }

    static void tick() {
        Runnable step = steps.poll();
        if (step != null) {
            step.run();
            return;
        }
        if (warmed) return;
        PagePos at = PageGame.GAME.aimedReceiver();
        if (at == null) return;
        warmed = true;
        ReceiverView sample = sample(at);
        List<NodeMap.Node> nodes = new SpeakersPart(PageGame.GAME, at, () -> sample, sent -> { },
                () -> false).nodes();
        // The map's layout is plain data, so it runs off the render thread.
        CompletableFuture.runAsync(() -> SpeakersPart.view(PageGame.GAME, nodes));
        steps.add(() -> new DisplaysPart(PageGame.GAME, () -> sample, sent -> { }, () -> false, () -> false,
                () -> { })
                .getWalls());
        steps.add(() -> {
            ReceiverModel model = new ReceiverModel(PageGame.GAME, at, false, sent -> { });
            steps.add(() -> receiver(model.getReceiver()));
            steps.add(() -> player(model.getPlayer()));
            steps.add(() -> subtitles(model.getYou()));
            steps.add(() -> stats(model.getStats()));
        });
    }

    // A made-up view with a speaker either side and a display, so the tabs' layout code runs before the page opens.
    private static ReceiverView sample(PagePos at) {
        List<ReceiverView.Member> members = List.of(
                new ReceiverView.Member(PageGame.block(new PagePos(at.x() - 3, at.y(), at.z())).asLong(), "MAIN",
                        ChannelMode.LEFT),
                new ReceiverView.Member(PageGame.block(new PagePos(at.x() + 3, at.y(), at.z())).asLong(), "MAIN",
                        ChannelMode.RIGHT));
        ReceiverView.Displays displays = new ReceiverView.Displays(List.of(new ReceiverView.Wall(
                PageGame.block(new PagePos(at.x(), at.y() + 2, at.z())).asLong(), 2, 1, 2, false)), 0);
        return new ReceiverView(ReceiverView.Controls.DEFAULT, ReceiverView.Track.NONE, List.of(), members, displays);
    }

    private static void receiver(ReceiverModel.ReceiverPart part) {
        part.getName();
        part.isEditable();
        part.isCanLock();
        part.getLockHint();
        part.getShareTitle();
        part.getDecoder();
        part.isSetupNeeded();
    }

    private static void player(ReceiverModel.PlayerPart part) {
        part.getCurrent();
        part.getElapsed().get();
        part.getPosition().get();
        part.getAudioTrack();
        part.getAddLabel();
    }

    private static void subtitles(ViewerChoices you) {
        you.getSubtitleTracks();
        you.getSubtitleTrack();
    }

    private static void stats(StatsModel stats) {
        stats.isWaiting();
    }
}
