package org.lavaelytraunfix.mixin;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.MovementFeatures;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {

    @Shadow
    private int noJumpDelay;

    @Unique
    private float mv$savedTravelPitch = Float.NaN;

    @Inject(method = "aiStep", at = @At("HEAD"))
    private void disableJumpDelay(CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player
                && !LavaSpoofState.isActive()
                && (ModConfig.noJumpDelayEnabled || MovementFeatures.isElytraBouncing(player))) {
            this.noJumpDelay = 0;
        }
    }

    @Inject(method = "jumpFromGround", at = @At("TAIL"))
    private void applyHighJump(CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player
                && ModConfig.highJumpEnabled
                && !LavaSpoofState.isActive()
                && !MovementFeatures.isElytraBouncing(player)) {
            Vec3 dm = player.getDeltaMovement();
            player.setDeltaMovement(dm.x, dm.y * (ModConfig.highJumpPercent / 100.0), dm.z);
        }
    }

    @Inject(method = "maxUpStep", at = @At("RETURN"), cancellable = true)
    private void applyLivingStepHeight(CallbackInfoReturnable<Float> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self instanceof LocalPlayer player) {
            if (ModConfig.stepEnabled && !player.isShiftKeyDown()) {
                float custom = ModConfig.stepHeightTenths / 10.0F;
                if (custom > cir.getReturnValueF()) {
                    cir.setReturnValue(custom);
                }
            }
        } else if (ModConfig.entityStepEnabled && self.getControllingPassenger() instanceof LocalPlayer) {
            if (cir.getReturnValueF() < 1.1F) {
                cir.setReturnValue(1.1F);
            }
        }
    }

    // Скрытый оптимальный угол для Элитры-прыжков (камера вверх/вниз остаётся свободной)
    @Inject(method = "travel", at = @At("HEAD"))
    private void beforeTravelBouncePitch(Vec3 travelVector, CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player && MovementFeatures.isElytraBouncing(player)) {
            this.mv$savedTravelPitch = player.getXRot();
            player.setXRot(MovementFeatures.BOUNCE_OPTIMAL_PITCH);
        }
    }

    @Inject(method = "travel", at = @At("RETURN"))
    private void afterTravelBouncePitch(Vec3 travelVector, CallbackInfo ci) {
        if (!Float.isNaN(this.mv$savedTravelPitch)) {
            if ((Object) this instanceof LocalPlayer player) {
                player.setXRot(this.mv$savedTravelPitch);
            }
            this.mv$savedTravelPitch = Float.NaN;
        }
    }
}
