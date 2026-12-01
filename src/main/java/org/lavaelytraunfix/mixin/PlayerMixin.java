package org.lavaelytraunfix.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import org.lavaelytraunfix.KeepSprint;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.core.RotationManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(Player.class)
public abstract class PlayerMixin {

    @Inject(method = "tryToStartFallFlying", at = @At("HEAD"), cancellable = true)
    private void cancelVanillaLiquidDeploy(CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof LocalPlayer player)) {
            return;
        }

        if (LavaSpoofState.isActive()
                || (ModConfig.lavaSpoofEnabled && player.isInLava())) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isStayingOnGroundSurface", at = @At("HEAD"), cancellable = true)
    private void applySafeWalk(CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof LocalPlayer player)) {
            return;
        }

        if (ModConfig.safeWalkEnabled
                && !ModConfig.safeWalkLegitShift
                && !player.isFallFlying()
                && !player.isInWater()
                && !player.isInLava()
                && !player.getAbilities().flying) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "isPushedByFluid", at = @At("HEAD"), cancellable = true)
    private void disableFluidPush(CallbackInfoReturnable<Boolean> cir) {
        if (ModConfig.noFluidPushEnabled && (Object) this instanceof LocalPlayer) {
            cir.setReturnValue(false);
        }
    }

    // === Attack & Sweep Yaw Sync (26.3, схема Epsilon) ===

    @ModifyExpressionValue(
            method = {"causeExtraKnockback", "doSweepAttack"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getYRot()F"),
            require = 0
    )
    private float syncAttackAndSweepYaw(float original) {
        if ((Object) this instanceof LocalPlayer && RotationManager.isRotating()) {
            return RotationManager.getCurrentYaw();
        }
        return original;
    }

    // === KeepSprint (LiquidBounce 26.3 MixinPlayer) ===

    @ModifyArgs(
            method = "causeExtraKnockback",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/Vec3;multiply(DDD)Lnet/minecraft/world/phys/Vec3;"),
            require = 0
    )
    private void applyKeepSprintMotion(Args args) {
        if ((Object) this instanceof LocalPlayer lp && KeepSprint.isActive()) {
            double motion = KeepSprint.getMotion(lp);
            args.set(0, motion);
            args.set(2, motion);
        }
    }

    @WrapWithCondition(
            method = "causeExtraKnockback",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;setSprinting(Z)V", ordinal = 0),
            require = 0
    )
    private boolean preserveSprintOnAttack(Player instance, boolean sprinting) {
        if ((Object) this instanceof LocalPlayer) {
            KeepSprint.sprinting = sprinting;
            return !KeepSprint.isActive() || sprinting;
        }
        return true;
    }

    @ModifyExpressionValue(
            method = "attack",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;isSprinting()Z"),
            require = 0
    )
    private boolean spoofKeepSprintState(boolean original) {
        if ((Object) this instanceof LocalPlayer && KeepSprint.isActive()) {
            return KeepSprint.sprinting;
        }
        return original;
    }
}
