package org.lavaelytraunfix.core;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.HashedStack;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;

/**
 * Единый арбитр инвентарных действий (Nami + BepHax + Lambda):
 * - Исключает конфликты кликов между AutoTotem, ElytraReplace, AutoElytraSwap, AutoArmor, Replenish и InvResync.
 * - Ограничивает число кликов за тик и ставит спринт на паузу под GrimAC (MoveFix).
 * - Поддерживает InventoryResync через нативный ServerboundContainerClickPacket + HashedStack (26.3).
 */
public final class InventoryActionManager {
    public static final int PRIO_TOTEM = 100;
    public static final int PRIO_ELYTRA = 80;
    public static final int PRIO_ARMOR = 60;
    public static final int PRIO_REPLENISH = 40;
    public static final int PRIO_RESYNC = 20;

    private static int actionsThisTick = 0;
    private static int highestPriorityThisTick = 0;
    private static int resyncTimerTicks = 0;
    private static int emergencyStopInputTicks = 0;

    private InventoryActionManager() {}

    public static void reset() {
        actionsThisTick = 0;
        highestPriorityThisTick = 0;
        resyncTimerTicks = 0;
        emergencyStopInputTicks = 0;
    }

    public static void beginTick() {
        actionsThisTick = 0;
        highestPriorityThisTick = 0;
        if (emergencyStopInputTicks > 0) {
            emergencyStopInputTicks--;
        }
    }

    public static boolean shouldFreezeMoveInputForClick() {
        return ModConfig.moveFixEnabled && emergencyStopInputTicks > 0;
    }

    private static boolean isPlayerMovingOrSneaking(LocalPlayer player) {
        if (player == null) return false;
        if (player.isSprinting() || player.isShiftKeyDown()) return true;
        if (player.input != null && player.input.keyPresses != null) {
            var kp = player.input.keyPresses;
            if (kp.forward() || kp.backward() || kp.left() || kp.right() || kp.shift() || kp.sprint()) {
                return true;
            }
        }
        return false;
    }

    public static int toContainerSlot(int invIndex) {
        return invIndex < 9 ? (36 + invIndex) : invIndex;
    }

    public static boolean canOperateInventory(LocalPlayer player) {
        if (player == null || !player.isAlive()) {
            return false;
        }
        return player.containerMenu == player.inventoryMenu
                && player.containerMenu.getCarried().isEmpty();
    }

    public static boolean canPerform(LocalPlayer player, int priority, boolean grimSprintCheck) {
        if (!canOperateInventory(player)) {
            return false;
        }
        int limit = ModConfig.moveFixEnabled ? 1 : 2;
        if (priority < PRIO_TOTEM) {
            if (actionsThisTick >= limit) {
                return false;
            }
            if (highestPriorityThisTick >= PRIO_TOTEM) {
                return false;
            }
        }
        if (grimSprintCheck && ModConfig.moveFixEnabled && isPlayerMovingOrSneaking(player)) {
            if (priority >= PRIO_TOTEM) {
                // Аварийный AutoTotem из инвентаря под GrimAC 2.3.75 MultiActionsC: на 1 тик гасим WASD/Shift/Sprint
                SprintController.pauseSprint(2);
                emergencyStopInputTicks = 2;
            }
            return false;
        }
        return true;
    }

    public static boolean swapWithOffhandHotbarF(LocalPlayer player, int hotbarSlot) {
        if (player == null || player.connection == null || hotbarSlot < 0 || hotbarSlot > 8) {
            return false;
        }
        if (!SlotManager.acquireSilent(player, "InvOffhandF", hotbarSlot, true)) {
            return false;
        }
        try {
            LavaSpoofState.sendingInternalPacket = true;
            try {
                player.connection.send(new ServerboundPlayerActionPacket(
                        ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND,
                        BlockPos.ZERO,
                        Direction.DOWN
                ));
            } finally {
                LavaSpoofState.sendingInternalPacket = false;
            }
            // Локально зеркалим свап, чтобы при высоком пинге (>100мс) AutoTotem не отправил F-свап повторно
            ItemStack hbStack = player.getInventory().getItem(hotbarSlot);
            ItemStack offStack = player.getOffhandItem();
            player.getInventory().setItem(hotbarSlot, offStack);
            player.setItemSlot(EquipmentSlot.OFFHAND, hbStack);
            recordAction(PRIO_TOTEM);
            return true;
        } finally {
            SlotManager.release(player);
        }
    }

