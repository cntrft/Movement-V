package org.lavaelytraunfix.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SlimeBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SlimeBlock.class)
public abstract class SlimeBlockMixin {

    @Inject(method = "stepOn", at = @At("HEAD"), cancellable = true, require = 0)
    private void cancelSlimeSlow(Level level, BlockPos pos, BlockState state, Entity entity, CallbackInfo ci) {
        if (ModConfig.noSlowEnabled
                && ModConfig.noSlowBlocksEnabled
                && entity == Minecraft.getInstance().player) {
            ci.cancel();
        }
    }
}
