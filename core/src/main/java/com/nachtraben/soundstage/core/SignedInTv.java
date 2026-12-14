package com.nachtraben.soundstage.core;

import dev.lavalink.youtube.clients.Tv;

import java.util.function.BooleanSupplier;

// YouTube's TV client only plays for a signed-in server, so it stands aside while signed out and no restart is needed.
public final class SignedInTv extends Tv {
    private final BooleanSupplier signedIn;

    public SignedInTv(BooleanSupplier signedIn) {
        this.signedIn = signedIn;
    }

    @Override
    public boolean supportsFormatLoading() {
        return signedIn.getAsBoolean() && super.supportsFormatLoading();
    }
}
