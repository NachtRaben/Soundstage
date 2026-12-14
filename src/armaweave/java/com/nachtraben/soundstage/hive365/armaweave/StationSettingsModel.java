package com.nachtraben.soundstage.hive365.armaweave;

import com.nachtraben.soundstage.client.armaweave.PageGame;
import com.nachtraben.soundstage.client.armaweave.PageHost;
import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.core.hive365.HiveNames;
import com.nachtraben.soundstage.core.hive365.StationPalette;
import com.nachtraben.soundstage.core.hive365.StationVote;
import com.nachtraben.soundstage.core.hive365.VoteRequest;
import dev.armadeus.armaweave.bind.UiAction;
import java.util.Random;
import lombok.Getter;

// A player's own station settings: the name their votes carry and whether the look follows the cover's colours. The
// first vote opens it too, and then its button sends that vote once the name is saved.
public final class StationSettingsModel {
    private final String account;
    private final String server;
    private final Runnable vote;
    private final Random random = new Random();
    private final StationVote pending;
    private final String actionLabel;
    private final PageHost host;
    @Getter
    private String name;
    @Getter
    private final String colours;
    @Getter
    private boolean matchArtwork;

    public StationSettingsModel(String account, String server, StationVote pending, String actionLabel,
                                StationPalette.Tokens tokens, Runnable vote, PageHost host) {
        this.host = host;
        this.colours = HivePopups.colours(tokens);
        this.pending = pending;
        this.actionLabel = actionLabel;
        this.account = account;
        this.server = server == null ? "" : server;
        this.vote = vote;
        String saved = VoteRequest.name(SoundstageAppearance.get().stationVoteName());
        this.name = saved.isEmpty() ? account : saved;
        this.matchArtwork = SoundstageAppearance.get().stationMatchArtwork();
    }

    // A server that votes for its players names them itself, so nobody can vote there as someone else.
    public boolean isKeyed() {
        return !server.isEmpty();
    }

    public String getLockedName() {
        return VoteRequest.attributed(account, server);
    }

    public boolean isVoting() {
        return vote != null;
    }

    // The prompt takes the pressed button's own icon and wording, as the apps' name sheet does.
    public String getIcon() {
        if (pending == null) return "icon:pencil";
        return switch (pending) {
            case CHOON -> "icon:thumbs-up";
            case POON -> "icon:thumbs-down";
            case DJFTW -> "icon:djftw";
        };
    }

    public String getActionLabel() {
        return actionLabel;
    }

    @UiAction
    public void name(String value) {
        name = HiveTextModel.clean(value, VoteRequest.MAX_NAME);
    }

    @UiAction
    public void suggest() {
        name = HiveNames.generate(random);
    }

    @UiAction
    public void matchArtwork(boolean on) {
        matchArtwork = on;
        var appearance = SoundstageAppearance.get();
        if (on != appearance.stationMatchArtwork()) appearance.setStationMatchArtwork(on);
    }

    @UiAction
    public void save() {
        if (!isKeyed()) {
            String chosen = VoteRequest.name(name);
            SoundstageAppearance.get().setStationVoteName(chosen.isEmpty() ? VoteRequest.name(account) : chosen);
        }
        host.leave(PageGame.GAME::closeScreen);
        if (vote != null) vote.run();
    }

    @UiAction
    public void close() {
        host.leave(PageGame.GAME::closeScreen);
    }
}
