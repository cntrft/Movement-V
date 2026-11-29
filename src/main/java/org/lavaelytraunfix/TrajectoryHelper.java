package org.lavaelytraunfix;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

public final class TrajectoryHelper {
    private static final FormattedCharSequence DOT_GLYPH = Component.literal(" ").getVisualOrderText();

    private TrajectoryHelper() {}

    public static void submitTrajectory(
            PoseStack poseStack,
            SubmitNodeCollector collector,
            CameraRenderState camera
    ) {
        if (!ModConfig.trajectoriesEnabled || FreecamState.active) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || (mc.gui != null && mc.gui.hud.isHidden())) {
            return;
        }

        ItemStack stack = findProjectileStack(player);
        if (stack.isEmpty()) {
            return;
        }

        double speed;
        double gravity;
        double drag = 0.99;

        if (stack.is(Items.BOW)) {
            int useTicks = player.isUsingItem() && player.getUseItem() == stack
                    ? stack.getUseDuration(player) - player.getUseItemRemainingTicks()
                    : 20;
            float f = Math.min(1.0F, useTicks / 20.0F);
            f = (f * f + f * 2.0F) / 3.0F;
            if (f < 0.1F) f = 1.0F;
            speed = f * 3.0;
            gravity = 0.05;
        } else if (stack.is(Items.CROSSBOW)) {
            speed = 3.15;
            gravity = 0.05;
        } else if (stack.is(Items.TRIDENT)) {
            speed = 2.5;
            gravity = 0.05;
        } else if (stack.is(Items.SPLASH_POTION) || stack.is(Items.LINGERING_POTION)) {
            speed = 0.5;
            gravity = 0.05;
        } else if (stack.is(Items.EXPERIENCE_BOTTLE)) {
            speed = 0.7;
            gravity = 0.07;
        } else if (stack.is(Items.WIND_CHARGE)) {
            speed = 1.5;
            gravity = 0.0;
            drag = 1.0;
        } else {
            // Эндер-жемчуг, снежок, яйцо
            speed = 1.5;
            gravity = 0.03;
        }

        float partialTick = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        Vec3 pos = player.getEyePosition(partialTick).add(0.0, -0.1, 0.0);
        Vec3 look = player.getViewVector(partialTick).normalize();
        Vec3 vel = look.scale(speed);

        List<Vec3> points = new ArrayList<>(64);
        points.add(pos);

        boolean hit = false;
        for (int i = 0; i < 80; i++) {
            Vec3 next = pos.add(vel);
            HitResult res = mc.level.clip(new ClipContext(
                    pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
            ));
            if (res.getType() != HitResult.Type.MISS) {
                points.add(res.getLocation());
                hit = true;
                break;
            }
            pos = next;
            points.add(pos);
            vel = vel.scale(drag).add(0.0, -gravity, 0.0);
            if (pos.y < mc.level.getMinY() - 10) {
                break;
            }
        }

        if (points.size() < 2) {
            return;
        }

        renderPoints(poseStack, collector, camera, mc.font, points, hit);
    }

    private static ItemStack findProjectileStack(LocalPlayer player) {
        if (isSupportedProjectile(player.getMainHandItem())) {
            return player.getMainHandItem();
        }
        if (isSupportedProjectile(player.getOffhandItem())) {
            return player.getOffhandItem();
        }
        return ItemStack.EMPTY;
    }

    private static boolean isSupportedProjectile(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.is(Items.CROSSBOW)) {
            return stack.has(DataComponents.CHARGED_PROJECTILES);
        }
        return stack.is(Items.BOW)
                || stack.is(Items.ENDER_PEARL)
                || stack.is(Items.SNOWBALL)
                || stack.is(Items.EGG)
                || stack.is(Items.SPLASH_POTION)
                || stack.is(Items.LINGERING_POTION)
                || stack.is(Items.EXPERIENCE_BOTTLE)
                || stack.is(Items.WIND_CHARGE)
                || stack.is(Items.TRIDENT);
    }

    private static void renderPoints(
            PoseStack poseStack,
            SubmitNodeCollector collector,
            CameraRenderState camera,
            Font font,
            List<Vec3> points,
            boolean hit
    ) {
        float bgW = font.width(" ") + 2.0F;
        float bgH = 9.0F;
        float thickness = 0.0032F;
        Quaternionf invCam = new Quaternionf(camera.orientation).conjugate();

        poseStack.pushPose();
        poseStack.last().pose().identity();
        poseStack.last().normal().identity();
        poseStack.last().pose().rotate(camera.orientation);

        float prevX = 0.0F;
        float prevY = 0.0F;
        boolean hasPrev = false;

        for (int i = 0; i < points.size(); i++) {
            Vec3 pt = points.get(i);
            Vector3f local = new Vector3f(
                    (float) (pt.x - camera.pos.x),
                    (float) (pt.y - camera.pos.y),
                    (float) (pt.z - camera.pos.z)
            );
            invCam.transform(local);
            float depth = -local.z;
            if (depth <= 0.12F) {
                hasPrev = false;
                continue;
            }
            float proj = 0.5F / depth;
            float px = local.x * proj;
            float py = local.y * proj;

            if (hasPrev) {
                float dx = px - prevX;
                float dy = py - prevY;
                float len = (float) Math.hypot(dx, dy);
                if (len > 0.001F && len < 1.8F) {
                    float angle = (float) Math.atan2(dy, dx);
                    int argb = (i == points.size() - 1 && hit) ? 0xEEFF5555 : 0xCC55FFFF;

                    poseStack.pushPose();
                    poseStack.translate(prevX, prevY, -0.5F);
                    poseStack.last().pose().rotateZ(angle);
                    poseStack.scale(len / bgW, -(thickness / bgH), 1.0F);
                    collector.submitText(
                            poseStack, 1.0F, -3.5F, DOT_GLYPH, false,
                            Font.DisplayMode.SEE_THROUGH, 0x00F000F0, 0, argb, 0
                    );
                    poseStack.popPose();
                }
            }

            // Маркер точки попадания
            if (i == points.size() - 1 && hit) {
                float marker = 0.014F;
                poseStack.pushPose();
                poseStack.translate(px - marker * 0.5F, py, -0.5F);
                poseStack.scale(marker / bgW, -(marker / bgH), 1.0F);
                collector.submitText(
                        poseStack, 1.0F, -3.5F, DOT_GLYPH, false,
                        Font.DisplayMode.SEE_THROUGH, 0x00F000F0, 0, 0xEEFF4444, 0
                );
                poseStack.popPose();
            }

            prevX = px;
            prevY = py;
            hasPrev = true;
        }

        poseStack.popPose();
    }
}
