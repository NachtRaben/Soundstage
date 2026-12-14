package com.nachtraben.soundstage.core.video;

import java.io.IOException;

// A source that can fail part-way says why, so a short read is told apart from the end of the file.
public interface FailingSource {
    IOException failure();
}
