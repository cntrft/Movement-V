package org.lavaelytraunfix.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.FreeCameraState;
import org.lavaelytraunfix.GrimModules;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.core.RotationManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public abstract class EntityMixin {

    @Inject(method = "isInWater", at = @At("HEAD"), cancellable = true)
    private void spoofWaterForRiptide(CallbackInfoReturnable<Boolean> cir) {
        if (LavaSpoofState.spoofInWaterForRiptide && (Object) this instanceof LocalPlayer) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "turn", at = @At("HEAD"), cancellable = true)
    private void redirectThirdPersonCameraTurn(double yRot, double xRot, CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player && FreeCameraState.isActiveFor(player)) {
            FreeCameraState.onMouseTurn(player, yRot, xRot);
            ci.cancel();
        }
    }

    @Inject(method = "push(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"), cancellable = true)
    private void disableEntityPush(Entity other, CallbackInfo ci) {
        if (ModConfig.noCollisionEnabled
                && ((Object) this instanceof LocalPlayer || other instanceof LocalPlayer)) {
            ci.cancel();
        }
    }

    @Inject(method = "makeStuckInBlock", at = @At("HEAD"), cancellable = true)
    private void disableBlockSlowdown(BlockState state, Vec3 motionMultiplier, CallbackInfo ci) {
        if (ModConfig.noSlowEnabled && (Object) this instanceof LocalPlayer) {
            if (ModConfig.noSlowMode == 0 || ModConfig.noSlowBlocksEnabled || state.getBlock() instanceof WebBlock) {
                ci.cancel();
            }
        }
    }

    @Inject(method = "getBlockSpeedFactor", at = @At("RETURN"), cancellable = true)
    private void disableSoulSandHoneySlow(CallbackInfoReturnable<Float> cir) {
        if (ModConfig.noSlowEnabled
                && (ModConfig.noSlowMode == 0 || ModConfig.noSlowBlocksEnabled)
                && (Object) this instanceof LocalPlayer
                && cir.getReturnValueF() < 1.0F) {
            cir.setReturnValue(1.0F);
        }
    }

    @Inject(method = "maxUpStep", at = @At("RETURN"), cancellable = true)
    private void applyBoatStepHeight(CallbackInfoReturnable<Float> cir) {
        Entity self = (Entity) (Object) this;
        if (ModConfig.entityStepEnabled && self.getControllingPassenger() instanceof LocalPlayer) {
            if (cir.getReturnValueF() < 1.1F) {
                cir.setReturnValue(1.1F);
            }
        }
    }

    @Inject(method = "isDiscrete", at = @At("HEAD"), cancellable = true)
    private void showSneakingPlayerNametag(CallbackInfoReturnable<Boolean> cir) {
        if (ModConfig.playerNamesEnabled
                && (Object) this instanceof Player
                && !((Object) this instanceof LocalPlayer)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isCurrentlyGlowing", at = @At("HEAD"), cancellable = true)
    private void applyPlayerSpectralGlow(CallbackInfoReturnable<Boolean> cir) {
        if (ModConfig.playerGlowEnabled
                && (Object) this instanceof Player player
                && !(player instanceof LocalPlayer)
                && !player.isSpectator()) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
    private void applyCustomPlayerGlowColor(CallbackInfoReturnable<Integer> cir) {
        if (ModConfig.playerGlowEnabled
                && (Object) this instanceof Player player
                && !(player instanceof LocalPlayer)
                && !player.isSpectator()) {
            if (ModConfig.isFriend(player.getScoreboardName())) {
                cir.setReturnValue(0x00FFFF);
                return;
            }
            int color = ModConfig.getGlowColorRgb();
            if (color >= 0) {
                cir.setReturnValue(color);
            }
        }
    }

    @Inject(method = "shouldRenderAtSqrDistance", at = @At("HEAD"), cancellable = true)
    private void extendPlayerRenderDistance(double distance, CallbackInfoReturnable<Boolean> cir) {
        if ((ModConfig.playerNamesEnabled || ModConfig.playerGlowEnabled || ModConfig.playerTracersEnabled)
                && (Object) this instanceof Player
                && !((Object) this instanceof LocalPlayer)) {
            cir.setReturnValue(true);
        }
    }

    @WrapOperation(
            method = "moveRelative",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getYRot()F"),
            require = 0
    )
    private float redirectMoveRelativeYaw(Entity instance, Operation<Float> original) {
        if (instance instanceof LocalPlayer player && RotationManager.isMoveFixActive(player)) {
            return RotationManager.getCurrentYaw();
        }
        return original.call(instance);
    }

    @ModifyVariable(method = "moveRelative", at = @At("HEAD"), argsOnly = true)
    private Vec3 modifyRelativeMovement(Vec3 relative) {
        if (!((Object) this instanceof LocalPlayer player)
                || player.input == null
                || player.isPassenger()) {
            return relative;
        }

        Vec3 result = relative;
        boolean boostSneak = ModConfig.fastSneakEnabled && player.isShiftKeyDown();
        boolean allowNoSlow = ModConfig.noSlowEnabled
                && (ModConfig.noSlowMode == 0 || GrimModules.noSlowAllowThisTick);
        boolean boostItem = allowNoSlow && player.isUsingItem()
                && (!player.isShiftKeyDown() || ModConfig.fastSneakEnabled);
        if ((boostSneak || boostItem) && (result.x * result.x + result.z * result.z >= 1.0e-6)) {
            double rx = (player.input.keyPresses.left() ? 1.0 : 0.0) - (player.input.keyPresses.right() ? 1.0 : 0.0);
            double rz = (player.input.keyPresses.forward() ? 1.0 : 0.0) - (player.input.keyPresses.backward() ? 1.0 : 0.0);
            if (rx != 0.0 || rz != 0.0) {
                result = new Vec3(rx, result.y, rz);
            }
        }

        // Если активен MoveFix, KeyboardInputMixin уже учёл направление FreeCamera
        if (!RotationManager.isMoveFixActive(player)
                && FreeCameraState.isCameraRelativeMove(player)
                && (result.x * result.x + result.z * result.z >= 1.0e-6)) {
            double rad = Math.toRadians(FreeCameraState.camYaw - player.getYRot());
            double sin = Math.sin(rad);
            double cos = Math.cos(rad);
            double newX = result.x * cos - result.z * sin;
            double newZ = result.z * cos + result.x * sin;
            result = new Vec3(newX, result.y, newZ);
        }

        return result;
    }
}
