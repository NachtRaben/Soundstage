package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.client.video.media.FrameParams;
import com.nachtraben.soundstage.core.video.PictureParams;
import com.nachtraben.soundstage.core.video.PictureUpscale;
import com.nachtraben.soundstage.core.video.VideoStream;
import dev.armadeus.armalib.ui.StageRing;
import dev.armadeus.armalib.ui.StreamingTexture;
import dev.armadeus.armaweave.gpu.StagedFrame;
import dev.armadeus.armaweave.host.VideoFrame;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

import java.nio.ByteBuffer;

// The render thread's textures for one receiver: a staged picture's planes copied in by the GPU, then drawn to the
// picture texture at the size its screens want.
final class PictureUpload {
    private final ResourceLocation textureId;
    private final ByteBuffer params = ByteBuffer.allocateDirect(PictureParams.PARAMS * 4);
    private final FrameParams writer = new FrameParams();
    private VideoTexture texture;
    private VideoTexture planes;
    private VideoTexture planeParams;
    private int width;
    private int height;
    private int atlasWidth;
    private int atlasHeight;
    private int bytesPerSample = 1;

    PictureUpload(ResourceLocation textureId) {
        this.textureId = textureId;
    }

    boolean ready() {
        return texture != null;
    }

    ResourceLocation textureId() {
        return textureId;
    }

    // Render thread: false with nothing drawn for a picture no buffer took, or one staged in another ring.
    boolean upload(StageRing<StreamingTexture> ring, VideoFrame frame, VideoStream stream, int cellsWide,
                   int cellsHigh) {
        if (!GpuCompose.available() || ring == null || !(frame.texture() instanceof StagedFrame staged)) return false;
        if (texture == null) {
            texture = VideoTexture.create();
            Minecraft.getInstance().getTextureManager().register(textureId, texture);
            planes = VideoTexture.plane("soundstage video planes");
            planeParams = VideoTexture.plain("soundstage video colours");
            planeParams.allocate(PictureParams.PARAMS, 1);
        }
        width = frame.width();
        height = frame.height();
        atlasWidth = StageRing.width(frame);
        atlasHeight = StageRing.height(frame);
        bytesPerSample = FrameParams.bytesPerSample(frame);
        planes.allocate(atlasWidth, atlasHeight);
        if (!ring.commit(staged, planes)) return false;
        long size = bytesPerSample > 1 ? PictureUpscale.pack(width, height)
                : PictureUpscale.output(width, height, cellsWide, cellsHigh);
        int outWidth = PictureUpscale.width(size), outHeight = PictureUpscale.height(size);
        writer.write(frame, stream, params);
        PictureParams.writeOutput(params, outWidth, outHeight);
        planeParams.write(params, 0, 0, PictureParams.PARAMS, 1);
        texture.allocate(outWidth, outHeight);
        GpuCompose.picture(planes, planeParams, texture);
        texture.fillMipmaps();
        return true;
    }

    void release() {
        if (texture == null) return;
        VideoTexture picture = texture, planeTexture = planes, paramTexture = planeParams;
        texture = null;
        planes = null;
        planeParams = null;
        PresenterStager.onRenderThread(() -> {
            planeTexture.free();
            paramTexture.free();
            VideoTexture.unregister(textureId, picture);
        });
    }
}
