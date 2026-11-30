package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lavaelytraunfix.core.SlotManager;

public final class AutoEat {
    private static boolean eating = false;
    private static int prevSlot = -1;

    private AutoEat() {}

    public static boolean isEatingNow() {
        return eating;
    }

    public static void reset() {
        if (eating) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.options != null) {
                mc.options.keyUse.setDown(false);
            }
        }
        eating = false;
        prevSlot = -1;
    }

    public static void tick(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.autoEatEnabled
                || player == null
                || !player.isAlive()
                || player.isCreative()
                || player.isSpectator()
                || mc.options == null
                || mc.gui.screen() != null) {
            stopEating(player, mc);
            return;
        }

        int food = player.getFoodData().getFoodLevel();
        float hp = player.getHealth() + player.getAbsorptionAmount();
        boolean lowHp = hp <= ModConfig.autoEatHealth;
        boolean lowFood = food <= ModConfig.autoEatHunger;

        if (!eating) {
            if (!lowHp && !lowFood) {
                return;
            }
            int foodSlot = findBestFoodSlot(player, lowHp);
            if (foodSlot == -1) {
                return;
            }
            if (SlotManager.isLocked()) {
                return;
            }
            prevSlot = player.getInventory().getSelectedSlot();
            if (foodSlot != prevSlot) {
                SlotManager.selectNormal(player, "AutoEat", foodSlot);
            }
            eating = true;
            mc.options.keyUse.setDown(true);
        } else {
            boolean done = (food >= 20 || (!lowFood && food >= ModConfig.autoEatHunger + 2))
                    && hp > ModConfig.autoEatHealth + 2;
            ItemStack cur = player.getMainHandItem();
            if (done || !isSafeFood(cur)) {
                stopEating(player, mc);
            } else {
                mc.options.keyUse.setDown(true);
            }
        }
    }

    private static void stopEating(LocalPlayer player, Minecraft mc) {
        if (!eating) return;
        eating = false;
        if (mc != null && mc.options != null) {
            mc.options.keyUse.setDown(false);
        }
        if (player != null && prevSlot >= 0 && prevSlot <= 8
                && player.getInventory().getSelectedSlot() != prevSlot) {
            SlotManager.selectNormal(player, "AutoEat", prevSlot);
        }
        prevSlot = -1;
    }

    private static int findBestFoodSlot(LocalPlayer player, boolean preferGapple) {
        int bestSlot = -1;
        int bestScore = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.getInventory().getItem(i);
            int sc = foodScore(st, preferGapple);
            if (sc > bestScore) {
                bestScore = sc;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    private static boolean isSafeFood(ItemStack st) {
        if (st == null || st.isEmpty() || !st.has(DataComponents.FOOD)) {
            return false;
        }
        return !st.is(Items.ROTTEN_FLESH)
                && !st.is(Items.SPIDER_EYE)
                && !st.is(Items.PUFFERFISH)
                && !st.is(Items.POISONOUS_POTATO)
                && !st.is(Items.CHORUS_FRUIT)
                && !st.is(Items.SUSPICIOUS_STEW);
    }

    private static int foodScore(ItemStack st, boolean preferGapple) {
        if (!isSafeFood(st)) return 0;
        if (st.is(Items.ENCHANTED_GOLDEN_APPLE)) return preferGapple ? 120 : 60;
        if (st.is(Items.GOLDEN_APPLE)) return preferGapple ? 110 : 75;
        if (st.is(Items.GOLDEN_CARROT)) return 95;
        if (st.is(Items.COOKED_BEEF) || st.is(Items.COOKED_PORKCHOP)) return 90;
        if (st.is(Items.COOKED_MUTTON) || st.is(Items.COOKED_SALMON)) return 80;
        if (st.is(Items.BAKED_POTATO) || st.is(Items.BREAD) || st.is(Items.COOKED_CHICKEN)) return 70;
        return 40;
    }
}
