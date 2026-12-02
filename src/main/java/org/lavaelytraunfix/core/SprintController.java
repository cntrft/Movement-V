package org.lavaelytraunfix.core;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.tags.FluidTags;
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

        // KeyboardInputMixin уже пересчитал WASD под MoveFix: если пауза спринта или не идём вперёд по серверу — снимаем sprint
        boolean moveFixBlocksSprint = RotationManager.isMoveFixActive(player) && (!input.forward() || input.backward());
        if (pauseSprintTicks > 0 || moveFixBlocksSprint) {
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

        boolean shallowWater = player.isInWater() && !player.isEyeInFluid(FluidTags.WATER) && !player.isSwimming();
        boolean wantSprint = false;
        if (ModConfig.alwaysSprintEnabled) {
            boolean noSlowAllows = ModConfig.noSlowEnabled
                    && (ModConfig.noSlowMode == 0 || org.lavaelytraunfix.GrimModules.noSlowAllowThisTick);
            boolean itemAllows = !player.isUsingItem() || noSlowAllows;
            // Защита от GrimAC SprintG: не форсируем спринт в мелкой воде, пока голова над поверхностью
            if (itemAllows && !player.horizontalCollision && (!ModConfig.moveFixEnabled || !shallowWater)) {
                wantSprint = true;
            }
        }
        if (!wantSprint && ModConfig.autoFastSwimEnabled && player.isInWater() && !shallowWater) {
            // Ванильный вход в быстрое плавание (только когда глаза уже в воде — без флагов SprintG)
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
        if (grimSafePause) {
            player.setSprinting(false);
            pauseSprint(2);
            return true;
        }
        if (player.connection == null) {
            return false;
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
        if (!wasStopped || player == null || player.connection == null || ModConfig.noHungerEnabled) {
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
