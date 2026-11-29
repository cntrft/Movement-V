package org.lavaelytraunfix.mixin;

import net.minecraft.client.Minecraft;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {

    @Inject(method = "pickBlock", at = @At("HEAD"), cancellable = true, require = 0)
    private void cancelVanillaPickBlock(CallbackInfo ci) {
        Minecraft mc = (Minecraft) (Object) this;
        if (ModConfig.middleClickExtraEnabled && mc.player != null && mc.gui.screen() == null) {
            ci.cancel();
        }
    }
}
