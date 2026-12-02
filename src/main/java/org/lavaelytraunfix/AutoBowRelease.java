package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;

/**
 * AutoBowRelease (из Open-Zio / Mio 2.4.4):
 * Автоматически отпускает тетиву лука на заданном натяжении (3..20 тиков)
 * и опционально выстреливает уже заряженный арбалет.
 */
public final class AutoBowRelease {
    private static boolean releasedDuringUse = false;

    private AutoBowRelease() {}

    public static void reset() {
        releasedDuringUse = false;
    }

    public static void tick(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.autoBowReleaseEnabled
                || player == null
                || mc.gameMode == null
                || mc.options == null
                || mc.gui.screen() != null
                || !player.isAlive()
                || LavaSpoofState.isActive()) {
            releasedDuringUse = false;
            return;
        }

        if (ModConfig.autoBowCrossbow && mc.options.keyUse.isDown() && fireChargedCrossbow(player, mc)) {
            return;
        }

        if (!player.isUsingItem()) {
            if (!mc.options.keyUse.isDown()) {
                releasedDuringUse = false;
            }
            return;
        }

        if (!player.getUseItem().is(Items.BOW) || !hasArrows(player)) {
            return;
        }

        int targetTicks = ModConfig.clamp(ModConfig.autoBowChargeTicks, 3, 20) + (releasedDuringUse ? 0 : 1);
        if (player.getTicksUsingItem() < targetTicks) {
            return;
        }

        InteractionHand usedHand = player.getUsedItemHand();
        mc.gameMode.releaseUsingItem(player);
        if (mc.options.keyUse.isDown()) {
            mc.gameMode.useItem(player, usedHand);
            player.swing(usedHand, SwingAnimation.DEFAULT, false);
        }
        releasedDuringUse = true;
    }

    private static boolean fireChargedCrossbow(LocalPlayer player, Minecraft mc) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack st = player.getItemInHand(hand);
            if (st.is(Items.CROSSBOW) && CrossbowItem.isCharged(st)) {
                mc.gameMode.useItem(player, hand);
                player.swing(hand, SwingAnimation.DEFAULT, false);
                return true;
            }
        }
        return false;
    }

    private static boolean hasArrows(LocalPlayer player) {
        if (player.isCreative()) return true;
        if (player.getOffhandItem().getItem() instanceof ArrowItem) return true;
        for (int i = 0; i < 36; i++) {
            if (player.getInventory().getItem(i).getItem() instanceof ArrowItem) {
                return true;
            }
        }
        return false;
    }
}
