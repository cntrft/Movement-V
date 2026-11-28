package org.lavaelytraunfix.mixin;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public abstract class EntityMixin {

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
            ci.cancel();
        }
    }

    @Inject(method = "getBlockSpeedFactor", at = @At("RETURN"), cancellable = true)
    private void disableSoulSandHoneySlow(CallbackInfoReturnable<Float> cir) {
        if (ModConfig.noSlowEnabled
                && (Object) this instanceof LocalPlayer
                && cir.getReturnValueF() < 1.0F) {
            cir.setReturnValue(1.0F);
        }
    }

    @Inject(method = "isPushedByFluid", at = @At("HEAD"), cancellable = true)
    private void disableFluidPush(CallbackInfoReturnable<Boolean> cir) {
        if (ModConfig.noFluidPushEnabled && (Object) this instanceof LocalPlayer) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "maxUpStep", at = @At("RETURN"), cancellable = true)
    private void applyStepHeight(CallbackInfoReturnable<Float> cir) {
        Entity self = (Entity) (Object) this;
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

    @ModifyVariable(method = "moveRelative", at = @At("HEAD"), argsOnly = true)
    private Vec3 boostSneakAndItemUse(Vec3 relative) {
        if (!((Object) this instanceof LocalPlayer player)
                || player.input == null
                || player.isPassenger()) {
            return relative;
        }

        boolean boostSneak = ModConfig.fastSneakEnabled && player.isShiftKeyDown();
        boolean boostItem = ModConfig.noSlowEnabled && player.isUsingItem()
                && (!player.isShiftKeyDown() || ModConfig.fastSneakEnabled);
        if (!boostSneak && !boostItem) {
            return relative;
        }

        if (relative.x * relative.x + relative.z * relative.z < 1.0e-6) {
            return relative;
        }

        double rx = (player.input.keyPresses.left() ? 1.0 : 0.0) - (player.input.keyPresses.right() ? 1.0 : 0.0);
        double rz = (player.input.keyPresses.forward() ? 1.0 : 0.0) - (player.input.keyPresses.backward() ? 1.0 : 0.0);
        if (rx == 0.0 && rz == 0.0) {
            return relative;
        }
        return new Vec3(rx, relative.y, rz);
    }
}
