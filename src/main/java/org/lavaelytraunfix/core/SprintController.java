package org.lavaelytraunfix.core;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Input;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;

/**
 * Ванильный контроллер спринта и авто-плавания (Minecraft 26.3):
 * - Работает через KeyboardInput (как реальное удержание Ctrl в ванили), ДО расчёта физики и отправки пакетов.
 * - Исключает рассинхрон ServerboundPlayerInputPacket и START_SPRINTING (никаких откатов при старте бега на GrimAC).
 * - Авто-плавание (autoFastSwimEnabled) также работает через ванильный sprint-ввод в воде без принудительного setSwimming().
 * - Поддерживает паузу спринта от KillAura / SuperKnockback / AutoTotem и блокировку спринта при MoveFix не вперёд.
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

    /**
     * Вызывается в LocalPlayer.aiStep() HEAD (ДО KeyboardInput.tick() и физики travel()).
     */
    public static void onAiStepHead(LocalPlayer player) {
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
        }
    }

    /**
     * Вызывается из KeyboardInputMixin.tick() — меняет флаг sprint() в Input до обработки LocalPlayer.aiStep().
     */
    public static Input modifyInput(Input input) {
        if (input == null) {
            return null;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc != null ? mc.player : null;
        if (player == null || !player.isAlive() || LavaSpoofState.isActive()) {
            return input;
        }

        // Если спринт на паузе (W-tap / AutoTotem) или MoveFix направлен не вперёд — снимаем sprint из ввода
        if (pauseSprintTicks > 0
                || (RotationManager.isMoveFixActive(player) && !RotationManager.isAdjustedForwardSprintSafe(player))) {
            if (!input.sprint()) {
                return input;
            }
            return new Input(
                    input.forward(), input.backward(), input.left(), input.right(),
                    input.jump(), input.shift(), false
            );
        }

        if (input.sprint()) {
            return input;
        }

        boolean movingForward = input.forward() && !input.backward() && !input.shift();
        if (!movingForward || player.isPassenger() || player.isFallFlying() || player.hasEffect(MobEffects.BLINDNESS)) {
            return input;
        }

        boolean hasFood = player.getFoodData().getFoodLevel() > 6 || player.getAbilities().mayfly;
        if (!hasFood) {
            return input;
        }

        boolean wantSprint = false;
        if (ModConfig.alwaysSprintEnabled) {
            boolean itemAllows = !player.isUsingItem() || ModConfig.noSlowEnabled;
            if (itemAllows && !player.horizontalCollision) {
                wantSprint = true;
            }
        }
        if (!wantSprint && ModConfig.autoFastSwimEnabled && player.isInWater()) {
            // Ванильный способ входа в позу быстрого плавания: просто держим sprint при движении вперёд в воде
            if (!player.isUsingItem()) {
                wantSprint = true;
            }
        }

        if (!wantSprint) {
            return input;
        }
        return new Input(
                input.forward(), input.backward(), input.left(), input.right(),
                input.jump(), input.shift(), true
        );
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
