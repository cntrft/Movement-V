package org.lavaelytraunfix.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LightmapRenderStateExtractor.class)
public abstract class LightmapRenderStateExtractorMixin {

    @WrapOperation(
            method = "extract",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"),
            require = 0
    )
    private Object overrideLightmapOptions(OptionInstance<?> instance, Operation<Object> original) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.options != null) {
            if (ModConfig.fullbrightEnabled && instance == mc.options.gamma()) {
                return 15.0D;
            }
            if (ModConfig.noRenderEnabled && ModConfig.noRenderBlindness && instance == mc.options.darknessEffectScale()) {
                return 0.0D;
            }
        }
        return original.call(instance);
    }
}
