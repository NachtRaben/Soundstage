package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nachtraben.soundstage.block.ReceiverBlockEntity;
import com.nachtraben.soundstage.block.speaker.SpeakerBlockEntity;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.util.ItemData;
import dev.armadeus.armalib.render.ArmaItemRenderer;
import dev.armadeus.armalib.render.DrawTarget;
import dev.armadeus.armalib.render.ItemView;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;

public final class BlockItemRenderer extends ArmaItemRenderer<BlockItemRenderer.Display> {

    public record Display(BlockState state, SpeakerFinish finish) {
        public Block block() {
            return state.getBlock();
        }
    }

    private static final int MAX_DISPLAYS = 64;

    private final Map<Display, BlockEntity> displays = new HashMap<>();
    private final Map<Block, SpeakerFinish> defaults = new HashMap<>();
    private final SpeakerBlockEntityRenderer<SpeakerBlockEntity> renderer = new SpeakerBlockEntityRenderer<>(null);
    private final ReceiverBlockEntityRenderer receiverRenderer = new ReceiverBlockEntityRenderer(null);

    @Override
    protected Display extract(ItemStack stack, ItemView view) {
        if (!(stack.getItem() instanceof BlockItem item) || !(item.getBlock() instanceof EntityBlock entityBlock)) {
            return null;
        }
        Block block = item.getBlock();
        SpeakerFinish stored = ItemData.finish(stack);
        return new Display(ItemData.blockState(stack, block.defaultBlockState()),
                stored != null ? stored : defaultFinish(block, entityBlock));
    }

    @Override
    protected void render(Display key, ItemView view, PoseStack poseStack, DrawTarget target, int light,
                          int overlay) {
        BlockEntity display = display(key);
        if (display == null) return;
        draw(display, poseStack, GeometrySinks.of(poseStack, target, view.levelQueued()), target, light, overlay);
    }

    BlockEntity display(Display key) {
        if (!(key.block() instanceof EntityBlock entityBlock)) return null;
        if (displays.size() >= MAX_DISPLAYS) displays.clear();
        return displays.computeIfAbsent(key, k -> {
            var created = entityBlock.newBlockEntity(BlockPos.ZERO, k.state());
            if (created instanceof SpeakerBlockEntity speaker && k.finish() != null) {
                speaker.setFinish(k.finish());
            } else if (created instanceof ReceiverBlockEntity receiver && k.finish() != null) {
                receiver.setFinish(k.finish());
            }
            return created;
        });
    }

    void draw(BlockEntity display, PoseStack poseStack, GeometrySink sink, DrawTarget target, int light, int overlay) {
        if (display instanceof SpeakerBlockEntity speaker) {
            SpeakerKind.ItemPose pose = speaker.kind().itemPose();
            if (pose != null) {
                poseStack.pushPose();
                poseStack.translate(pose.x(), pose.y(), pose.z());
                if (pose.tilt() != null) poseStack.mulPose(pose.tilt());
                poseStack.scale(pose.scale(), pose.scale(), pose.scale());
                poseStack.translate(pose.backX(), pose.backY(), pose.backZ());
            }
            renderer.draw(speaker, poseStack, sink, light, overlay);
            if (pose != null) {
                poseStack.popPose();
            }
        } else if (display instanceof ReceiverBlockEntity receiver) {
            receiverRenderer.draw(receiver, 0f, poseStack, sink, light, overlay, target);
        }
    }

    private SpeakerFinish defaultFinish(Block block, EntityBlock entityBlock) {
        SpeakerFinish known = defaults.get(block);
        if (known != null) return known;
        var probe = entityBlock.newBlockEntity(BlockPos.ZERO, block.defaultBlockState());
        SpeakerFinish found = null;
        if (probe instanceof SpeakerBlockEntity speaker) {
            found = speaker.getFinish();
        } else if (probe instanceof ReceiverBlockEntity receiver) {
            found = receiver.getFinish();
        }
        if (found != null) defaults.put(block, found);
        return found;
    }
}
