package org.lavaelytraunfix.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import org.lavaelytraunfix.ConfigScreen;
import net.minecraft.client.Minecraft;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.UtilityModules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Screen.class)
public abstract class ScreenMixin {

    @Inject(method = "isAllowedInPortal", at = @At("HEAD"), cancellable = true, require = 0)
    private void allowScreenInPortal(CallbackInfoReturnable<Boolean> cir) {
        if (ModConfig.portalGuiEnabled) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "extractRenderState", at = @At("HEAD"), require = 0)
    private void onClickGuiRenderHead(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a, CallbackInfo ci) {
        if ((Object) this instanceof ConfigScreen cs) {
            cs.renderClickGuiBase(graphics, mouseX, mouseY);
        } else {
            UtilityModules.onScreenTick(Minecraft.getInstance());
        }
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"), require = 0)
    private void onClickGuiRenderTail(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a, CallbackInfo ci) {
        if ((Object) this instanceof ConfigScreen cs) {
            cs.renderClickGuiOverlay(graphics, mouseX, mouseY);
        } else {
            UtilityModules.renderScreenOverlay(graphics, Minecraft.getInstance());
        }
    }

    @Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true, require = 0)
    private void cancelVanillaBlurInClickGui(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a, CallbackInfo ci) {
        if ((Object) this instanceof ConfigScreen) {
            ci.cancel();
        }
    }
}
