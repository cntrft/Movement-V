package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.lavaelytraunfix.core.SlotManager;

/**
 * AutoTool (Shoreline + Meteor 26.3) и ToolSaver (Lambda + ThunderHack):
 * - AutoTool мгновенно подбирает лучший инструмент в хотбаре под блок (включая меч/ножницы для паутины).
 * - ToolSaver не даёт сломать дорогую кирку/меч/булаву в ноль, отменяя действие и уводя слот.
 */
public final class ToolHelper {
    private static int savedPreMineSlot = -1;
    private static int swappedToSlot = -1;
    private static boolean autoToolSwapped = false;
    private static int idleTicksAfterBreak = 0;
    private static long lastSaverWarnMs = 0L;

    private ToolHelper() {}

    public static void reset() {
        savedPreMineSlot = -1;
        swappedToSlot = -1;
        autoToolSwapped = false;
        idleTicksAfterBreak = 0;
        lastSaverWarnMs = 0L;
    }

    public static void tick(LocalPlayer player) {
        if (!autoToolSwapped) return;
        Minecraft mc = Minecraft.getInstance();
        if (player == null || !player.isAlive() || mc.options == null) {
            reset();
            return;
        }
        if (!ModConfig.autoToolEnabled || !ModConfig.autoToolSwitchBack) {
            autoToolSwapped = false;
            savedPreMineSlot = -1;
            return;
        }
        if (mc.options.keyAttack.isDown()) {
            idleTicksAfterBreak = 0;
            return;
        }
        idleTicksAfterBreak++;
        if (player.getInventory().getSelectedSlot() != swappedToSlot) {
            // Игрок сам переключил слот — не перебиваем его выбор
            autoToolSwapped = false;
            savedPreMineSlot = -1;
            swappedToSlot = -1;
            idleTicksAfterBreak = 0;
            return;
        }
        if (idleTicksAfterBreak >= 3) {
            if (!SlotManager.isLocked() && savedPreMineSlot >= 0 && savedPreMineSlot <= 8) {
                SlotManager.selectNormal(player, "AutoTool", savedPreMineSlot);
            }
            autoToolSwapped = false;
            savedPreMineSlot = -1;
            swappedToSlot = -1;
            idleTicksAfterBreak = 0;
        }
    }

    /**
     * Вызывается из MultiPlayerGameModeMixin (startDestroyBlock / continueDestroyBlock HEAD).
     * Возвращает true, если копание нужно ОТМЕНИТЬ (сработал ToolSaver).
     */
    public static boolean handleBlockBreak(LocalPlayer player, BlockPos pos) {
        if (player == null || player.level() == null || pos == null
                || player.isCreative() || player.isSpectator()
                || BedrockBreaker.isActive() || LavaSpoofState.isActive()) {
            return false;
        }

        BlockState state = player.level().getBlockState(pos);
        if (state.isAir()) return false;

        // 1. AutoTool: подбираем лучший здоровый инструмент (уступаем пакетному SpeedMine с AutoSwap)
        if (ModConfig.autoToolEnabled
                && !(SpeedMine.isPacketMode() && ModConfig.speedMineAutoSwap)
                && !SlotManager.isLocked()
                && !AutoEat.isEatingNow()) {
            int best = findBestToolSlot(player, state);
            int cur = player.getInventory().getSelectedSlot();
            if (best != -1 && best != cur) {
                if (!autoToolSwapped) {
                    savedPreMineSlot = cur;
                    autoToolSwapped = true;
                }
                swappedToSlot = best;
                idleTicksAfterBreak = 0;
                SlotManager.selectNormal(player, "AutoTool", best);
            }
        }

        // 2. ToolSaver: защищаем выбранный инструмент от поломки
        if (ModConfig.toolSaverEnabled && isProtectedTool(player.getMainHandItem()) && isToolCritical(player.getMainHandItem())) {
            int safeSlot = findSafeFallbackSlot(player);
            if (safeSlot != -1 && !SlotManager.isLocked()) {
                SlotManager.selectNormal(player, "ToolSaver", safeSlot);
            }
            warnToolSaver("инструмент");
            return true;
        }
        return false;
    }

