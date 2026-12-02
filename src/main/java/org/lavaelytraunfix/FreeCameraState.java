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
            if (ModConfig.rotHumanizeEnabled) {
                float step = Math.max(25.0F, ModConfig.clamp(ModConfig.rotSmoothSpeed, 15, 90));
                float yawDiff = Mth.wrapDegrees(camYaw - player.getYRot());
                player.setYRot(player.getYRot() + Mth.clamp(yawDiff, -step, step));
            } else {
                player.setYRot(camYaw);
            }
            boolean autoPitchActive = player.isFallFlying()
                    && ModConfig.elytraPitchEnabled
                    && !ModConfig.elytraControlEnabled
                    && (player.input == null || !player.input.keyPresses.shift());
            if (autoPitchActive) {
                camPitch = player.getXRot();
            } else if (ModConfig.rotHumanizeEnabled) {
                float step = Math.max(25.0F, ModConfig.clamp(ModConfig.rotSmoothSpeed, 15, 90));
                float pDiff = camPitch - player.getXRot();
                player.setXRot(Mth.clamp(player.getXRot() + Mth.clamp(pDiff, -step, step), -90.0F, 90.0F));
            } else {
                player.setXRot(camPitch);
            }
            return;
        }

        if (player.input == null || player.isPassenger()) {
            return;
        }

        int limit = ModConfig.freeCamFollowAngle;
        double forward = (player.input.keyPresses.forward() ? 1.0 : 0.0)
                - (player.input.keyPresses.backward() ? 1.0 : 0.0);
        double strafe = (player.input.keyPresses.left() ? 1.0 : 0.0)
                - (player.input.keyPresses.right() ? 1.0 : 0.0);

        updateHeadPitch(player, limit);

        if (forward == 0.0 && strafe == 0.0) {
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

                    float bodyDiff = Mth.wrapDegrees(newYaw - player.yBodyRot);
                    if (Math.abs(bodyDiff) > 15.0F) {
                        float bodyTarget = newYaw - Math.signum(bodyDiff) * 15.0F;
                        float toBody = Mth.wrapDegrees(bodyTarget - player.yBodyRot);
                        player.yBodyRot += Mth.clamp(toBody * 0.35F, -18.0F, 18.0F);
                    }
                }
            }
            return;
        }

        double rad = Math.toRadians(camYaw);
        double wx = strafe * Math.cos(rad) - forward * Math.sin(rad);
        double wz = forward * Math.cos(rad) + strafe * Math.sin(rad);
        float targetYaw = (float) Math.toDegrees(Math.atan2(-wx, wz));

        float diff = Mth.wrapDegrees(targetYaw - player.getYRot());
        float step = Mth.clamp(diff, -35.0F, 35.0F);
        player.setYRot(player.getYRot() + step);
    }

    private static void updateHeadPitch(LocalPlayer player, int limit) {
        if (limit >= 180) {
            return;
        }
        float pitchLimit = limit * 0.35F;
        float pitchDiff = camPitch - player.getXRot();
        if (Math.abs(pitchDiff) > pitchLimit) {
            float targetPitch = Mth.clamp(camPitch - Math.signum(pitchDiff) * pitchLimit, -90.0F, 90.0F);
            float toTarget = targetPitch - player.getXRot();
            float step = Math.abs(toTarget) < 1.0F
                    ? toTarget
                    : Mth.clamp(toTarget * 0.45F, -20.0F, 20.0F);
            player.setXRot(Mth.clamp(player.getXRot() + step, -90.0F, 90.0F));
        }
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
