package org.lavaelytraunfix.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.HitResult;
import org.lavaelytraunfix.GrimModules;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.MovementFeatures;
import org.objectweb.asm.Opcodes;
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

    @Inject(method = "pickBlockOrEntity", at = @At("HEAD"), cancellable = true, require = 0)
    private void cancelVanillaPickBlock(CallbackInfo ci) {
        Minecraft mc = (Minecraft) (Object) this;
        if (ModConfig.middleClickExtraEnabled && mc.player != null && mc.gui.screen() == null) {
            ci.cancel();
        }
    }

    @ModifyExpressionValue(
            method = "startAttack",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;missTime:I", ordinal = 0, opcode = Opcodes.GETFIELD),
            require = 0
    )
    private int removeMissCooldownRead(int original) {
        if (ModConfig.noMissCooldownEnabled && ModConfig.noMissRemoveDelay) {
            return 0;
        }
        return original;
    }

    @WrapWithCondition(
            method = "startAttack",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;missTime:I", ordinal = 1, opcode = Opcodes.PUTFIELD),
            require = 0
    )
    private boolean preventMissCooldownWrite(Minecraft instance, int value) {
        return !(ModConfig.noMissCooldownEnabled && ModConfig.noMissRemoveDelay);
    }

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true, require = 0)
    private void onStartAttackHead(CallbackInfoReturnable<Boolean> cir) {
        Minecraft mc = (Minecraft) (Object) this;
        if (MovementFeatures.tryTpHitAttack(mc)) {
            cir.setReturnValue(false);
            return;
        }
        if (ModConfig.noMissCooldownEnabled
                && ModConfig.noMissCancelAirSwing
                && mc.player != null
                && (mc.hitResult == null || mc.hitResult.getType() == HitResult.Type.MISS)) {
            cir.setReturnValue(true);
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
