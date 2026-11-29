package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

public final class FreecamState {
    public static boolean active = false;
    public static double x, y, z;
    public static double prevX, prevY, prevZ;
    public static float yaw, pitch;

    private FreecamState() {}

    public static void toggle(LocalPlayer player) {
        if (active) {
            disable();
        } else if (player != null) {
            enable(player);
        }
    }

    public static void enable(LocalPlayer player) {
        Vec3 eye = player.getEyePosition();
        x = prevX = eye.x;
        y = prevY = eye.y;
        z = prevZ = eye.z;
        yaw = player.getYRot();
        pitch = player.getXRot();
        active = true;
        ModConfig.freecamEnabled = true;
        FreeCameraState.reset();
    }

    public static void disable() {
        active = false;
        ModConfig.freecamEnabled = false;
    }

    public static void onMouseTurn(double deltaYRot, double deltaXRot) {
        yaw += (float) (deltaYRot * 0.15);
        pitch = Mth.clamp(pitch + (float) (deltaXRot * 0.15), -90.0F, 90.0F);
    }

    public static void tick(LocalPlayer player) {
        if (!ModConfig.freecamEnabled) {
            active = false;
            return;
        }
        if (player == null || !player.isAlive()) {
            disable();
            return;
        }
        if (!active) {
            enable(player);
        }

        prevX = x;
        prevY = y;
        prevZ = z;

        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null || mc.options == null) {
            return;
        }

        double forward = (MovementFeatures.isMappingKeyDown(mc.options.keyUp) ? 1.0 : 0.0)
                - (MovementFeatures.isMappingKeyDown(mc.options.keyDown) ? 1.0 : 0.0);
        double strafe = (MovementFeatures.isMappingKeyDown(mc.options.keyLeft) ? 1.0 : 0.0)
                - (MovementFeatures.isMappingKeyDown(mc.options.keyRight) ? 1.0 : 0.0);
        double vertical = (MovementFeatures.isMappingKeyDown(mc.options.keyJump) ? 1.0 : 0.0)
                - (MovementFeatures.isMappingKeyDown(mc.options.keyShift) ? 1.0 : 0.0);

        double speed = ModConfig.freecamSpeedPercent / 200.0; // 100% = 0.5 бл/тик (~10 бл/с)
        if (MovementFeatures.isMappingKeyDown(mc.options.keySprint)) {
            speed *= 2.0;
        }

        if (forward != 0.0 || strafe != 0.0) {
            double rad = Math.toRadians(yaw);
            double sin = Math.sin(rad);
            double cos = Math.cos(rad);
            double mx = strafe * cos - forward * sin;
            double mz = forward * cos + strafe * sin;
            double len = Math.hypot(mx, mz);
            if (len > 1.0e-6) {
                x += (mx / len) * speed;
                z += (mz / len) * speed;
            }
        }
        if (vertical != 0.0) {
            y += vertical * speed;
        }
    }

    public static double getLerpedX(float partialTick) {
        return Mth.lerp(partialTick, prevX, x);
    }

    public static double getLerpedY(float partialTick) {
        return Mth.lerp(partialTick, prevY, y);
    }

    public static double getLerpedZ(float partialTick) {
        return Mth.lerp(partialTick, prevZ, z);
    }
}
