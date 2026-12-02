package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import org.lavaelytraunfix.core.PostRotationExecutor;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;
import org.lavaelytraunfix.core.SlotManager;

/**
 * AutoXP / AutoMend (Shoreline + Epsilon):
 * Скрыто бросает пузырьки опыта себе под ноги через RotationManager + SlotManager + PostRotationExecutor.
 * При включённом DurabilityCheck автоматически выключается, когда вся броня починена до 100%.
 */
public final class AutoXP {
    public static final String ROT_OWNER = "AutoXP";
    private static int delayTicks = 0;
    private static boolean activeNow = false;

    private AutoXP() {}

    public static void reset() {
        delayTicks = 0;
        activeNow = false;
        RotationManager.clearOwner(ROT_OWNER);
    }

    public static boolean isActiveNow() {
        return activeNow;
    }

    public static void toggle() {
        ModConfig.autoXpEnabled = !ModConfig.autoXpEnabled;
        if (!ModConfig.autoXpEnabled) {
            reset();
        }
        ModConfig.save();
        ChatCommands.sendChat("§b[VVVariousTweaks] §fAutoXP: " + (ModConfig.autoXpEnabled ? "§aВКЛ" : "§7ВЫКЛ"));
    }

    public static void tick(LocalPlayer player) {
        activeNow = false;
        if (delayTicks > 0) {
            delayTicks--;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.autoXpEnabled
                || player == null
                || !player.isAlive()
                || mc.gameMode == null
                || mc.gui.screen() != null
                || LavaSpoofState.isActive()) {
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }
        if (!SetbackTracker.hasPassed(220L) || AutoEat.isEatingNow()) {
            return;
        }
        if (!ModConfig.autoXpMultitask && player.isUsingItem()) {
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        if (ModConfig.autoXpDurabilityCheck && isArmorFullyRepaired(player)) {
            ModConfig.autoXpEnabled = false;
            reset();
            ModConfig.save();
            ChatCommands.sendChat("§b[AutoXP] §aВся броня починена — модуль выключен.");
            return;
        }

        InteractionHand xpHand = null;
        int xpSlot = -1;
        if (player.getOffhandItem().is(Items.EXPERIENCE_BOTTLE)) {
            xpHand = InteractionHand.OFF_HAND;
        } else if (player.getMainHandItem().is(Items.EXPERIENCE_BOTTLE)) {
            xpHand = InteractionHand.MAIN_HAND;
        } else {
            xpSlot = findHotbarXpSlot(player);
            if (xpSlot != -1) {
                xpHand = InteractionHand.MAIN_HAND;
            }
        }

        if (xpHand == null) {
            ModConfig.autoXpEnabled = false;
            reset();
            ModConfig.save();
            ChatCommands.sendChat("§b[AutoXP] §eПузырьки опыта в хотбаре закончились.");
            return;
        }

        activeNow = true;
        if (ModConfig.autoXpRotate) {
            RotationManager.request(ROT_OWNER, RotationManager.PRIO_SURROUND + 5, player.getYRot(), 90.0F, 2, false);
        }

        if (delayTicks > 0) {
            return;
        }

        final InteractionHand hand = xpHand;
        final int slot = xpSlot;
        if (ModConfig.autoXpRotate) {
            PostRotationExecutor.schedulePriority(() -> {
                Minecraft m = Minecraft.getInstance();
                LocalPlayer lp = m.player;
                MultiPlayerGameMode mgm = m.gameMode;
                if (!ModConfig.autoXpEnabled || lp == null || mgm == null || !lp.isAlive()) {
                    return;
                }
                if (ModConfig.moveFixEnabled && Math.abs(RotationManager.getEffectivePitch() - 90.0F) > 12.0F) {
                    return;
                }
                throwBottles(lp, mgm, hand, slot);
            });
        } else {
            throwBottles(player, mc.gameMode, hand, slot);
        }
    }

    private static void throwBottles(LocalPlayer player, MultiPlayerGameMode gm, InteractionHand hand, int slot) {
        boolean swapped = false;
        try {
            if (slot != -1) {
                swapped = SlotManager.acquireSilent(player, ROT_OWNER, slot);
                if (!swapped) return;
            }
            int count = ModConfig.clamp(ModConfig.autoXpBottlesPerTick, 1, 4);
            float prevYaw = player.getYRot();
            float prevPitch = player.getXRot();
            boolean applyRot = ModConfig.autoXpRotate;
            if (applyRot) {
                player.setYRot(RotationManager.getEffectiveYaw());
                player.setXRot(RotationManager.getEffectivePitch());
            }
            try {
                for (int i = 0; i < count; i++) {
                    if (!player.getItemInHand(hand).is(Items.EXPERIENCE_BOTTLE)) {
                        break;
                    }
                    LavaSpoofState.sendingInternalUseItem = true;
                    try {
                        gm.useItem(player, hand);
                    } finally {
                        LavaSpoofState.sendingInternalUseItem = false;
                    }
                    if (ModConfig.autoXpSwing) {
                        player.swing(hand, SwingAnimation.DEFAULT, false);
                    }
                }
            } finally {
                if (applyRot) {
                    player.setYRot(prevYaw);
                    player.setXRot(prevPitch);
                }
            }
            delayTicks = ModConfig.clamp(ModConfig.autoXpDelayTicks, 0, 5);
        } finally {
            if (swapped) {
                SlotManager.release(player);
            }
        }
    }

    private static boolean isArmorFullyRepaired(LocalPlayer player) {
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        boolean hasRepairable = false;
        for (EquipmentSlot slot : slots) {
            ItemStack st = player.getItemBySlot(slot);
            if (!st.isEmpty() && st.isDamageableItem() && AutoArmor.getEnchantLevel(st, "mending") > 0) {
                hasRepairable = true;
                if (st.getDamageValue() > 0) {
                    return false;
                }
            }
        }
        ItemStack off = player.getOffhandItem();
        if (!off.isEmpty() && off.isDamageableItem() && AutoArmor.getEnchantLevel(off, "mending") > 0) {
            hasRepairable = true;
            if (off.getDamageValue() > 0) return false;
        }
        ItemStack main = player.getMainHandItem();
        if (!main.isEmpty() && main.isDamageableItem() && AutoArmor.getEnchantLevel(main, "mending") > 0) {
            hasRepairable = true;
            if (main.getDamageValue() > 0) return false;
        }
        return hasRepairable;
    }

    private static int findHotbarXpSlot(LocalPlayer player) {
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(Items.EXPERIENCE_BOTTLE)) {
                return i;
            }
        }
        return -1;
    }
}
