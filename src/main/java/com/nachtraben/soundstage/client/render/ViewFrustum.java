package com.nachtraben.soundstage.client.render;

//? if >=26.1 {
/*import dev.armadeus.armalib.render.Cameras;
import net.minecraft.client.Camera;
*///?} else if <1.21.11 {
import com.nachtraben.soundstage.mixin.client.LevelRendererFrustumMixin;
import net.minecraft.client.Minecraft;
//?}
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

public final class ViewFrustum {
    private ViewFrustum() {}

    @Nullable
    private static Frustum prepared;

    public static void prepared(Frustum frustum) {
        prepared = frustum;
    }

    @Nullable
    static Frustum current() {
        //? if >=26.1 {
        /*Camera camera = Cameras.main();
        if (camera == null) return null;
        Frustum captured = camera.getCapturedFrustum();
        return captured != null ? captured : camera.getCullFrustum();
        *///?} else if >=1.21.11 {
        /*return prepared;
        *///?} else {
        return ((LevelRendererFrustumMixin) Minecraft.getInstance().levelRenderer).soundstage$cullingFrustum();
        //?}
    }

    // A shadow pass has its own camera, so it keeps drawing what the player's view leaves out.
    static boolean outside(@Nullable AABB bounds) {
        if (bounds == null || IrisCompat.isRenderingShadows()) return false;
        Frustum frustum = current();
        return frustum != null && !frustum.isVisible(bounds);
    }
}
