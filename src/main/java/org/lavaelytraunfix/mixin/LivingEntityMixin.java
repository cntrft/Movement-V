package org.lavaelytraunfix.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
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
    private boolean mv$prevFallFlying = false;
    @Unique
    private int mv$pendingRecastTicks = 0;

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
        if (!ModConfig.elytraRecastEnabled) {
            this.mv$pendingRecastTicks = 0;
        } else if (this.mv$prevFallFlying && !flying) {
            if (!player.onGround()) {
                if (ElytraRecast.recast(player)) {
                    this.noJumpDelay = 0;
                    flying = true;
                }
            } else {
                // При касании земли не шлём START_FALL_FLYING стоя (флаг GrimAC): ждём отрыва на следующем тике
                this.noJumpDelay = 0;
                this.mv$pendingRecastTicks = 3;
            }
        } else if (this.mv$pendingRecastTicks > 0) {
            this.mv$pendingRecastTicks--;
            if (!flying && !player.onGround()) {
                if (ElytraRecast.recast(player)) {
                    this.noJumpDelay = 0;
                    this.mv$pendingRecastTicks = 0;
                    flying = true;
                }
            } else if (flying) {
                this.mv$pendingRecastTicks = 0;
            }
        }
        this.mv$prevFallFlying = flying;
    }

    @WrapOperation(
            method = "tickHeadTurn",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getYRot()F"),
            require = 0
    )
    private float syncVisualHeadTurnYaw(LivingEntity entity, Operation<Float> original) {
        if (entity instanceof LocalPlayer && RotationManager.shouldSyncVisualHead()) {
            return RotationManager.getVisualYaw();
        }
        return original.call(entity);
    }

    @ModifyExpressionValue(
            method = "jumpFromGround",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getYRot()F"),
            require = 0
    )
    private float applyJumpMoveFixYaw(float original) {
        if ((Object) this instanceof LocalPlayer player && RotationManager.isMoveFixActive(player)) {
            return RotationManager.getCurrentYaw();
        }
        return original;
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
        if ((Object) this instanceof LocalPlayer player
                && !RotationManager.isMoveFixActive(player)
                && MovementFeatures.isElytraBouncing(player)) {
            this.mv$savedTravelPitch = player.getXRot();
            player.setXRot(MovementFeatures.BOUNCE_OPTIMAL_PITCH);
        }
    }

    @ModifyExpressionValue(
            method = "travelInAir",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/LivingEntity;getEffect(Lnet/minecraft/core/Holder;)Lnet/minecraft/world/effect/MobEffectInstance;"
            ),
            require = 0
    )
    private MobEffectInstance cancelLevitationInAir(MobEffectInstance original) {
        if ((Object) this instanceof LocalPlayer
                && ModConfig.antiLevitationEnabled
                && original != null
                && original.getEffect() == MobEffects.LEVITATION) {
            return null;
        }
        return original;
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
