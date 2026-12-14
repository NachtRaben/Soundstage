package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.core.video.PictureCopy;
import com.nachtraben.soundstage.core.video.SurroundTap;
import com.nachtraben.soundstage.core.video.RunListener;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioProcessingContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Closeable;
import java.io.IOException;
import java.util.function.LongSupplier;

// A pass run whose pictures are copied on their way to the relay; its sound plays as the pass's does.
final class CopyingRun implements CopyRun {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private final CopyRun pass;
    private final PictureCopy.Input input;
    private final PictureCopy.Target target;
    private final PictureCopy.Opener opener;
    private final String name;
    private volatile PictureCopy copy;

    CopyingRun(CopyRun pass, PictureCopy.Input input, PictureCopy.Target target, PictureCopy.Opener opener,
               String name) {
        this.pass = pass;
        this.input = input;
        this.target = target;
        this.opener = opener;
        this.name = name;
    }

    @Override
    public Playing play(RunListener listener, AudioProcessingContext context, long startMillis,
                        String describes, LongSupplier madeMillis, SurroundTap tap) throws IOException {
        PictureCopy made = new PictureCopy(listener, input, target, opener, this::stopped);
        copy = made;
        Playing playing;
        try {
            playing = pass.play(made, context, startMillis, describes, madeMillis, tap);
        } catch (IOException | RuntimeException e) {
            made.close();
            throw e;
        }
        return new Playing() {
            @Override
            public void provide() throws Exception {
                playing.provide();
            }

            @Override
            public void flush() {
                playing.flush();
                made.finish();
            }

            @Override
            public void close() throws Exception {
                try {
                    playing.close();
                } finally {
                    made.close();
                }
            }
        };
    }

    // An encoder that opened and stopped on its own error before its first picture is told as a refusal; a refused open
    // is told where it was opened.
    private void stopped(String why) {
        PictureCopy made = copy;
        String encoder = made == null ? "" : made.encoderName();
        if (made != null && made.lost() == PictureCopy.Lost.REFUSED && !encoder.isEmpty()) {
            ServerEncoders.INSTANCE.refused(encoder, target.card(), target.stream().codec().label(), why);
            return;
        }
        LOGGER.debug("The copy of {} stopped making pictures: {}", name, why);
    }

    PictureCopy.Target target() {
        return target;
    }

    // The copy's figures for the operators' view, or null before it plays.
    PictureCopy copy() {
        return copy;
    }

    @Override
    public void abandon() {
        pass.abandon();
    }

    @Override
    public boolean isAbandoned() {
        return pass.isAbandoned();
    }

    @Override
    public CopyingRun owning(Closeable closeable) {
        pass.owning(closeable);
        return this;
    }

    @Override
    public void close() {
        pass.close();
    }
}
