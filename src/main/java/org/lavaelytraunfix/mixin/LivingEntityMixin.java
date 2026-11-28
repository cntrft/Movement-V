package org.lavaelytraunfix.mixin;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {

    @Shadow
    private int noJumpDelay;

    @Inject(method = "aiStep", at = @At("HEAD"))
    private void disableJumpDelay(CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer
                && ModConfig.noJumpDelayEnabled
                && !LavaSpoofState.isActive()) {
            this.noJumpDelay = 0;
        }
    }

    @Inject(method = "jumpFromGround", at = @At("TAIL"))
    private void applyHighJump(CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player
                && ModConfig.highJumpEnabled
                && !LavaSpoofState.isActive()) {
            Vec3 dm = player.getDeltaMovement();
            player.setDeltaMovement(dm.x, dm.y * (ModConfig.highJumpPercent / 100.0), dm.z);
        }
    }
}
