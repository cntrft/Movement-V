package org.lavaelytraunfix.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.NameTagState;
import org.lavaelytraunfix.core.TotemPopManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin<T extends Entity, S extends EntityRenderState> {

    @Unique
    private static final FormattedCharSequence MV_TRACER_GLYPH = Component.literal(" ").getVisualOrderText();

    @Unique
    private NameTagState.PlayerTagInfo mv$prevPlayerTag = null;

    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true, require = 0)
    private void keepPlayersForTracers(
            T entity, Frustum frustum, double camX, double camY, double camZ, float partialTick,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (ModConfig.playerTracersEnabled
                && entity instanceof Player
                && !(entity instanceof LocalPlayer)
                && !entity.isSpectator()) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void forcePlayerNametag(T entity, S state, float partialTick, CallbackInfo ci) {
        if (!ModConfig.playerNamesEnabled
                || !(entity instanceof Player player)
                || player instanceof LocalPlayer
                || player.isSpectator()) {
            NameTagState.PLAYER_TAGS.remove(state);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui != null && mc.gui.hud.isHidden()) {
            NameTagState.PLAYER_TAGS.remove(state);
            return;
        }

        double realDist = Math.sqrt(Math.max(0.0, state.distanceToCameraSq));
        if (NameTagState.PLAYER_TAGS.size() > 256) {
            NameTagState.PLAYER_TAGS.clear();
        }
        NameTagState.PLAYER_TAGS.put(state, new NameTagState.PlayerTagInfo(
                realDist,
                player.getHealth(),
                player.getMaxHealth(),
                player.getAbsorptionAmount(),
                ModConfig.isFriend(player.getScoreboardName()),
                TotemPopManager.getPops(player.getUUID())
        ));

        state.isDiscrete = false;
        if (state.distanceToCameraSq > 1000.0) {
            state.distanceToCameraSq = 1000.0;
        }
        if (state.nameTag == null) {
            state.nameTag = player.getDisplayName();
            state.nameTagAttachment = player.getAttachments().getNullable(
                    EntityAttachment.NAME_TAG, 0, player.getYRot(partialTick)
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
        this.mv$prevPlayerTag = NameTagState.currentPlayerTag;
        NameTagState.currentPlayerTag = ModConfig.playerNamesEnabled
                ? NameTagState.PLAYER_TAGS.get(state)
                : null;

        if (ModConfig.playerTracersEnabled && NameTagState.lastTracerFrameId != NameTagState.renderFrameId) {
            NameTagState.lastTracerFrameId = NameTagState.renderFrameId;
            submitPlayerTracers(poseStack, submitNodeCollector, camera);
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
        NameTagState.currentPlayerTag = this.mv$prevPlayerTag;
        this.mv$prevPlayerTag = null;
    }

    @Unique
    private static void submitPlayerTracers(
            PoseStack poseStack,
            SubmitNodeCollector collector,
            CameraRenderState camera
    ) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || (mc.gui != null && mc.gui.hud.isHidden())) {
            return;
        }

        float partialTick = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        Font font = mc.font;
        float bgW = font.width(" ") + 2.0F;
        float bgH = 9.0F;
        float thickness = 0.0024F;
        Quaternionf invCam = new Quaternionf(camera.orientation).conjugate();

        poseStack.pushPose();
        poseStack.last().pose().identity();
        poseStack.last().normal().identity();
        poseStack.last().pose().rotate(camera.orientation);

        for (Player target : mc.level.players()) {
            if (target == mc.player || !target.isAlive() || target.isSpectator()) {
                continue;
            }

            Vec3 tPos = target.getPosition(partialTick).add(0.0, target.getBbHeight() * 0.5, 0.0);
            double dx = tPos.x - camera.pos.x;
            double dy = tPos.y - camera.pos.y;
            double dz = tPos.z - camera.pos.z;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);

            Vector3f local = new Vector3f((float) dx, (float) dy, (float) dz);
            invCam.transform(local);

            float depth = -local.z;
            float px;
            float py;
            if (depth > 0.05F) {
                float proj = 0.5F / depth;
                px = local.x * proj;
                py = local.y * proj;
                float len = (float) Math.hypot(px, py);
                if (len > 2.0F) {
                    float clamp = 2.0F / len;
                    px *= clamp;
                    py *= clamp;
                }
            } else {
                float len = (float) Math.hypot(local.x, local.y);
                if (len < 1.0e-4F) {
                    px = 0.0F;
                    py = -1.5F;
                } else {
                    px = (local.x / len) * 1.5F;
                    py = (local.y / len) * 1.5F;
                }
            }

            float lineLen = (float) Math.hypot(px, py);
            if (lineLen < 0.002F) {
                continue;
            }

            boolean isFriend = ModConfig.isFriend(target.getScoreboardName());
            int rgb = isFriend ? 0x00FFFF : ModConfig.resolveTracerColorRgb(dist, target.getTeamColor());
            int argb = 0xCC000000 | (rgb & 0x00FFFFFF);
            float angle = (float) Math.atan2(py, px);

            poseStack.pushPose();
            poseStack.translate(0.0F, 0.0F, -0.5F);
            poseStack.last().pose().rotateZ(angle);
            poseStack.scale(lineLen / bgW, -(thickness / bgH), 1.0F);

            collector.submitText(
                    poseStack,
                    1.0F,
                    -3.5F,
                    MV_TRACER_GLYPH,
                    false,
                    Font.DisplayMode.SEE_THROUGH,
                    0x00F000F0,
                    0,
                    argb,
                    0
            );
            poseStack.popPose();
        }

        poseStack.popPose();
    }
}
