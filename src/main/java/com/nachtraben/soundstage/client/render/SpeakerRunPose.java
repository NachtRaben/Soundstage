package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.nachtraben.soundstage.block.speaker.LineArrayHang;

final class SpeakerRunPose {
    private SpeakerRunPose() {}

    // Element `element` of the hang, placed once from LineArrayHang's pose: a move, then a turn about the block centre.
    static void applyHang(PoseStack poseStack, int element) {
        if (element <= 0) return;
        LineArrayHang.Pose pose = LineArrayHang.pose(element);
        poseStack.translate(0f, pose.dy(), pose.dz());
        poseStack.mulPose(Axis.XP.rotationDegrees(pose.degrees()));
    }
}
