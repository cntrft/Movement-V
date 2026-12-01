package org.lavaelytraunfix.mixin;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.ElytraRecast;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.MovementFeatures;
import org.lavaelytraunfix.core.RotationManager;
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
    @Unique
    private float mv$savedTravelYaw = Float.NaN;
    @Unique
    private float mv$savedJumpYaw = Float.NaN;
    @Unique
    private boolean mv$prevFallFlying = false;

    @Inject(method = "aiStep", at = @At("HEAD"))
    private void disableJumpDelay(CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player
                && !LavaSpoofState.isActive()
                && (ModConfig.noJumpDelayEnabled || MovementFeatures.isElytraBouncing(player))) {
            this.noJumpDelay = 0;
        }
    }

    @Inject(method = "aiStep", at = @At("TAIL"), require = 0)
    private void onAiStepElytraRecast(CallbackInfo ci) {
        if (!((Object) this instanceof LocalPlayer player)) {
            return;
        }
        boolean flying = player.isFallFlying();
        if (ModConfig.elytraRecastEnabled && this.mv$prevFallFlying && !flying) {
            if (ElytraRecast.recast(player)) {
                this.noJumpDelay = 0;
                flying = true;
            }
        }
        this.mv$prevFallFlying = flying;
    }

    @Inject(method = "jumpFromGround", at = @At("HEAD"))
    private void beforeJumpMoveFix(CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player && RotationManager.isMoveFixActive(player)) {
            this.mv$savedJumpYaw = player.getYRot();
            player.setYRot(RotationManager.getCurrentYaw());
        }
    }

    @Inject(method = "jumpFromGround", at = @At("TAIL"))
    private void applyHighJump(CallbackInfo ci) {
        if (!Float.isNaN(this.mv$savedJumpYaw)) {
            if ((Object) this instanceof LocalPlayer player) {
                player.setYRot(this.mv$savedJumpYaw);
            }
            this.mv$savedJumpYaw = Float.NaN;
        }
        if ((Object) this instanceof LocalPlayer player
                && ModConfig.highJumpEnabled
                && !LavaSpoofState.isActive()
                && !MovementFeatures.isElytraBouncing(player)) {
            Vec3 dm = player.getDeltaMovement();
            player.setDeltaMovement(dm.x, dm.y * (ModConfig.highJumpPercent / 100.0), dm.z);
        }
    }

    // Шаг для верхового транспорта (лошади/страйдеры); плавный шаг игрока выполняется в MovementFeatures
    @Inject(method = "maxUpStep", at = @At("RETURN"), cancellable = true)
    private void applyMountStepHeight(CallbackInfoReturnable<Float> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!(self instanceof LocalPlayer)
                && ModConfig.entityStepEnabled
                && self.getControllingPassenger() instanceof LocalPlayer) {
            if (cir.getReturnValueF() < 1.1F) {
                cir.setReturnValue(1.1F);
            }
        }
    }

    @Inject(method = "travel", at = @At("HEAD"))
    private void beforeTravelBouncePitch(Vec3 travelVector, CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player) {
            if (RotationManager.isMoveFixActive(player)) {
                this.mv$savedTravelYaw = player.getYRot();
                player.setYRot(RotationManager.getCurrentYaw());
            } else if (MovementFeatures.isElytraBouncing(player)) {
                this.mv$savedTravelPitch = player.getXRot();
                player.setXRot(MovementFeatures.BOUNCE_OPTIMAL_PITCH);
            }
        }
    }

    @Inject(method = "travel", at = @At("RETURN"))
    private void afterTravelBouncePitch(Vec3 travelVector, CallbackInfo ci) {
        if (!Float.isNaN(this.mv$savedTravelYaw)) {
            if ((Object) this instanceof LocalPlayer player) {
                player.setYRot(this.mv$savedTravelYaw);
            }
            this.mv$savedTravelYaw = Float.NaN;
        }
        if (!Float.isNaN(this.mv$savedTravelPitch)) {
            if ((Object) this instanceof LocalPlayer player) {
                player.setXRot(this.mv$savedTravelPitch);
            }
            this.mv$savedTravelPitch = Float.NaN;
        }
    }
}
