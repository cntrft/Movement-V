package org.lavaelytraunfix.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.player.Player;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.NameTagState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin<T extends Entity, S extends EntityRenderState> {

    @Unique
    private double mv$prevPlayerDist = -1.0;

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void forcePlayerNametag(T entity, S state, float partialTick, CallbackInfo ci) {
        if (!ModConfig.playerNamesEnabled
                || !(entity instanceof Player)
                || entity instanceof LocalPlayer
                || entity.isSpectator()) {
            NameTagState.PLAYER_DISTANCES.remove(state);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui != null && mc.gui.hud.isHidden()) {
            NameTagState.PLAYER_DISTANCES.remove(state);
            return;
        }

        double realDist = Math.sqrt(Math.max(0.0, state.distanceToCameraSq));
        if (NameTagState.PLAYER_DISTANCES.size() > 256) {
            NameTagState.PLAYER_DISTANCES.clear();
        }
        NameTagState.PLAYER_DISTANCES.put(state, realDist);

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

    @Inject(method = "submit", at = @At("HEAD"))
    private void beforeEntitySubmit(
            S state,
            PoseStack poseStack,
            SubmitNodeCollector submitNodeCollector,
            CameraRenderState camera,
            CallbackInfo ci
    ) {
        this.mv$prevPlayerDist = NameTagState.currentPlayerDistance;
        if (ModConfig.playerNamesEnabled) {
            Double dist = NameTagState.PLAYER_DISTANCES.get(state);
            NameTagState.currentPlayerDistance = dist != null ? dist : -1.0;
        } else {
            NameTagState.currentPlayerDistance = -1.0;
        }
    }

    @Inject(method = "submit", at = @At("RETURN"))
    private void afterEntitySubmit(
            S state,
            PoseStack poseStack,
            SubmitNodeCollector submitNodeCollector,
            CameraRenderState camera,
            CallbackInfo ci
    ) {
        NameTagState.currentPlayerDistance = this.mv$prevPlayerDist;
        this.mv$prevPlayerDist = -1.0;
    }
}
