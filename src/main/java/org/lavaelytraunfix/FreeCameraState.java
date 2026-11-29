package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

public final class FreeCameraState {
    public static boolean active = false;
    public static float camYaw = 0.0F;
    public static float camPitch = 0.0F;

    private FreeCameraState() {}

    public static void reset() {
        active = false;
    }

    public static boolean isActiveFor(Entity entity) {
        if (!ModConfig.freeThirdPersonEnabled) {
            active = false;
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null
                || entity != mc.player
                || mc.options == null
                || mc.options.getCameraType().isFirstPerson()) {
            active = false;
            return false;
        }
        if (!active) {
            camYaw = mc.player.getYRot();
            camPitch = mc.player.getXRot();
            active = true;
        }
        return true;
    }

    public static boolean isCameraRelativeMove(LocalPlayer player) {
        if (!isActiveFor(player)) {
            return false;
        }
        return !shouldSyncPlayerToCamera(player);
    }

    public static void onMouseTurn(LocalPlayer player, double deltaYRot, double deltaXRot) {
        if (!active) {
            camYaw = player.getYRot();
            camPitch = player.getXRot();
            active = true;
        }
        camYaw += (float) (deltaYRot * 0.15);
        camPitch = Mth.clamp(camPitch + (float) (deltaXRot * 0.15), -90.0F, 90.0F);
    }

    public static void tick(LocalPlayer player) {
        if (!isActiveFor(player)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null) {
            return;
        }

        if (shouldSyncPlayerToCamera(player)) {
            player.setYRot(camYaw);
            player.setXRot(camPitch);
            return;
        }

        if (player.input == null || player.isPassenger()) {
            return;
        }
        double forward = (player.input.keyPresses.forward() ? 1.0 : 0.0)
                - (player.input.keyPresses.backward() ? 1.0 : 0.0);
        double strafe = (player.input.keyPresses.left() ? 1.0 : 0.0)
                - (player.input.keyPresses.right() ? 1.0 : 0.0);

        // Когда персонаж стоит на месте
        if (forward == 0.0 && strafe == 0.0) {
            int limit = ModConfig.freeCamFollowAngle;
            if (limit < 180) {
                float diff = Mth.wrapDegrees(camYaw - player.getYRot());
                if (Math.abs(diff) > limit) {
                    float targetYaw = camYaw - Math.signum(diff) * limit;
                    float toTarget = Mth.wrapDegrees(targetYaw - player.getYRot());
                    float step = Math.abs(toTarget) < 1.5F
                            ? toTarget
                            : Mth.clamp(toTarget * 0.4F, -25.0F, 25.0F);
                    float newYaw = player.getYRot() + step;
                    player.setYRot(newYaw);
                    player.setYHeadRot(newYaw);

                    // Плавно подтягиваем тело за головой
                    float bodyDiff = Mth.wrapDegrees(newYaw - player.yBodyRot);
                    if (Math.abs(bodyDiff) > 15.0F) {
                        float bodyTarget = newYaw - Math.signum(bodyDiff) * 15.0F;
                        float toBody = Mth.wrapDegrees(bodyTarget - player.yBodyRot);
                        player.yBodyRot += Mth.clamp(toBody * 0.35F, -18.0F, 18.0F);
                    }

                    // Мягкий наклон головы по вертикали вслед за камерой
                    float targetPitch = Mth.clamp(camPitch, -45.0F, 45.0F);
                    float pitchDiff = targetPitch - player.getXRot();
                    player.setXRot(player.getXRot() + Mth.clamp(pitchDiff * 0.25F, -12.0F, 12.0F));
                }
            }
            return;
        }

        // При движении WASD поворачиваем персонажа в сторону хода относительно камеры
        double rad = Math.toRadians(camYaw);
        double wx = strafe * Math.cos(rad) - forward * Math.sin(rad);
        double wz = forward * Math.cos(rad) + strafe * Math.sin(rad);
        float targetYaw = (float) Math.toDegrees(Math.atan2(-wx, wz));

        float diff = Mth.wrapDegrees(targetYaw - player.getYRot());
        float step = Mth.clamp(diff, -35.0F, 35.0F);
        player.setYRot(player.getYRot() + step);
    }

    private static boolean shouldSyncPlayerToCamera(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        return mc.options.keyAttack.isDown()
                || mc.options.keyUse.isDown()
                || player.isUsingItem()
                || player.isFallFlying()
                || player.isSwimming();
    }
}