    /**
     * Вызывается из MultiPlayerGameModeMixin.attack HEAD.
     * Возвращает true, если атаку нужно ОТМЕНИТЬ ради спасения оружия.
     */
    public static boolean handleBeforeAttack(LocalPlayer player) {
        if (!ModConfig.toolSaverEnabled || player == null || player.isCreative() || player.isSpectator()) {
            return false;
        }
        ItemStack held = player.getMainHandItem();
        if ((isProtectedWeapon(held) || isProtectedTool(held)) && isToolCritical(held)) {
            int safeSlot = findSafeFallbackSlot(player);
            if (safeSlot != -1 && !SlotManager.isLocked()) {
                SlotManager.selectNormal(player, "ToolSaver", safeSlot);
            }
            warnToolSaver("оружие");
            return true;
        }
        return false;
    }

    public static int findBestToolSlot(LocalPlayer player, BlockState state) {
        if (state.getBlock() instanceof WebBlock) {
            int shears = -1;
            for (int i = 0; i < 9; i++) {
                ItemStack st = player.getInventory().getItem(i);
                if (ModConfig.toolSaverEnabled && isProtectedTool(st) && isToolCritical(st)) continue;
                if (st.is(ItemTags.SWORDS)) return i;
                if (st.is(Items.SHEARS) && shears == -1) shears = i;
            }
            return shears;
        }

        int bestSlot = -1;
        float bestScore = 1.0F;
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.getInventory().getItem(i);
            if (st.isEmpty()) continue;
            if (ModConfig.toolSaverEnabled && isProtectedTool(st) && isToolCritical(st)) continue;

            float speed = st.getDestroySpeed(state);
            if (speed <= 1.0F) continue;
            int eff = AutoArmor.getEnchantLevel(st, "efficiency");
            if (eff > 0) {
                speed += eff * eff + 1.0F;
            }
            if (st.isCorrectToolForDrops(state)) {
                speed += 100.0F;
            }
            if (speed > bestScore) {
                bestScore = speed;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    public static boolean isToolCritical(ItemStack st) {
        if (st == null || st.isEmpty() || !st.isDamageableItem()) return false;
        int max = st.getMaxDamage();
        if (max <= 0) return false;
        int rem = Math.max(0, max - st.getDamageValue());
        int minPct = ModConfig.clamp(ModConfig.toolSaverPercent, 1, 30);
        return rem <= 5 || ((rem * 100.0) / max) <= minPct;
    }

    private static boolean isProtectedTool(ItemStack st) {
        if (st == null || st.isEmpty() || !st.isDamageableItem()) return false;
        return st.is(ItemTags.PICKAXES)
                || st.is(ItemTags.AXES)
                || st.is(ItemTags.SHOVELS)
                || st.is(ItemTags.HOES)
                || st.is(ItemTags.SWORDS)
                || st.is(Items.SHEARS);
    }

    private static boolean isProtectedWeapon(ItemStack st) {
        if (st == null || st.isEmpty() || !st.isDamageableItem()) return false;
        return st.is(ItemTags.SWORDS)
                || st.is(ItemTags.AXES)
                || st.is(ItemTags.SPEARS)
                || st.is(Items.MACE)
                || st.is(Items.TRIDENT);
    }

    private static int findSafeFallbackSlot(LocalPlayer player) {
        int cur = player.getInventory().getSelectedSlot();
        for (int i = 0; i < 9; i++) {
            if (i == cur) continue;
            ItemStack st = player.getInventory().getItem(i);
            if (st.isEmpty() || (!isProtectedTool(st) && !isProtectedWeapon(st))) {
                return i;
            }
        }
        return -1;
    }

    private static void warnToolSaver(String what) {
        long now = System.currentTimeMillis();
        if (now - lastSaverWarnMs > 2500L) {
            lastSaverWarnMs = now;
            ChatCommands.sendChat("§b[ToolSaver] §eЗащита: " + what + " на грани поломки!");
        }
    }
}
