package org.lavaelytraunfix.mixin;

import net.minecraft.client.renderer.ScreenEffectRenderer;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ScreenEffectRenderer.class)
public abstract class ScreenEffectRendererMixin {

    @Inject(method = "submitFire", at = @At("HEAD"), cancellable = true, require = 0)
    private static void cancelFireOverlay(CallbackInfo ci) {
        if (ModConfig.noRenderEnabled && ModConfig.noRenderFire) {
            ci.cancel();
        }
    }

    @Inject(method = "submitWater", at = @At("HEAD"), cancellable = true, require = 0)
    private static void cancelWaterOverlay(CallbackInfo ci) {
        if (ModConfig.noRenderEnabled && ModConfig.noRenderWater) {
            ci.cancel();
        }
    }

    @Inject(method = "submitBlockSprite", at = @At("HEAD"), cancellable = true, require = 0)
    private static void cancelBlockOverlay(CallbackInfo ci) {
        if (ModConfig.noRenderEnabled && ModConfig.noRenderFire) {
            ci.cancel();
        }
    }
}
