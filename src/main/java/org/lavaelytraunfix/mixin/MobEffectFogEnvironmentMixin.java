package org.lavaelytraunfix.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.renderer.fog.environment.MobEffectFogEnvironment;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MobEffectFogEnvironment.class)
public abstract class MobEffectFogEnvironmentMixin {

    @Shadow
    public abstract Holder<MobEffect> getMobEffect();

    @ModifyReturnValue(method = "isApplicable", at = @At("RETURN"), require = 0)
    private boolean disableBlindnessAndDarknessFog(boolean original) {
        if (!original || !ModConfig.noRenderEnabled || !ModConfig.noRenderBlindness) {
            return original;
        }
        Holder<MobEffect> effect = getMobEffect();
        if (effect == MobEffects.BLINDNESS || effect == MobEffects.DARKNESS) {
            return false;
        }
        return true;
    }
}
