package org.lavaelytraunfix;

import net.minecraft.client.player.LocalPlayer;

/**
 * KeepSprint (из LiquidBounce Nextgen 26.3):
 * Сохраняет спринт и заданный процент горизонтальной скорости (вместо ванильных 60%) при ударе по цели.
 */
public final class KeepSprint {
    public static boolean sprinting = false;

    private KeepSprint() {}

    public static void reset() {
        sprinting = false;
    }

    public static void onPostTick(LocalPlayer player) {
        sprinting = player != null && player.isSprinting();
    }

    public static boolean isActive() {
        return ModConfig.keepSprintEnabled;
    }

    public static double getMotion(LocalPlayer player) {
        if (!ModConfig.keepSprintEnabled) {
            return 0.6;
        }
        int pct = (player != null && player.hurtTime > 0)
                ? ModConfig.clamp(ModConfig.keepSprintHurtPercent, 60, 100)
                : ModConfig.clamp(ModConfig.keepSprintMotionPercent, 60, 100);
        return pct / 100.0;
    }
}
