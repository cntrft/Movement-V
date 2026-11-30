package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * ElytraRecast (из LiquidBounce 26.3 ModuleElytraRecast):
 * Моментально перезапускает полёт на элитрах при касании земли, если удерживается пробел.
 */
public final class ElytraRecast {
    private ElytraRecast() {}

    public static boolean shouldRecast(LocalPlayer player) {
        if (!ModConfig.elytraRecastEnabled || player == null || !player.isAlive() || LavaSpoofState.isActive()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.options == null || mc.gui.screen() != null) {
            return false;
        }
        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (chest.isEmpty() || !chest.has(DataComponents.GLIDER) || chest.nextDamageWillBreak()) {
            return false;
        }
        boolean jumpHeld = mc.options.keyJump.isDown()
                || (player.input != null && player.input.keyPresses.jump());
        return jumpHeld
                && !player.getAbilities().flying
                && !player.isPassenger()
                && !player.onClimbable()
                && !player.isInWater()
                && !player.hasEffect(MobEffects.LEVITATION)
                && !player.isFallFlying();
    }

    public static boolean recast(LocalPlayer player) {
        if (!shouldRecast(player) || player.connection == null) {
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
        return true;
    }
}
