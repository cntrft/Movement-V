package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;

/**
 * ElytraRecast & GrimAC 2.3.75 Elytra Glide Controller (ElytraA–I):
 * - Управляет импульсом jump в KeyboardInputMixin (1 тик jump=false -> 1 тик jump=true + START_FALL_FLYING),
 *   полностью соблюдая GrimAC 2.3.75 ElytraB (no release / no jump), ElytraC (КД >= 2 тика) и ElytraF (!onGround).
 */
public final class ElytraRecast {
    private static boolean lastInputJump = false;
    private static boolean lastTickOnGround = true;
    private static int ticksSinceGlidePacket = 10;
    private static int forceJumpMode = 0; // 0=нет, -1=принуд. jump=false, +1=принуд. jump=true
    private static boolean wantDeploy = false;
    private static boolean deployReadyThisTick = false;

    private ElytraRecast() {}

    public static void reset() {
        lastInputJump = false;
        lastTickOnGround = true;
        ticksSinceGlidePacket = 10;
        forceJumpMode = 0;
        wantDeploy = false;
        deployReadyThisTick = false;
    }

    public static void onTickStart(LocalPlayer player) {
        if (ticksSinceGlidePacket < 100) {
            ticksSinceGlidePacket++;
        }
        deployReadyThisTick = false;
        if (player == null || !player.isAlive() || player.isFallFlying() || player.onGround()) {
            wantDeploy = false;
            if (player == null || player.isFallFlying()) {
                forceJumpMode = 0;
            }
        }
    }

    public static void onTickEnd(LocalPlayer player) {
        lastTickOnGround = player != null && player.onGround();
    }

    /**
     * Вызывается из KeyboardInputMixin.tick() (в самом конце модификации Input):
     * формирует правильный импульс jump=false -> jump=true под GrimAC ElytraB и отслеживает реальный jump.
     */
    public static Input applyGlideJumpPulse(LocalPlayer player, Input input) {
        if (input == null) {
            return null;
        }
        Input out = input;
        if (ModConfig.moveFixEnabled && player != null && !player.isFallFlying() && !player.onGround()) {
            if (forceJumpMode == -1) {
                if (out.jump()) {
                    out = new Input(out.forward(), out.backward(), out.left(), out.right(), false, out.shift(), out.sprint());
                }
                forceJumpMode = wantDeploy ? 1 : 0;
            } else if (forceJumpMode == 1 && wantDeploy) {
                if (!out.jump()) {
                    out = new Input(out.forward(), out.backward(), out.left(), out.right(), true, out.shift(), out.sprint());
                }
                deployReadyThisTick = true;
                forceJumpMode = 0;
                wantDeploy = false;
            }
        } else if (forceJumpMode != 0) {
            forceJumpMode = 0;
            wantDeploy = false;
        }
        lastInputJump = out.jump();
        return out;
    }

    public static boolean canGlideLegally(LocalPlayer player) {
        if (player == null || !player.isAlive() || LavaSpoofState.isActive()) {
            return false;
        }
        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (chest.isEmpty() || !chest.has(DataComponents.GLIDER) || chest.nextDamageWillBreak()) {
            return false;
        }
        return !player.onGround()
                && !player.getAbilities().flying
                && !player.isPassenger()
                && !player.onClimbable()
                && !player.isInWater()
                && !player.hasEffect(MobEffects.LEVITATION)
                && !player.isFallFlying();
    }

    public static boolean shouldRecast(LocalPlayer player) {
        if (!ModConfig.elytraRecastEnabled || !canGlideLegally(player)) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.options == null || mc.gui.screen() != null) {
            return false;
        }
        return mc.options.keyJump.isDown()
                || (player.input != null && player.input.keyPresses.jump());
    }

    /**
     * Запрашивает безопасное раскрытие элитр (используется AutoDeploy, AutoElytraSwap, ElytraBounce, ElytraRecast).
     * В режиме MoveFix соблюдает ElytraB/C/F; вне MoveFix раскрывает сразу.
     */
    public static boolean requestSafeDeploy(LocalPlayer player) {
        if (!canGlideLegally(player) || player.connection == null) {
            return false;
        }
        if (!ModConfig.moveFixEnabled) {
            return sendGlideNow(player);
        }
        if (lastTickOnGround || ticksSinceGlidePacket < 2) {
            return false;
        }
        if (deployReadyThisTick) {
            deployReadyThisTick = false;
            return sendGlideNow(player);
        }
        // Планируем корректный импульс jump для ElytraB
        wantDeploy = true;
        forceJumpMode = lastInputJump ? -1 : 1;
        return false;
    }

    /**
     * Вызывается в MovementFeatures.onAiStepTail() ДО sendInput() и sendPosition().
     */
    public static void tickPendingDeploy(LocalPlayer player) {
        if (deployReadyThisTick && canGlideLegally(player) && !lastTickOnGround && ticksSinceGlidePacket >= 2) {
            deployReadyThisTick = false;
            sendGlideNow(player);
        }
    }

    public static boolean recast(LocalPlayer player) {
        if (!shouldRecast(player)) {
            return false;
        }
        return requestSafeDeploy(player);
    }

    private static boolean sendGlideNow(LocalPlayer player) {
        if (player == null || player.connection == null) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.getSoundManager() != null) {
            mc.getSoundManager().stop(SoundEvents.ELYTRA_FLYING.location(), SoundSource.PLAYERS);
        }
        player.startFallFlying();
        player.connection.send(new ServerboundPlayerCommandPacket(
                player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING
        ));
        ticksSinceGlidePacket = 0;
        return true;
    }
}
