package com.nachtraben.soundstage.mixin.client;

//? if <1.20.5 {
/*import com.nachtraben.soundstage.block.Moves;
import com.nachtraben.soundstage.block.ReceiverBlockEntity;
import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.block.speaker.SpeakerBlockEntity;
import dev.armadeus.armalib.platform.block.SaveView;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class PickBlockCopyMixin {
    @Inject(method = "addCustomNbtData", at = @At("TAIL"))
    private void soundstage$copyWithoutPlace(ItemStack stack, BlockEntity blockEntity, CallbackInfo ci) {
        CompoundTag data = stack.getTagElement("BlockEntityTag");
        if (data == null) return;
        if (blockEntity instanceof ReceiverBlockEntity) {
            Moves.forget(SaveView.writer(data), "speakers", "screens");
        } else if (blockEntity instanceof SpeakerBlockEntity) {
            Moves.forget(SaveView.writer(data), "receiverPos", "pitch", "yawOffset");
        } else if (blockEntity instanceof ScreenBlockEntity) {
            Moves.forget(SaveView.writer(data), "receiverPos");
        }
    }
}
*///?}
