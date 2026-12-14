package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.client.armaweave.ArmaWeaveScreens;
import dev.armadeus.armalib.ui.StreamingTexture;
import dev.armadeus.armalib.ui.surface.WorldSurface;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

// A page drawn to a texture over a picture: its surface, and the name the game draws the texture by once it has drawn.
final class PageTexture {
    private static int nextId;
    private final String kind;
    private @Nullable WorldSurface surface;
    private @Nullable ResourceLocation id;

    PageTexture(String kind) {
        this.kind = kind;
    }

    // A new surface for the page, in CSS px at scale texels to the px, in place of any before it.
    WorldSurface open(String page, Object model, float width, float height, float scale, boolean mipmapped) {
        close();
        surface = new WorldSurface(ArmaWeaveScreens.cards(), page, model, width, height, scale, true, mipmapped);
        return surface;
    }

    @Nullable WorldSurface surface() {
        return surface;
    }

    // Each frame the picture is shown, so the page keeps drawing while it is out of the world itself.
    void seen(float area) {
        if (surface != null) surface.seen(area);
    }

    long composites() {
        return surface == null ? 0 : surface.composites();
    }

    // The page's picture once it has drawn; null until then.
    @Nullable StreamingTexture texture() {
        if (surface == null) return null;
        StreamingTexture texture = surface.texture();
        return texture.width() == 0 ? null : texture;
    }

    // The picture's name in the game, registered on first use; null until the page has drawn.
    @Nullable ResourceLocation id() {
        StreamingTexture texture = texture();
        if (texture == null) return null;
        if (id == null) {
            id = ResourceLocation.fromNamespaceAndPath("soundstage", kind + "/" + nextId++);
            Minecraft.getInstance().getTextureManager().register(id, texture);
        }
        return id;
    }

    void close() {
        if (surface != null) surface.close();
        if (id != null) Minecraft.getInstance().getTextureManager().release(id);
        surface = null;
        id = null;
    }
}