    public static boolean swapSlotWithOffhand(LocalPlayer player, int containerSlot, int priority, boolean grimSprintCheck) {
        Minecraft mc = Minecraft.getInstance();
        MultiPlayerGameMode gm = mc.gameMode;
        if (gm == null || !canPerform(player, priority, grimSprintCheck)) {
            return false;
        }
        try {
            gm.handleContainerInput(player.inventoryMenu.containerId, containerSlot, 40, ContainerInput.SWAP, player);
            recordAction(priority);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean swapSlotWithHotbar(LocalPlayer player, int containerSlot, int hotbarSlot, int priority, boolean grimSprintCheck) {
        Minecraft mc = Minecraft.getInstance();
        MultiPlayerGameMode gm = mc.gameMode;
        if (gm == null || hotbarSlot < 0 || hotbarSlot > 8 || !canPerform(player, priority, grimSprintCheck)) {
            return false;
        }
        try {
            gm.handleContainerInput(player.inventoryMenu.containerId, containerSlot, hotbarSlot, ContainerInput.SWAP, player);
            recordAction(priority);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Атомарная пара SWAP туда-обратно (для 2b2t NoSlow), учитывается как 1 действие и гарантирует возврат слота.
     */
    public static boolean swapHotbarAndBack(LocalPlayer player, int containerSlot, int hotbarSlot, int priority) {
        Minecraft mc = Minecraft.getInstance();
        MultiPlayerGameMode gm = mc.gameMode;
        if (gm == null || hotbarSlot < 0 || hotbarSlot > 8 || !canPerform(player, priority, false)) {
            return false;
        }
        int id = player.inventoryMenu.containerId;
        boolean swapped = false;
        try {
            gm.handleContainerInput(id, containerSlot, hotbarSlot, ContainerInput.SWAP, player);
            swapped = true;
            gm.handleContainerInput(id, containerSlot, hotbarSlot, ContainerInput.SWAP, player);
            swapped = false;
            recordAction(priority);
            return true;
        } catch (Throwable ignored) {
            if (swapped) {
                try {
                    gm.handleContainerInput(id, containerSlot, hotbarSlot, ContainerInput.SWAP, player);
                } catch (Throwable ignored2) {
                }
            }
            return false;
        }
    }

    public static boolean quickMoveSlot(LocalPlayer player, int containerSlot, int priority, boolean grimSprintCheck) {
        Minecraft mc = Minecraft.getInstance();
        MultiPlayerGameMode gm = mc.gameMode;
        if (gm == null || !canPerform(player, priority, grimSprintCheck)) {
            return false;
        }
        try {
            gm.handleContainerInput(player.inventoryMenu.containerId, containerSlot, 0, ContainerInput.QUICK_MOVE, player);
            recordAction(priority);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean swapTwoSlots(LocalPlayer player, int slotA, int slotB, int priority, boolean grimSprintCheck) {
        Minecraft mc = Minecraft.getInstance();
        MultiPlayerGameMode gm = mc.gameMode;
        if (gm == null || slotA == slotB || !canPerform(player, priority, grimSprintCheck)) {
            return false;
        }
        try {
            int id = player.inventoryMenu.containerId;
            gm.handleContainerInput(id, slotA, 0, ContainerInput.PICKUP, player);
            gm.handleContainerInput(id, slotB, 0, ContainerInput.PICKUP, player);
            if (!player.inventoryMenu.getCarried().isEmpty()) {
                gm.handleContainerInput(id, slotA, 0, ContainerInput.PICKUP, player);
            }
            recordAction(priority);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Пересинхронизирует слоты инвентаря с сервером (схема Lambda InventoryResync для 26.3).
     */
    public static boolean resyncInventory(LocalPlayer player) {
        if (player == null || player.connection == null || !player.isAlive()) {
            return false;
        }
        AbstractContainerMenu menu = player.containerMenu;
        if (menu == null) {
            return false;
        }
        try {
            ContainerInput action = menu.getCarried().isEmpty()
                    ? ContainerInput.PICKUP_ALL
                    : ContainerInput.CLONE;
            HashedStack carriedHash = HashedStack.create(
                    menu.getCarried(),
                    player.connection.decoratedHashOpsGenenerator()
            );
            LavaSpoofState.sendingInternalPacket = true;
            try {
                player.connection.send(new ServerboundContainerClickPacket(
                        menu.containerId,
                        -1,
                        (short) 0,
                        (byte) 0,
                        action,
                        new Int2ObjectOpenHashMap<>(),
                        carriedHash
                ));
            } finally {
                LavaSpoofState.sendingInternalPacket = false;
            }
            recordAction(PRIO_RESYNC);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void tickResync(LocalPlayer player) {
        if (!ModConfig.invResyncEnabled || player == null || !player.isAlive()) {
            resyncTimerTicks = 0;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null || !canOperateInventory(player)) {
            return;
        }
        resyncTimerTicks++;
        int interval = ModConfig.clamp(ModConfig.invResyncDelayTicks, 40, 600);
        if (resyncTimerTicks >= interval && actionsThisTick == 0) {
            resyncTimerTicks = 0;
            resyncInventory(player);
        }
    }

    private static void recordAction(int priority) {
        actionsThisTick++;
        if (priority > highestPriorityThisTick) {
            highestPriorityThisTick = priority;
        }
    }
}
