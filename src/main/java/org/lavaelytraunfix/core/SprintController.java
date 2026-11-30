package org.lavaelytraunfix.core;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.effect.MobEffects;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;

/**
 * Централизованный контроллер спринта:
 * - Дружит AlwaysSprint с KillAura, CrystalAura, SuperKnockback и AutoTotem.
 * - При активном MoveFix отключает спринт, если вектор движения не направлен вперёд от серверного yaw.
 * - Исключает дублирование STOP_SPRINTING / START_SPRINTING пакетов за 1 тик.
 */
public final class SprintController {
    private static int pauseSprintTicks = 0;
    private static boolean wTapStoppedThisTick = false;

    private SprintController() {}

    public static void reset() {
        pauseSprintTicks = 0;
        wTapStoppedThisTick = false;
    }

    public static void pauseSprint(int ticks) {
        if (ticks > pauseSprintTicks) {
            pauseSprintTicks = ticks;
        }
    }

    public static boolean isSprintPaused() {
        return pauseSprintTicks > 0;
    }

    public static void tick(LocalPlayer player) {
        wTapStoppedThisTick = false;
        if (player == null || !player.isAlive()) {
            reset();
            return;
        }

        if (pauseSprintTicks > 0) {
            pauseSprintTicks--;
            if (player.isSprinting()) {
                player.setSprinting(false);
            }
            return;
        }

        if (RotationManager.isMoveFixActive(player) && !RotationManager.isAdjustedForwardSprintSafe(player)) {
            if (player.isSprinting()) {
                player.setSprinting(false);
            }
            return;
        }

        if (!ModConfig.alwaysSprintEnabled
                || player.isSprinting()
                || player.input == null
                || !player.input.keyPresses.forward()
                || player.input.keyPresses.backward()
                || player.isShiftKeyDown()
                || (player.isUsingItem() && !ModConfig.noSlowEnabled)
                || player.horizontalCollision
                || player.isFallFlying()
                || player.isPassenger()
                || player.hasEffect(MobEffects.BLINDNESS)) {
            return;
        }

        if (player.getFoodData().getFoodLevel() > 6 || player.getAbilities().mayfly) {
            player.setSprinting(true);
        }
    }

    public static boolean requestAttackSprintStop(LocalPlayer player, boolean grimSafePause) {
        if (player == null || wTapStoppedThisTick || player.isShiftKeyDown() || !player.isSprinting()) {
            return false;
        }
        wTapStoppedThisTick = true;
        if (grimSafePause || ModConfig.grimAcModeEnabled) {
            player.setSprinting(false);
            pauseSprint(2);
            return true;
        }
        LavaSpoofState.sendingInternalPacket = true;
        try {
            player.connection.send(new ServerboundPlayerCommandPacket(
                    player, ServerboundPlayerCommandPacket.Action.STOP_SPRINTING
            ));
            return true;
        } finally {
            LavaSpoofState.sendingInternalPacket = false;
        }
    }

    public static void restoreSprintAfterAttack(LocalPlayer player, boolean wasStopped) {
        if (!wasStopped || player == null || ModConfig.grimAcModeEnabled || ModConfig.noHungerEnabled) {
            return;
        }
        if (player.isSprinting() && !isSprintPaused()) {
            LavaSpoofState.sendingInternalPacket = true;
            try {
                player.connection.send(new ServerboundPlayerCommandPacket(
                        player, ServerboundPlayerCommandPacket.Action.START_SPRINTING
                ));
            } finally {
                LavaSpoofState.sendingInternalPacket = false;
            }
        }
    }
}
