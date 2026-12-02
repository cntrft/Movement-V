package org.lavaelytraunfix.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.resources.Identifier;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public abstract class HudMixin {

    @Unique
    private static final Identifier PUMPKIN_BLUR_TEXTURE =
            Identifier.withDefaultNamespace("textures/misc/pumpkinblur.png");

    @Inject(method = "extractPortalOverlay", at = @At("HEAD"), cancellable = true, require = 0)
    private void cancelPortalOverlay(CallbackInfo ci) {
        if (ModConfig.noRenderEnabled && ModConfig.noRenderPortal) {
            ci.cancel();
        }
    }

    @Inject(method = "extractVignette", at = @At("HEAD"), cancellable = true, require = 0)
    private void cancelVignette(CallbackInfo ci) {
        if (ModConfig.noRenderEnabled && ModConfig.noRenderVignette) {
            ci.cancel();
        }
    }

    @Inject(method = "extractConfusionOverlay", at = @At("HEAD"), cancellable = true, require = 0)
    private void cancelConfusionOverlay(CallbackInfo ci) {
        if (ModConfig.noRenderEnabled && ModConfig.noRenderNausea) {
            ci.cancel();
        }
    }

    @Inject(method = "extractSpyglassOverlay", at = @At("HEAD"), cancellable = true, require = 0)
    private void cancelSpyglassOverlay(CallbackInfo ci) {
        if (ModConfig.noRenderEnabled && ModConfig.noRenderPumpkin) {
            ci.cancel();
        }
    }

    @Inject(method = "extractTextureOverlay", at = @At("HEAD"), cancellable = true, require = 0)
    private void cancelPumpkinOverlay(GuiGraphicsExtractor graphics, Identifier texture, float opacity, CallbackInfo ci) {
        if (ModConfig.noRenderEnabled && ModConfig.noRenderPumpkin && PUMPKIN_BLUR_TEXTURE.equals(texture)) {
            ci.cancel();
        }
    }
}
