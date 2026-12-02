package org.lavaelytraunfix.mixin;

import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(LightmapRenderStateExtractor.class)
public abstract class LightmapRenderStateExtractorMixin {

    @ModifyVariable(method = "extract", at = @At(value = "STORE"), name = "brightnessOption", require = 0)
    private float applyFullbrightGamma(float brightnessOption) {
        if (ModConfig.fullbrightEnabled) {
            return 15.0F;
        }
        return brightnessOption;
    }

    @ModifyVariable(method = "extract", at = @At(value = "STORE"), name = "darknessEffectScaleOption", require = 0)
    private float disableDarknessPulse(float darknessEffectScaleOption) {
        if (ModConfig.noRenderEnabled && ModConfig.noRenderBlindness) {
            return 0.0F;
        }
        return darknessEffectScaleOption;
    }
}
