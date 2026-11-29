package org.lavaelytraunfix.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.player.Player;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin<T extends Entity, S extends EntityRenderState> {

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void forcePlayerNametag(T entity, S state, float partialTick, CallbackInfo ci) {
        if (!ModConfig.playerNamesEnabled
                || !(entity instanceof Player)
                || entity instanceof LocalPlayer
                || entity.isSpectator()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.options != null && mc.options.hideGui) {
            return;
        }

        state.isDiscrete = false;
        if (state.distanceToCameraSq > 1000.0) {
            state.distanceToCameraSq = 1000.0;
        }
        if (state.nameTag == null) {
            state.nameTag = entity.getDisplayName();
            state.nameTagAttachment = entity.getAttachments().getNullable(
                    EntityAttachment.NAME_TAG, 0, entity.getYRot(partialTick)
            );
        }
    }
}
