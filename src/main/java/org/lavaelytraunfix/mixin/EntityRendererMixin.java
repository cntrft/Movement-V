package org.lavaelytraunfix.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.player.Player;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.IdentityHashMap;
import java.util.Map;

@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin<T extends Entity, S extends EntityRenderState> {

    @Unique
    private static final int FULL_BRIGHT = 0x00F000F0;

    @Unique
    private static final Map<EntityRenderState, Double> MV_PLAYER_DISTANCES = new IdentityHashMap<>();

    @Unique
    private int mv$nameDisplayDepth = 0;

    @Unique
    private int mv$savedLightCoords = -1;

    @Unique
    private boolean mv$scaledNameTag = false;

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void forcePlayerNametag(T entity, S state, float partialTick, CallbackInfo ci) {
        if (!ModConfig.playerNamesEnabled
                || !(entity instanceof Player)
                || entity instanceof LocalPlayer
                || entity.isSpectator()) {
            MV_PLAYER_DISTANCES.remove(state);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui != null && mc.gui.hud.isHidden()) {
            MV_PLAYER_DISTANCES.remove(state);
            return;
        }

        double realDist = Math.sqrt(Math.max(0.0, state.distanceToCameraSq));
        if (MV_PLAYER_DISTANCES.size() > 256) {
            MV_PLAYER_DISTANCES.clear();
        }
        MV_PLAYER_DISTANCES.put(state, realDist);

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

    @Inject(method = "submitNameDisplay", at = @At("HEAD"), require = 0)
    private void beforeSubmitNameDisplay(
            CallbackInfo ci,
            @Local(argsOnly = true) EntityRenderState state,
            @Local(argsOnly = true) PoseStack poseStack
    ) {
        this.mv$nameDisplayDepth++;
        if (this.mv$nameDisplayDepth > 1) {
            return;
        }

        this.mv$savedLightCoords = -1;
        this.mv$scaledNameTag = false;

        if (!ModConfig.playerNamesEnabled || state == null) {
            return;
        }
        Double realDist = MV_PLAYER_DISTANCES.get(state);
        if (realDist == null) {
            return;
        }

        // Полная яркость текста (не темнеет ночью, в пещерах и в Незере)
        this.mv$savedLightCoords = state.lightCoords;
        state.lightCoords = FULL_BRIGHT;

        // Автомасштаб по дистанции + множитель из настроек
        if (state.nameTagAttachment != null) {
            double distScale = realDist > 8.0 ? Math.min(12.0, realDist / 8.0) : 1.0;
            double userMult = ModConfig.playerNameScalePercent / 100.0;
            float scale = (float) Math.max(0.5, Math.min(18.0, distScale * userMult));

            if (Math.abs(scale - 1.0F) > 0.01F) {
                double ax = state.nameTagAttachment.x;
                double ay = state.nameTagAttachment.y + 0.5;
                double az = state.nameTagAttachment.z;
                double extraLift = Math.max(0.0, (scale - 1.0) * 0.16);

                poseStack.pushPose();
                poseStack.translate(ax, ay + extraLift, az);
                poseStack.scale(scale, scale, scale);
                poseStack.translate(-ax, -ay, -az);
                this.mv$scaledNameTag = true;
            }
        }
    }

    @Inject(method = "submitNameDisplay", at = @At("RETURN"), require = 0)
    private void afterSubmitNameDisplay(
            CallbackInfo ci,
            @Local(argsOnly = true) EntityRenderState state,
            @Local(argsOnly = true) PoseStack poseStack
    ) {
        if (this.mv$nameDisplayDepth <= 0) {
            return;
        }
        this.mv$nameDisplayDepth--;
        if (this.mv$nameDisplayDepth > 0) {
            return;
        }

        if (this.mv$scaledNameTag) {
            poseStack.popPose();
            this.mv$scaledNameTag = false;
        }
        if (this.mv$savedLightCoords != -1 && state != null) {
            state.lightCoords = this.mv$savedLightCoords;
            this.mv$savedLightCoords = -1;
        }
        if (state != null) {
            MV_PLAYER_DISTANCES.remove(state);
        }
    }
}
