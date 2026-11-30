package org.lavaelytraunfix.core;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import org.lavaelytraunfix.CarriedItemSync;

/**
 * Единый менеджер хотбара: исключает конфликты Silent Swap между
 * KillAura, CrystalAura, Surround, GrimScaffold, AutoEat и MultiPlayerGameModeMixin.
 */
public final class SlotManager {
    private static int savedSlot = -1;
    private static int lockDepth = 0;
    private static String owner = null;

    private SlotManager() {}

    public static void reset() {
        savedSlot = -1;
        lockDepth = 0;
        owner = null;
    }

    public static boolean isLocked() {
        return lockDepth > 0;
    }

    public static boolean isOwnedBy(String name) {
        return lockDepth > 0 && name != null && name.equals(owner);
    }

    public static boolean acquireSilent(LocalPlayer player, String requester, int targetSlot) {
        if (player == null || targetSlot < 0 || targetSlot > 8) {
            return false;
        }
        if (lockDepth > 0 && !requester.equals(owner)) {
            return false;
        }
        int cur = player.getInventory().getSelectedSlot();
        if (lockDepth == 0) {
            savedSlot = cur;
            owner = requester;
        }
        lockDepth++;
        if (cur != targetSlot) {
            player.getInventory().setSelectedSlot(targetSlot);
            sync(Minecraft.getInstance().gameMode);
        }
        return true;
    }

    public static boolean selectNormal(LocalPlayer player, String requester, int targetSlot) {
        if (player == null || targetSlot < 0 || targetSlot > 8) {
            return false;
        }
        if (lockDepth > 0 && !requester.equals(owner)) {
            return false;
        }
        if (player.getInventory().getSelectedSlot() != targetSlot) {
            player.getInventory().setSelectedSlot(targetSlot);
            sync(Minecraft.getInstance().gameMode);
        }
        return true;
    }

    public static void release(LocalPlayer player) {
        if (lockDepth <= 0) {
            reset();
            return;
        }
        lockDepth--;
        if (lockDepth == 0) {
            int restore = savedSlot;
            savedSlot = -1;
            owner = null;
            if (player != null && restore >= 0 && restore <= 8
                    && player.getInventory().getSelectedSlot() != restore) {
                player.getInventory().setSelectedSlot(restore);
                sync(Minecraft.getInstance().gameMode);
            }
        }
    }

    public static void sync(MultiPlayerGameMode gm) {
        if (gm instanceof CarriedItemSync sync) {
            sync.vv$syncCarriedItem();
        }
    }
}
