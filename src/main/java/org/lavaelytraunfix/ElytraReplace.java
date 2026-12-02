package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.lavaelytraunfix.core.InventoryActionManager;

/**
 * ElytraReplace (ThunderHack):
 * Автоматически меняет изношенные элитры на целые из инвентаря прямо в полёте,
 * когда остаток прочности падает до заданного порога.
 */
public final class ElytraReplace {
    private static int cooldownTicks = 0;

    private ElytraReplace() {}

    public static void reset() {
        cooldownTicks = 0;
    }

    public static void tick(LocalPlayer player) {
        if (cooldownTicks > 0) {
            cooldownTicks--;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.elytraReplaceEnabled
                || cooldownTicks > 0
                || player == null
                || !player.isAlive()
                || player.isCreative()
                || mc.gui.screen() != null
                || LavaSpoofState.isActive()
                || !InventoryActionManager.canOperateInventory(player)) {
            return;
        }

        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (chest.isEmpty() || !chest.has(DataComponents.GLIDER) || !chest.isDamageableItem()) {
            return;
        }
        if (AutoArmor.getEnchantLevel(chest, "binding_curse") > 0) {
            return;
        }

        int threshold = ModConfig.clamp(ModConfig.elytraReplaceDurability, 2, 100);
        int rem = Math.max(0, chest.getMaxDamage() - chest.getDamageValue());
        if (rem > threshold) {
            return;
        }

        int bestInvIdx = -1;
        int bestRem = rem + 5;
        for (int i = 0; i < 36; i++) {
            ItemStack st = player.getInventory().getItem(i);
            if (st.isEmpty() || !st.has(DataComponents.GLIDER) || !st.isDamageableItem()) continue;
            int candRem = Math.max(0, st.getMaxDamage() - st.getDamageValue());
            if (candRem > bestRem) {
                bestRem = candRem;
                bestInvIdx = i;
            }
        }

        if (bestInvIdx != -1) {
            int fromSlot = InventoryActionManager.toContainerSlot(bestInvIdx);
            if (InventoryActionManager.swapTwoSlots(
                    player, fromSlot, 6,
                    InventoryActionManager.PRIO_ELYTRA, false
            )) {
                cooldownTicks = 12;
                ChatCommands.sendChat("§b[ElytraReplace] §aЭлитры заменены (ост. прочн.: " + bestRem + ").");
            }
        }
    }
}
