package com.nachtraben.soundstage.core.video;

import java.io.IOException;

// A run's file or stream that failed to read, as against a film that could not be decoded or a copy that failed.
public final class SourceFailure extends IOException {

    public SourceFailure(String message) {
        super(message);
    }

    public SourceFailure(IOException cause) {
        super(cause.getMessage(), cause);
    }

    // Whether the failure, or one it carries, is a source's.
    public static boolean in(Throwable failure) {
        for (Throwable at = failure; at != null; at = at.getCause()) {
            if (at instanceof SourceFailure) return true;
            if (at.getCause() == at) return false;
        }
        return false;
    }
}
