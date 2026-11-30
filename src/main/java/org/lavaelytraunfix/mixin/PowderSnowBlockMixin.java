package org.lavaelytraunfix.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PowderSnowBlock.class)
public abstract class PowderSnowBlockMixin {

    @Inject(method = "entityInside", at = @At("HEAD"), cancellable = true, require = 0)
    private void cancelPowderSnowSlow(
            BlockState state, Level level, BlockPos pos, Entity entity,
            InsideBlockEffectApplier handler, boolean bl, CallbackInfo ci
    ) {
        if (ModConfig.noSlowEnabled
                && ModConfig.noSlowBlocksEnabled
                && entity == Minecraft.getInstance().player) {
            ci.cancel();
        }
    }
}
