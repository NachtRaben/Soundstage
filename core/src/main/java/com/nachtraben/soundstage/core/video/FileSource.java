package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.container.ByteSource;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

// A file in the media folder, read by range for the media module's demuxers.
public final class FileSource implements ByteSource, FailingSource {

    private final FileChannel channel;
    private final long length;
    private volatile IOException failure;

    public FileSource(Path file) throws IOException {
        this.channel = FileChannel.open(file, StandardOpenOption.READ);
        this.length = channel.size();
    }

    @Override
    public long length() {
        return length;
    }

    @Override
    public byte[] read(long offset, int len) {
        if (offset < 0 || offset >= length || len <= 0) return new byte[0];
        ByteBuffer buffer = ByteBuffer.allocate((int) Math.min(len, length - offset));
        try {
            while (buffer.hasRemaining()) {
                if (channel.read(buffer, offset + buffer.position()) < 0) break;
            }
        } catch (IOException e) {
            if (failure == null) failure = e;
            return Arrays.copyOf(buffer.array(), buffer.position());
        }
        return buffer.position() == buffer.capacity() ? buffer.array()
                : Arrays.copyOf(buffer.array(), buffer.position());
    }

    @Override
    public IOException failure() {
        return failure;
    }

    @Override
    public void close() {
        try {
            channel.close();
        } catch (IOException ignored) {
        }
    }
}
