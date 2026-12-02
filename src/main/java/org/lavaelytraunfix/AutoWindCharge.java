package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import org.lavaelytraunfix.core.PostRotationExecutor;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SlotManager;

/**
 * AutoWindCharge / WindHop (из LiquidBounce 26.3 + Nurik):
 * При удержании пробела на земле скрытно смотрит вниз (или назад-вниз для горизонтального рывка),
 * кидает Заряд ветра и отпускает прыжок ровно под тайминг взрыва.
 */
public final class AutoWindCharge {
    public static final String ROT_OWNER = "WindHop";
    private static boolean holdJump = false;
    private static int aimTicks = 0;
    private static int cooldownTicks = 0;

    private AutoWindCharge() {}

    public static void reset() {
        holdJump = false;
        aimTicks = 0;
        cooldownTicks = 0;
        RotationManager.clearOwner(ROT_OWNER);
    }

    public static void toggle() {
        ModConfig.windHopEnabled = !ModConfig.windHopEnabled;
        if (!ModConfig.windHopEnabled) {
            reset();
        }
        ModConfig.save();
        ChatCommands.sendChat("§b[VVVariousTweaks] §fWindHop: " + (ModConfig.windHopEnabled ? "§aВКЛ" : "§7ВЫКЛ"));
    }

    public static boolean shouldHoldJump() {
        return ModConfig.windHopEnabled && holdJump;
    }

    public static void tick(LocalPlayer player) {
        holdJump = false;
        if (cooldownTicks > 0) cooldownTicks--;

        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.windHopEnabled
                || player == null
                || mc.gameMode == null
                || mc.options == null
                || mc.gui.screen() != null
                || !player.isAlive()
                || player.isFallFlying()
                || player.isSwimming()
                || player.isInWater()
                || player.isInLava()
                || LavaSpoofState.isActive()
                || !mc.options.keyJump.isDown()) {
            aimTicks = 0;
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        if (cooldownTicks > 0) {
            return;
        }

        InteractionHand hand = null;
        int hotbarSlot = -1;
        if (player.getOffhandItem().is(Items.WIND_CHARGE)) {
            hand = InteractionHand.OFF_HAND;
        } else if (player.getMainHandItem().is(Items.WIND_CHARGE)) {
            hand = InteractionHand.MAIN_HAND;
        } else {
            for (int i = 0; i < 9; i++) {
                if (player.getInventory().getItem(i).is(Items.WIND_CHARGE)) {
                    hotbarSlot = i;
                    hand = InteractionHand.MAIN_HAND;
                    break;
                }
            }
        }
        if (hand == null) {
            return;
        }

        var stack = (hotbarSlot != -1) ? player.getInventory().getItem(hotbarSlot) : player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack)) {
            return;
        }

        if (!player.onGround()) {
            return;
        }

        float targetYaw = player.getYRot();
        float targetPitch = 90.0F;
        if (ModConfig.windHopHorizontal && player.isSprinting()) {
            targetYaw = player.getYRot() + 180.0F;
            targetPitch = ModConfig.clamp(ModConfig.windHopPitch, 55, 90);
        }

        RotationManager.request(ROT_OWNER, RotationManager.PRIO_SURROUND + 2, targetYaw, targetPitch, 2, false);

        float pitchErr = Math.abs(RotationManager.getEffectivePitch() - targetPitch);
        float yawErr = Math.abs(Mth.wrapDegrees(RotationManager.getEffectiveYaw() - targetYaw));
        boolean needYawCheck = ModConfig.windHopHorizontal && player.isSprinting();
        if ((ModConfig.moveFixEnabled || ModConfig.rotHumanizeEnabled)
                && (pitchErr > 15.0F || (needYawCheck && yawErr > 20.0F))) {
            aimTicks++;
            if (aimTicks < 8) {
                holdJump = true;
                return;
            }
        }

        aimTicks = 0;
        holdJump = true;

        final InteractionHand useHand = hand;
        final int useSlot = hotbarSlot;
        PostRotationExecutor.schedulePriority(() -> {
            Minecraft m = Minecraft.getInstance();
            LocalPlayer lp = m.player;
            MultiPlayerGameMode gm = m.gameMode;
            if (!ModConfig.windHopEnabled || lp == null || gm == null || !lp.isAlive()) {
                return;
            }
            boolean swapped = false;
            float prevYaw = lp.getYRot();
            float prevPitch = lp.getXRot();
            try {
                if (useSlot != -1) {
                    swapped = SlotManager.acquireSilent(lp, ROT_OWNER, useSlot);
                    if (!swapped) return;
                }
                lp.setYRot(RotationManager.getEffectiveYaw());
                lp.setXRot(RotationManager.getEffectivePitch());
                LavaSpoofState.sendingInternalUseItem = true;
                try {
                    gm.useItem(lp, useHand);
                } finally {
                    LavaSpoofState.sendingInternalUseItem = false;
                }
                lp.swing(useHand, SwingAnimation.DEFAULT, false);
                cooldownTicks = 4;
            } finally {
                lp.setYRot(prevYaw);
                lp.setXRot(prevPitch);
                if (swapped) {
                    SlotManager.release(lp);
                }
            }
        });
    }
}
