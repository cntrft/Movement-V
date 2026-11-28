package org.lavaelytraunfix.mixin;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public abstract class PlayerMixin {

    @Inject(method = "tryToStartFallFlying", at = @At("HEAD"), cancellable = true)
    private void cancelVanillaLiquidDeploy(CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof LocalPlayer player)) {
            return;
        }

        if (LavaSpoofState.isActive()
                || (ModConfig.lavaSpoofEnabled && player.isInLava())
                || (ModConfig.surfaceTakeoffEnabled && player.isInWater() && player.getXRot() < 25.0F)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isStayingOnGroundSurface", at = @At("HEAD"), cancellable = true)
    private void applySafeWalk(CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof LocalPlayer player)) {
            return;
        }

        if (ModConfig.safeWalkEnabled
                && !player.isFallFlying()
                && !player.isInWater()
                && !player.isInLava()
                && !player.getAbilities().flying) {
            cir.setReturnValue(true);
        }
    }
}
