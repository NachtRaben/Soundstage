package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.client.RemotePanels;
import com.nachtraben.soundstage.client.audio.AudioDecoder;
import com.nachtraben.soundstage.core.view.ReceiverView;
import com.nachtraben.soundstage.core.BlendLayer;
import com.nachtraben.soundstage.core.PackedLight;
import com.nachtraben.soundstage.item.RemoteItem;
import com.nachtraben.soundstage.util.ItemData;
import dev.armadeus.armalib.render.ArmaItemRenderer;
import dev.armadeus.armalib.render.DrawTarget;
import dev.armadeus.armalib.render.ItemView;
import net.minecraft.client.Minecraft;
import net.minecraft.core.GlobalPos;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.function.Consumer;

public final class RemoteItemRenderer extends ArmaItemRenderer<RemoteItemRenderer.Look> {

    public record Look(SpeakerFinish finish, float flash, RemoteRenderer.Panel panel, boolean icon) {}

    private record BodyKey(SpeakerFinish finish, int overlay) {}

    private record PanelKey(RemoteRenderer.Panel panel, int overlay) {}

    private record PanelGlowKey(RemoteRenderer.Panel panel, int overlay) {}

    private record IconKey(SpeakerFinish finish, int overlay) {}

    private record GlowKey(int overlay) {}

    private static final StaticMesh BODY = new StaticMesh();
    private static final StaticMesh PANEL = new StaticMesh();
    private static final StaticMesh PANEL_GLOW = new StaticMesh();
    private static final StaticMesh ICON = new StaticMesh();
    private static final StaticMesh GLOW = new StaticMesh();

    static final long FLASH_NANOS = 150_000_000L;
    static final long FLASH_FULL_NANOS = 110_000_000L;

    @Override
    protected Look extract(ItemStack stack, ItemView view) {
        if (view.icon()) return new Look(finishOf(stack), 0f, RemoteRenderer.Panel.DARK, true);
        return new Look(finishOf(stack), view.held() ? flashOf(stack) : 0f, panelOf(stack), false);
    }

    @Override
    protected void render(Look look, ItemView view, PoseStack poseStack, DrawTarget target, int rawLight,
                          int overlay) {
        int light = PackedLight.whole(rawLight);
        if (look.icon()) {
            drawIcon(look.finish(), poseStack, GeometrySinks.of(poseStack, target, false), light, overlay);
            return;
        }
        draw(look.finish(), look.flash(), look.panel(), poseStack,
                GeometrySinks.of(poseStack, target, view.levelQueued()), light, overlay);
    }

    @Override
    protected void extents(Consumer<Vector3fc> output) {
        for (int corner = 0; corner < 8; corner++) {
            output.accept(new Vector3f((corner & 1) == 0 ? 5.6f / 16f : 10.4f / 16f,
                    ((corner >> 1) & 1) == 0 ? 7.3f / 16f : 8.9f / 16f,
                    ((corner >> 2) & 1) == 0 ? 2.0f / 16f : 13.1f / 16f));
        }
    }

    private static SpeakerFinish finishOf(ItemStack stack) {
        SpeakerFinish stored = ItemData.finish(stack);
        return stored != null ? stored : SpeakerFinish.DEFAULT;
    }

    // Drawing a linked remote asks the server for its receiver's settings; dark until they come, out of reach or in
    // another dimension.
    static RemoteRenderer.Panel panelOf(ItemStack stack) {
        GlobalPos link = ItemData.remoteLink(stack);
        var level = Minecraft.getInstance().level;
        if (link == null || level == null || !level.dimension().equals(link.dimension())) {
            return RemoteRenderer.Panel.DARK;
        }
        ReceiverView.Controls shown = RemotePanels.drawn(link.pos());
        if (shown == null) return RemoteRenderer.Panel.DARK;
        var heard = AudioDecoder.getReceiver(link.pos());
        boolean signal = heard != null && heard.receiving();
        return new RemoteRenderer.Panel(shown.playing(), shown.loopMode() != 0, shown.shuffle(), shown.locked(),
                signal);
    }

