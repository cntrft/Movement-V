package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lavaelytraunfix.core.InventoryActionManager;
import org.lavaelytraunfix.core.SlotManager;

/**
 * Replenish (Shoreline + Meteor 26.3):
 * Автоматически пополняет стаки в хотбаре из основного инвентаря при падении ниже % порога
 * или при полном расходе стака. Поддерживает AllowResistant (обсидиан <-> плачущий обсидиан / энд-сундук).
 */
public final class Replenish {
    private static final ItemStack[] HOTBAR_CACHE = new ItemStack[9];
    private static int cooldownTicks = 0;

    static {
        for (int i = 0; i < 9; i++) {
            HOTBAR_CACHE[i] = ItemStack.EMPTY;
        }
    }

    private Replenish() {}

    public static void reset() {
        cooldownTicks = 0;
        for (int i = 0; i < 9; i++) {
            HOTBAR_CACHE[i] = ItemStack.EMPTY;
        }
    }

    public static void tick(LocalPlayer player) {
        if (cooldownTicks > 0) {
            cooldownTicks--;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.replenishEnabled
                || player == null
                || !player.isAlive()
                || player.isCreative()
                || player.isSpectator()
                || mc.gui.screen() != null
                || SlotManager.isLocked()
                || LavaSpoofState.isActive()) {
            if (player != null && mc.gui.screen() != null) {
                refreshCache(player);
            }
            return;
        }
        if (cooldownTicks > 0 || !InventoryActionManager.canOperateInventory(player)) {
            return;
        }

        int thresholdPct = ModConfig.clamp(ModConfig.replenishPercent, 5, 80);
        int selectedSlot = player.getInventory().getSelectedSlot();
        boolean usingMain = player.isUsingItem() && player.getUseItem() == player.getMainHandItem();

        for (int hotbar = 0; hotbar < 9; hotbar++) {
            if (usingMain && hotbar == selectedSlot) {
                continue;
            }
            ItemStack cur = player.getInventory().getItem(hotbar);
            ItemStack cached = HOTBAR_CACHE[hotbar];

            if (!cur.isEmpty()) {
                int maxStack = cur.getMaxStackSize();
                if (maxStack <= 1) {
                    HOTBAR_CACHE[hotbar] = ItemStack.EMPTY;
                    continue;
                }
                HOTBAR_CACHE[hotbar] = cur.copy();
                int minCount = Math.max(1, (maxStack * thresholdPct) / 100);
                if (cur.getCount() > minCount) continue;

                int srcInv = findReplacementSlot(player, cur, true);
                if (srcInv != -1) {
                    if (refillSlot(player, srcInv, hotbar, false)) {
                        cooldownTicks = ModConfig.clamp(ModConfig.replenishDelayTicks, 1, 10);
                        return;
                    }
                }
            } else if (!cached.isEmpty()) {
                // Стак полностью закончился — подбираем замену из инвентаря
                int srcInv = findReplacementSlot(player, cached, false);
                if (srcInv != -1) {
                    if (refillSlot(player, srcInv, hotbar, true)) {
                        HOTBAR_CACHE[hotbar] = player.getInventory().getItem(hotbar).copy();
                        cooldownTicks = ModConfig.clamp(ModConfig.replenishDelayTicks, 1, 10);
                        return;
                    }
                } else {
                    HOTBAR_CACHE[hotbar] = ItemStack.EMPTY;
                }
            }
        }
    }

    private static void refreshCache(LocalPlayer player) {
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.getInventory().getItem(i);
            HOTBAR_CACHE[i] = st.isEmpty() ? ItemStack.EMPTY : st.copy();
        }
    }

    private static boolean refillSlot(LocalPlayer player, int srcInvSlot, int hotbarSlot, boolean wasEmpty) {
        if (wasEmpty) {
            return InventoryActionManager.swapSlotWithHotbar(
                    player, srcInvSlot, hotbarSlot,
                    InventoryActionManager.PRIO_REPLENISH, true
            );
        }
        return InventoryActionManager.swapTwoSlots(
                player, srcInvSlot, 36 + hotbarSlot,
                InventoryActionManager.PRIO_REPLENISH, true
        );
    }

    private static int findReplacementSlot(LocalPlayer player, ItemStack target, boolean mustCombine) {
        // 1. Точное совпадение предмета и компонентов
        for (int i = 9; i < 36; i++) {
            ItemStack cand = player.getInventory().getItem(i);
            if (cand.isEmpty()) continue;
            if (ItemStack.isSameItemSameComponents(target, cand)) {
                return i;
            }
        }
        // 2. AllowResistant: взаимозаменяемость взрывоустойчивых блоков (обсидиан / плачущий / энд-сундук)
        if (!mustCombine && ModConfig.replenishAllowResistant && isBlastResistant(target)) {
            for (int i = 9; i < 36; i++) {
                ItemStack cand = player.getInventory().getItem(i);
                if (!cand.isEmpty() && isBlastResistant(cand)) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static boolean isBlastResistant(ItemStack st) {
        return st.is(Items.OBSIDIAN) || st.is(Items.CRYING_OBSIDIAN) || st.is(Items.ENDER_CHEST);
    }
}
