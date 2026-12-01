package org.lavaelytraunfix.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.lavaelytraunfix.core.RotationManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin<T extends LivingEntity, S extends LivingEntityRenderState> {

    @ModifyExpressionValue(
            method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;rotLerp(FFF)F"),
            require = 0
    )
    private float syncVisualHeadYaw(float original, LivingEntity entity, S state, float partialTicks) {
        if (entity == Minecraft.getInstance().player && RotationManager.shouldSyncVisualHead()) {
            return Mth.rotLerp(partialTicks, RotationManager.getPrevVisualYaw(), RotationManager.getVisualYaw());
        }
        return original;
    }

    @ModifyExpressionValue(
            method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getXRot(F)F"),
            require = 0
    )
    private float syncVisualHeadPitch(float original, LivingEntity entity, S state, float partialTicks) {
        if (entity == Minecraft.getInstance().player && RotationManager.shouldSyncVisualHead()) {
            return Mth.rotLerp(partialTicks, RotationManager.getPrevVisualPitch(), RotationManager.getVisualPitch());
        }
        return original;
    }
}