    private static float flashOf(ItemStack stack) {
        var player = Minecraft.getInstance().player;
        if (player == null || (player.getMainHandItem() != stack && player.getOffhandItem() != stack)) return 0f;
        InteractionHand hand = RemoteItem.flashHand();
        if (hand == null || player.getItemInHand(hand) != stack) return 0f;
        long elapsed = System.nanoTime() - RemoteItem.flashNanos();
        if (elapsed < 0 || elapsed >= FLASH_NANOS) return 0f;
        if (elapsed <= FLASH_FULL_NANOS) return 1f;
        return (FLASH_NANOS - elapsed) / (float) (FLASH_NANOS - FLASH_FULL_NANOS);
    }

    private static void drawIcon(SpeakerFinish finish, PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        poseStack.pushPose();
        poseStack.translate(0.5D, 0.5D, 0.5D);
        try {
            IconKey key = new IconKey(finish, overlay);
            ICON.render(key, light, poseStack, sink, key, RemoteItemRenderer::buildIcon);
            CabinetRenderer.renderClearShell(RemoteRenderer.ICON_CLEAR_SHELL, finish, poseStack, sink, light, overlay);
        } finally {
            poseStack.popPose();
        }
    }

    private static void draw(SpeakerFinish finish, float flash, RemoteRenderer.Panel panel, PoseStack poseStack,
                             GeometrySink sink, int light, int overlay) {
        final int lit = light;
        poseStack.pushPose();
        poseStack.translate(0.5D, 0.5D, 0.5D);
        try {
            BodyKey bodyKey = new BodyKey(finish, overlay);
            BODY.render(bodyKey, lit, poseStack, sink, bodyKey, RemoteItemRenderer::buildBody);
            PanelKey panelKey = new PanelKey(panel, overlay);
            PANEL.render(panelKey, lit, poseStack, sink, panelKey, RemoteItemRenderer::buildPanel);
            CabinetRenderer.renderClearShell(RemoteRenderer.CLEAR_SHELL, finish, poseStack, sink, lit, overlay);
            if (!panel.equals(RemoteRenderer.Panel.DARK)) {
                PanelGlowKey glowKey = new PanelGlowKey(panel, overlay);
                PANEL_GLOW.renderBlended(BlendLayer.OVER, glowKey, RenderLight.FULL_BRIGHT, poseStack, sink, glowKey,
                        RemoteItemRenderer::buildPanelGlow);
            }
            if (flash > 0f) {
                GlowKey glowKey = new GlowKey(overlay);
                GLOW.renderBlended(BlendLayer.OVER, glowKey, RenderLight.FULL_BRIGHT, flash, flash, flash,
                        poseStack, sink, glowKey, RemoteItemRenderer::buildGlow);
            }
        } finally {
            poseStack.popPose();
        }
    }

    // Each bake is built from its key alone, so a frame that finds the bake makes no builder.
    private static void buildIcon(PoseStack scratch, GeometrySink sink, IconKey key, int light) {
        RemoteRenderer.icon(key.finish(), sink, light, key.overlay());
    }

    private static void buildBody(PoseStack scratch, GeometrySink sink, BodyKey key, int light) {
        RemoteRenderer.body(key.finish(), sink, light, key.overlay());
    }

    private static void buildPanel(PoseStack scratch, GeometrySink sink, PanelKey key, int light) {
        RemoteRenderer.panel(key.panel(), sink, light, key.overlay());
    }

    private static void buildPanelGlow(PoseStack scratch, GeometrySink sink, PanelGlowKey key, int light) {
        RemoteRenderer.panelGlow(key.panel(), sink, SoundstageRenderTypes.eyes(RemoteRenderer.HALO), key.overlay());
    }

    private static void buildGlow(PoseStack scratch, GeometrySink sink, GlowKey key, int light) {
        RemoteRenderer.glow(sink, SoundstageRenderTypes.eyes(RemoteRenderer.LENS_LIGHT),
                SoundstageRenderTypes.eyes(RemoteRenderer.HALO), key.overlay());
    }
}
