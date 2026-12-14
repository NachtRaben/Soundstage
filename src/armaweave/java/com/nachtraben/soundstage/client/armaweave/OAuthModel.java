package com.nachtraben.soundstage.client.armaweave;

import dev.armadeus.armalib.ui.UiLinks;
import dev.armadeus.armaweave.bind.UiAction;
import lombok.Getter;

import java.net.URI;

// The YouTube sign-in the server asked this player for: Google's address and the code to type there.
public final class OAuthModel {
    @Getter
    private final String address;
    @Getter
    private final String code;
    @Getter
    private String status = "";

    private final PageWorld game;

    public OAuthModel(PageWorld game, String address, String code) {
        this.game = game;
        this.address = address;
        this.code = code;
    }

    @UiAction
    public void openPage() {
        UiLinks.open(URI.create(address));
        status = game.text("gui.soundstage.oauth.opened");
    }

    @UiAction
    public void copyCode() {
        game.copy(code);
        status = game.text("gui.soundstage.oauth.copied");
    }

    @UiAction
    public void close() { game.closeScreen(); }
}
