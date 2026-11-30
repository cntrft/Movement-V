package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.equipment.Equippable;
import org.lavaelytraunfix.core.InventoryActionManager;

import java.util.Locale;

/**
 * AutoArmor (Meteor 26.3 + Shoreline + LiquidBounce SaveArmor):
 * - Оценивает броню по Attributes.ARMOR, ARMOR_TOUGHNESS и зачарованиям (Protection / Blast Protection).
 * - Отдельный приоритет Blast Protection на штанах, ElytraPriority, игнор Curse of Binding.
 * - SaveArmor: автоматически меняет или снимает броню до поломки, чтобы не сжечь незерит в бою.
 */
public final class AutoArmor {
    private static int cooldownTicks = 0;

    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };
    private static final int[] CONTAINER_ARMOR_SLOTS = {5, 6, 7, 8};

    private AutoArmor() {}

    public static void reset() {
        cooldownTicks = 0;
    }

    public static void tick(LocalPlayer player) {
        if (cooldownTicks > 0) {
            cooldownTicks--;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.autoArmorEnabled
                || cooldownTicks > 0
                || player == null
                || !player.isAlive()
                || player.isCreative()
                || player.isSpectator()
                || mc.gui.screen() != null
                || LavaSpoofState.isActive()) {
            return;
        }
        if (!InventoryActionManager.canOperateInventory(player)) {
            return;
        }

        int minDurPct = ModConfig.clamp(ModConfig.autoArmorMinDurability, 0, 50);
        int effectiveSavePct = (minDurPct > 0) ? minDurPct : (ModConfig.autoArmorSaveArmor ? 5 : 0);

        for (int idx = 0; idx < 4; idx++) {
            EquipmentSlot slot = ARMOR_SLOTS[idx];
            int armorContainerSlot = CONTAINER_ARMOR_SLOTS[idx];
            ItemStack worn = player.getItemBySlot(slot);

            // Не снимаем элитры, если включён ElytraPriority или игрок сейчас летит / использует AutoElytraSwap
            if (slot == EquipmentSlot.CHEST && worn.has(DataComponents.GLIDER)) {
                if (ModConfig.autoArmorElytraPriority || player.isFallFlying() || ModConfig.autoElytraSwapEnabled) {
                    continue;
                }
            }

            // Невозможно снять броню с Проклятием несъёмности
            if (!worn.isEmpty() && getEnchantLevel(worn, "binding_curse") > 0) {
                continue;
            }

            boolean wornDamaged = !worn.isEmpty() && effectiveSavePct > 0 && isBelowDurability(worn, effectiveSavePct);
            int wornScore = wornDamaged ? -1 : scoreArmor(worn, slot, player);

            int bestInvIdx = -1;
            int bestScore = wornScore;

            for (int i = 0; i < 36; i++) {
                ItemStack cand = player.getInventory().getItem(i);
                if (!matchesArmorSlot(cand, slot)) continue;
                if (ModConfig.autoArmorNoBinding && getEnchantLevel(cand, "binding_curse") > 0) continue;
                if (effectiveSavePct > 0 && isBelowDurability(cand, effectiveSavePct)) continue;

                int sc = scoreArmor(cand, slot, player);
                if (sc > bestScore) {
                    bestScore = sc;
                    bestInvIdx = i;
                }
            }

            if (bestInvIdx != -1) {
                int fromContainer = InventoryActionManager.toContainerSlot(bestInvIdx);
                boolean moved = worn.isEmpty()
                        ? InventoryActionManager.quickMoveSlot(
                                player, fromContainer,
                                InventoryActionManager.PRIO_ARMOR, true
                        )
                        : InventoryActionManager.swapTwoSlots(
                                player, fromContainer, armorContainerSlot,
                                InventoryActionManager.PRIO_ARMOR, true
                        );
                if (moved) {
                    cooldownTicks = ModConfig.clamp(ModConfig.autoArmorDelayTicks, 1, 20);
                    return;
                }
            } else if (wornDamaged && ModConfig.autoArmorSaveArmor && hasFreeInventorySlot(player)) {
                // SaveArmor: замены нет, но броня почти сломана — аккуратно снимаем в инвентарь
                if (InventoryActionManager.quickMoveSlot(
                        player, armorContainerSlot,
                        InventoryActionManager.PRIO_ARMOR, true
                )) {
                    cooldownTicks = ModConfig.clamp(ModConfig.autoArmorDelayTicks, 1, 20);
                    ChatCommands.sendChat("§b[AutoArmor] §eСнята повреждённая броня (SaveArmor).");
                    return;
                }
            }
        }
    }

    private static boolean hasFreeInventorySlot(LocalPlayer player) {
        for (int i = 0; i < 36; i++) {
            if (player.getInventory().getItem(i).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    public static boolean isBelowDurability(ItemStack stack, int minPercent) {
        if (stack == null || stack.isEmpty() || !stack.isDamageableItem()) return false;
        int max = stack.getMaxDamage();
        if (max <= 0) return false;
        int rem = Math.max(0, max - stack.getDamageValue());
        double pct = (rem * 100.0) / max;
        return pct <= minPercent;
    }

    private static boolean matchesArmorSlot(ItemStack stack, EquipmentSlot slot) {
        if (stack == null || stack.isEmpty() || stack.has(DataComponents.GLIDER)) {
            return false;
        }
        Equippable eq = stack.get(DataComponents.EQUIPPABLE);
        return eq != null && eq.slot() == slot;
    }

    private static int scoreArmor(ItemStack stack, EquipmentSlot slot, LocalPlayer player) {
        if (stack == null || stack.isEmpty() || stack.has(DataComponents.GLIDER)) {
            return 0;
        }
        int score = 0;

        boolean wantBlast = (ModConfig.autoArmorPriorityMode == 1)
                || (ModConfig.autoArmorBlastLeggings && slot == EquipmentSlot.LEGS);

        int prot = getEnchantLevel(stack, "protection_exact");
        int blast = getEnchantLevel(stack, "blast_protection");
        int fire = getEnchantLevel(stack, "fire_protection");
        int proj = getEnchantLevel(stack, "projectile_protection");
        int unb = getEnchantLevel(stack, "unbreaking");
        int mend = getEnchantLevel(stack, "mending");

        score += 3 * (wantBlast ? blast : prot);
        score += prot + blast + fire + proj + unb + (2 * mend);

        ItemAttributeModifiers mods = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if (mods != null) {
            for (ItemAttributeModifiers.Entry entry : mods.modifiers()) {
                if (entry.attribute().equals(Attributes.ARMOR)) {
                    score += (int) Math.round(entry.modifier().amount() * 5.0);
                } else if (entry.attribute().equals(Attributes.ARMOR_TOUGHNESS)) {
                    score += (int) Math.round(entry.modifier().amount() * 4.0);
                }
            }
        }

        if (stack.isDamageableItem() && stack.getMaxDamage() > 0) {
            int rem = Math.max(0, stack.getMaxDamage() - stack.getDamageValue());
            score += (rem * 3) / stack.getMaxDamage();
        }
        return score;
    }

    public static int getEnchantLevel(ItemStack stack, String key) {
        if (stack == null || stack.isEmpty()) return 0;
        ItemEnchantments ench = stack.get(DataComponents.ENCHANTMENTS);
        if (ench == null || ench.isEmpty()) return 0;
        for (var entry : ench.entrySet()) {
            String id = entry.getKey().toString().toLowerCase(Locale.ROOT);
            if ("protection_exact".equals(key)) {
                if (id.contains("protection")
                        && !id.contains("blast_")
                        && !id.contains("fire_")
                        && !id.contains("projectile_")) {
                    return entry.getIntValue();
                }
            } else if (id.contains(key)) {
                return entry.getIntValue();
            }
        }
        return 0;
    }
}
