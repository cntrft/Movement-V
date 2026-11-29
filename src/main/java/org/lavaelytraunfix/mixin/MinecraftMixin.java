package org.lavaelytraunfix.mixin;

import net.minecraft.client.Minecraft;
import org.lavaelytraunfix.GrimModules;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.MovementFeatures;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {

    @Shadow
    private int rightClickDelay;

    @Inject(method = "pickBlock", at = @At("HEAD"), cancellable = true, require = 0)
    private void cancelVanillaPickBlock(CallbackInfo ci) {
        Minecraft mc = (Minecraft) (Object) this;
        if (ModConfig.middleClickExtraEnabled && mc.player != null && mc.gui.screen() == null) {
            ci.cancel();
        }
    }

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true, require = 0)
    private void onStartAttackTpHit(CallbackInfoReturnable<Boolean> cir) {
        Minecraft mc = (Minecraft) (Object) this;
        if (MovementFeatures.tryTpHitAttack(mc)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true, require = 0)
    private void onStartUseItemTpHit(CallbackInfo ci) {
        Minecraft mc = (Minecraft) (Object) this;
        if (MovementFeatures.tryTpHitInteract(mc) || GrimModules.tryGrimAirPlace(mc)) {
            ci.cancel();
        }
    }

    @Inject(method = "startUseItem", at = @At("TAIL"), require = 0)
    private void applyFastPlace(CallbackInfo ci) {
        if (ModConfig.fastPlaceEnabled && this.rightClickDelay > 0) {
            this.rightClickDelay = 0;
        }
    }
}
