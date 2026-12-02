package org.lavaelytraunfix.core;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import org.lavaelytraunfix.CarriedItemSync;
import org.lavaelytraunfix.ModConfig;

/**
 * Единый менеджер хотбара (GrimAC 2.3.75 Ready):
 * - Исключает конфликты Silent Swap между KillAura, CrystalAura, Surround, GrimScaffold, AutoEat и др.
 * - При активном MoveFix откладывает возврат слота на начало следующего тика (до действий),
 *   полностью исключая флаги PacketOrderE (смена слота после атаки/клика в том же тике) и BadPacketsA.
 */
public final class SlotManager {
    private static int savedSlot = -1;
    private static int lockDepth = 0;
    private static String owner = null;
    private static boolean immediateRestore = false;

    private static int deferredRestoreSlot = -1;
    private static int deferredTempSlot = -1;

    private SlotManager() {}

    public static void reset() {
        savedSlot = -1;
        lockDepth = 0;
        owner = null;
        immediateRestore = false;
        deferredRestoreSlot = -1;
        deferredTempSlot = -1;
    }

    public static boolean isLocked() {
        return lockDepth > 0;
    }

    public static boolean isOwnedBy(String name) {
        return lockDepth > 0 && name != null && name.equals(owner);
    }

    /**
     * Вызывается в самом начале onAiStepHead() (следующий тик, ДО любых действий):
     * безопасно возвращает отложенный слот без флага PacketOrderE.
     */
    public static void tickDeferredRestore(LocalPlayer player) {
        if (deferredRestoreSlot < 0 || deferredRestoreSlot > 8) {
            deferredRestoreSlot = -1;
            deferredTempSlot = -1;
            return;
        }
        int restore = deferredRestoreSlot;
        int temp = deferredTempSlot;
        deferredRestoreSlot = -1;
        deferredTempSlot = -1;
        if (player != null && player.isAlive()
                && player.getInventory().getSelectedSlot() == temp
                && temp != restore) {
            player.getInventory().setSelectedSlot(restore);
            sync(Minecraft.getInstance().gameMode);
        }
    }

    public static boolean acquireSilent(LocalPlayer player, String requester, int targetSlot) {
        return acquireSilent(player, requester, targetSlot, false);
    }

    public static boolean acquireSilent(LocalPlayer player, String requester, int targetSlot, boolean forceImmediateRestore) {
        if (player == null || targetSlot < 0 || targetSlot > 8) {
            return false;
        }
        if (lockDepth > 0 && !requester.equals(owner)) {
            return false;
        }
        int cur = player.getInventory().getSelectedSlot();
        // Под GrimAC 2.3.75 PacketOrderE: запрещаем менять слот в этом же тике после уже выполненного действия
        if (ModConfig.moveFixEnabled
                && !forceImmediateRestore
                && cur != targetSlot
                && (PostRotationExecutor.hasEntityActionThisTick() || PostRotationExecutor.hasBlockActionThisTick())) {
            return false;
        }
        if (lockDepth == 0) {
            if (deferredRestoreSlot >= 0 && deferredRestoreSlot <= 8 && cur == deferredTempSlot) {
                savedSlot = deferredRestoreSlot;
                deferredRestoreSlot = -1;
                deferredTempSlot = -1;
            } else {
                savedSlot = cur;
            }
            owner = requester;
            immediateRestore = forceImmediateRestore;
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
        deferredRestoreSlot = -1;
        deferredTempSlot = -1;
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
            boolean doImmediate = immediateRestore;
            savedSlot = -1;
            owner = null;
            immediateRestore = false;
            if (player != null && restore >= 0 && restore <= 8) {
                int cur = player.getInventory().getSelectedSlot();
                if (cur != restore) {
                    if (ModConfig.moveFixEnabled && !doImmediate) {
                        // Откладываем возврат на начало следующего тика (защита от GrimAC PacketOrderE)
                        deferredRestoreSlot = restore;
                        deferredTempSlot = cur;
                    } else {
                        player.getInventory().setSelectedSlot(restore);
                        sync(Minecraft.getInstance().gameMode);
                    }
                }
            }
        }
    }

    public static void sync(MultiPlayerGameMode gm) {
        if (gm instanceof CarriedItemSync sync) {
            sync.vv$syncCarriedItem();
        }
    }
}
