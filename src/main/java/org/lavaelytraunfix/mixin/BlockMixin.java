package org.lavaelytraunfix.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.Block;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Block.class)
public abstract class BlockMixin {

    @Inject(method = "getFriction", at = @At("RETURN"), cancellable = true)
    private void removeIceSlip(CallbackInfoReturnable<Float> cir) {
        if (ModConfig.noSlipEnabled
                && cir.getReturnValueF() > 0.6F
                && Minecraft.getInstance().player != null) {
            cir.setReturnValue(0.6F);
        }
    }
}
