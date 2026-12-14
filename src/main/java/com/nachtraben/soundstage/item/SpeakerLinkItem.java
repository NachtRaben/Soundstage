package com.nachtraben.soundstage.item;

import com.nachtraben.soundstage.block.ClickEdit;
import com.nachtraben.soundstage.block.LinkLock;
import com.nachtraben.soundstage.block.LinkReach;
import com.nachtraben.soundstage.block.PortableMiniBlockEntity;
import com.nachtraben.soundstage.block.ReceiverBlockEntity;
import com.nachtraben.soundstage.block.ScreenBlock;
import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.block.SpeakerEndpoint;
import com.nachtraben.soundstage.block.speaker.AbstractSpeakerBlock;
import com.nachtraben.soundstage.block.speaker.SpeakerBlockEntity;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.core.LinkTrail;
import com.nachtraben.soundstage.core.video.DisplayLayout;
import com.nachtraben.soundstage.util.ItemData;
import com.nachtraben.soundstage.util.PlayerMessage;
import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.platform.block.SaveView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SpeakerLinkItem extends Item {

    private static final int MAX_LINK_TRAIL_PARTICLES = 48;

    public SpeakerLinkItem(Properties properties) {
        super(properties);
    }

    // The link tool's reach, which every way a speaker or screen joins asks: near the receiver or a speaker it lists.
    public static boolean withinMesh(Level level, BlockPos candidate, BlockPos receiverPos) {
        List<BlockPos> speakers = WorldAccess.blockEntityIfLoaded(level, receiverPos)
                instanceof ReceiverBlockEntity receiver ? receiver.getSpeakers() : List.of();
        return LinkReach.within(candidate, receiverPos, speakers);
    }

    // Moves a member off the receiver it named and onto another, or onto none; each receiver changed is saved and told.
    public static void relink(Level level, SpeakerEndpoint member, @Nullable BlockPos from,
                              @Nullable ReceiverBlockEntity to, boolean screen) {
        BlockPos at = member.getBlockPos();
        BlockPos toPos = to == null ? null : to.getBlockPos();
        if (from != null && !from.equals(toPos)
                && WorldAccess.blockEntityIfLoaded(level, from) instanceof ReceiverBlockEntity old
                && (screen ? old.unlinkScreen(at) : old.unlinkSpeaker(at))) {
            changed(level, old);
        }
        if (to != null && (screen ? to.linkScreen(at) : to.linkSpeaker(at))) changed(level, to);
        member.relink(toPos);
    }

    // The tool's receiver and screen ends ask the game's build rules where they are clicked, as its speaker ends do.
    private static boolean refusesBuild(Level level, Player player, BlockPos pos) {
        return LinkLock.refusesClick(level, player, pos, null, LinkLock.NONE, ClickEdit.BUILDS);
    }

    private static void changed(Level level, ReceiverBlockEntity receiver) {
        receiver.setChanged();
        level.sendBlockUpdated(receiver.getBlockPos(), receiver.getBlockState(), receiver.getBlockState(),
                Block.UPDATE_CLIENTS);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        if (level.isClientSide()) return InteractionResult.SUCCESS;

        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;

        BlockPos pos = AbstractSpeakerBlock.speakerAt(level, context.getClickedPos());
        BlockEntity blockEntity = level.getBlockEntity(pos);
        ItemStack stack = context.getItemInHand();

        if (player.isShiftKeyDown()) {
            if (blockEntity instanceof SpeakerBlockEntity speaker
                    && speaker.kind() != SpeakerKind.PARTY_BOX
                    && (speaker.kind() != SpeakerKind.PORTABLE_MINI
                            || (blockEntity instanceof PortableMiniBlockEntity mini && mini.isLinkedExternally()))
                    && speaker.getReceiverPos() != null) {
                return unlinkSpeaker(level, player, pos, speaker);
            } else if (blockEntity instanceof ScreenBlockEntity screen && screen.getReceiverPos() != null) {
                return unlinkDisplay(level, player, pos, screen);
            }
        }

        if (blockEntity instanceof ReceiverBlockEntity) {
            if (refusesBuild(level, player, pos)) return InteractionResult.SUCCESS;
            CompoundTag tag = ItemData.customData(stack);
            if (tag == null) tag = new CompoundTag();
            tag.putLong("ReceiverPos", pos.asLong());
            ItemData.setCustomData(stack, tag);
            PlayerMessage.actionBar(player, Component.translatable("chat.soundstage.link.receiver_saved"));
            return InteractionResult.SUCCESS;
        } else if (blockEntity instanceof SpeakerBlockEntity speaker) {
            if (speaker.kind() == SpeakerKind.PARTY_BOX) {
                PlayerMessage.actionBar(player,
                        Component.translatable("chat.soundstage.link.party_box"));
                return InteractionResult.SUCCESS;
            }
            CompoundTag tag = ItemData.customData(stack);
            if (tag != null && tag.contains("ReceiverPos")) {
                BlockPos receiverPos = BlockPos.of(SaveView.reader(tag).getLong("ReceiverPos", 0L));

                if (!withinMesh(level, pos, receiverPos)) {
                    PlayerMessage.actionBar(player, Component.translatable(
                            "chat.soundstage.link.too_far_chain", LinkReach.MAX_DISTANCE));
                    return InteractionResult.SUCCESS;
                }

                if (LinkLock.refusesClick(level, player, pos, speaker.playsFor(), speaker.receiverLock(),
                        ClickEdit.BUILDS)) {
                    return InteractionResult.SUCCESS;
                }
                BlockEntity maybeReceiver = WorldAccess
                        .blockEntityIfLoaded(level, receiverPos);
                if (maybeReceiver instanceof ReceiverBlockEntity
                        && LinkLock.refuse(player, LinkLock.refusal(level, receiverPos, LinkLock.NONE, player))) {
                    return InteractionResult.SUCCESS;
                }

                if (maybeReceiver instanceof ReceiverBlockEntity receiver && receiver.full(pos, false)) {
                    PlayerMessage.actionBar(player, Component.translatable("chat.soundstage.link.too_many",
                            ReceiverBlockEntity.MAX_SPEAKERS));
                    return InteractionResult.SUCCESS;
                }
                if (maybeReceiver instanceof ReceiverBlockEntity receiver) {
                    relink(level, speaker, speaker.getReceiverPos(), receiver, false);
                    PlayerMessage.actionBar(player, Component.translatable("chat.soundstage.link.speaker_linked"));

                    if (level instanceof ServerLevel serverLevel) {
                        double[] trail = LinkTrail.sample(
                                pos.getX(), pos.getY(), pos.getZ(),
                                receiverPos.getX(), receiverPos.getY(), receiverPos.getZ(),
                                MAX_LINK_TRAIL_PARTICLES);
                        for (int i = 0; i < trail.length; i += 3) {
                            serverLevel.sendParticles(DustParticleOptions.REDSTONE,
                                trail[i], trail[i + 1], trail[i + 2], 1, 0, 0, 0, 0);
                        }
                    }

                    return InteractionResult.SUCCESS;
                } else {
                    PlayerMessage.actionBar(player, Component.translatable(
                            "chat.soundstage.link.receiver_gone"));
                }
            } else {
                PlayerMessage.actionBar(player, Component.translatable("chat.soundstage.link.receiver_first"));
            }
        } else if (blockEntity instanceof ScreenBlockEntity screen) {
            CompoundTag tag = ItemData.customData(stack);
            if (tag == null || !tag.contains("ReceiverPos")) {
                PlayerMessage.actionBar(player, Component.translatable("chat.soundstage.link.receiver_first"));
                return InteractionResult.SUCCESS;
            }
            BlockPos receiverPos = BlockPos.of(SaveView.reader(tag).getLong("ReceiverPos", 0L));

            if (!withinMesh(level, pos, receiverPos)) {
                PlayerMessage.actionBar(player, Component.translatable(
                        "chat.soundstage.link.too_far_chain", LinkReach.MAX_DISTANCE));
                return InteractionResult.SUCCESS;
            }
            if (refusesBuild(level, player, pos)) return InteractionResult.SUCCESS;

            if (!(WorldAccess.blockEntityIfLoaded(level, receiverPos) instanceof ReceiverBlockEntity newReceiver)) {
                PlayerMessage.actionBar(player, Component.translatable(
                        "chat.soundstage.link.receiver_gone"));
                return InteractionResult.SUCCESS;
            }
            if (LinkLock.refuse(player, LinkLock.refusal(level, receiverPos, LinkLock.NONE, player))) {
                return InteractionResult.SUCCESS;
            }

            Direction facing = screen.getBlockState().getValue(ScreenBlock.FACING);
            DisplayLayout layout = ScreenBlockEntity.findDisplay(level, pos, facing);
            List<BlockPos> members = ScreenBlockEntity.memberPositions(pos, facing, layout);

            Set<BlockPos> checkedOldReceivers = new HashSet<>();
            for (BlockPos memberPos : members) {
                if (!(WorldAccess.blockEntityIfLoaded(level, memberPos) instanceof ScreenBlockEntity member)) {
                    continue;
                }
                BlockPos oldReceiverPos = member.getReceiverPos();
                if (oldReceiverPos == null || oldReceiverPos.equals(receiverPos)
                        || !checkedOldReceivers.add(oldReceiverPos)) {
                    continue;
                }
                if (LinkLock.refuse(player, LinkLock.refusal(level, oldReceiverPos, member.receiverLock(), player))) {
                    return InteractionResult.SUCCESS;
                }
            }

            if (!newReceiver.fits(members, true)) {
                PlayerMessage.actionBar(player, Component.translatable("chat.soundstage.link.too_many_screens",
                        ReceiverBlockEntity.MAX_SCREENS));
                return InteractionResult.SUCCESS;
            }

            int linkedCount = 0;
            for (BlockPos memberPos : members) {
                if (WorldAccess.blockEntityIfLoaded(level, memberPos) instanceof ScreenBlockEntity member) {
                    relink(level, member, member.getReceiverPos(), newReceiver, true);
                    linkedCount++;
                }
            }
            PlayerMessage.actionBar(player, linkedCount == 1
                    ? Component.translatable("chat.soundstage.link.screen_linked")
                    : Component.translatable("chat.soundstage.link.display_linked", linkedCount));
            return InteractionResult.SUCCESS;
        }

        return InteractionResult.SUCCESS;
    }

    private static InteractionResult unlinkSpeaker(Level level, Player player, BlockPos pos,
            SpeakerBlockEntity speaker) {
        if (LinkLock.refusesClick(level, player, pos, speaker.playsFor(), speaker.receiverLock(), ClickEdit.BUILDS)) {
            return InteractionResult.SUCCESS;
        }
        relink(level, speaker, speaker.getReceiverPos(), null, false);
        PlayerMessage.actionBar(player, Component.translatable("chat.soundstage.link.speaker_unlinked"));
        return InteractionResult.SUCCESS;
    }

    public static InteractionResult unlinkDisplay(Level level, Player player, BlockPos pos, ScreenBlockEntity screen) {
        if (refusesBuild(level, player, pos)) return InteractionResult.SUCCESS;
        Direction facing = screen.getBlockState().getValue(ScreenBlock.FACING);
        DisplayLayout layout = ScreenBlockEntity.findDisplay(level, pos, facing);
        List<BlockPos> members = ScreenBlockEntity.memberPositions(pos, facing, layout);

        Set<BlockPos> checkedReceivers = new HashSet<>();
        for (BlockPos memberPos : members) {
            if (!(WorldAccess.blockEntityIfLoaded(level, memberPos) instanceof ScreenBlockEntity member)) {
                continue;
            }
            BlockPos receiverPos = member.getReceiverPos();
            if (receiverPos == null || !checkedReceivers.add(receiverPos)) {
                continue;
            }
            if (LinkLock.refuse(player, LinkLock.refusal(level, receiverPos, member.receiverLock(), player))) {
                return InteractionResult.SUCCESS;
            }
        }

        int unlinkedCount = 0;
        for (BlockPos memberPos : members) {
            if (!(WorldAccess.blockEntityIfLoaded(level, memberPos) instanceof ScreenBlockEntity member)) {
                continue;
            }
            if (member.getReceiverPos() == null) {
                continue;
            }
            relink(level, member, member.getReceiverPos(), null, true);
            unlinkedCount++;
        }
        PlayerMessage.actionBar(player, Component.translatable(
                "chat.soundstage.link.display_unlinked", unlinkedCount));
        return InteractionResult.SUCCESS;
    }
}
