package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.SlotManager;
import org.lavaelytraunfix.core.SprintController;

public final class NamiModules {
    private static final double DESYNC_OFFSET = 0.200009968835369999878673424677777777777761;
    private static int autoTotemCooldown = 0;

    private NamiModules() {}

    public static void reset() {
        autoTotemCooldown = 0;
    }

    public static void tick(LocalPlayer player) {
        if (autoTotemCooldown > 0) {
            autoTotemCooldown--;
        }
        if (player == null || !player.isAlive()) {
            return;
        }

        tickAutoLog(player);
        tickAutoTotem(player);
    }

    private static void tickAutoLog(LocalPlayer player) {
        if (!ModConfig.autoLogEnabled || player.isSpectator() || player.isCreative()) {
            return;
        }
        float totalHp = player.getHealth() + player.getAbsorptionAmount();
        if (totalHp <= ModConfig.autoLogHealth) {
            ModConfig.autoLogEnabled = false;
            ModConfig.save();
            if (player.connection != null && player.connection.getConnection() != null) {
                player.connection.getConnection().disconnect(
                        Component.literal("§b[VVVariousTweaks] §cAutoLog: здоровье <= " + ModConfig.autoLogHealth)
                );
            }
        }
    }

    private static void tickAutoTotem(LocalPlayer player) {
        if (!ModConfig.autoTotemEnabled || autoTotemCooldown > 0) {
            return;
        }
        if (player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            return;
        }
        if (player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()) {
            return;
        }

        float totalHp = player.getHealth() + player.getAbsorptionAmount();
        boolean needTotem = player.getOffhandItem().isEmpty()
                || totalHp <= ModConfig.autoTotemHealth
                || player.fallDistance >= 4.0F;
        if (!needTotem) {
            return;
        }

        // 1. В режиме GrimAC: если тотем в хотбаре, используем легитный F-свап (работает даже на бегу)
        for (int hotbar = 0; hotbar < 9; hotbar++) {
            if (player.getInventory().getItem(hotbar).is(Items.TOTEM_OF_UNDYING)) {
                if (ModConfig.grimAcModeEnabled && player.connection != null) {
                    if (SlotManager.acquireSilent(player, "AutoTotem", hotbar)) {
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
                            autoTotemCooldown = 3;
                            return;
                        } finally {
                            SlotManager.release(player);
                        }
                    }
                }
            }
        }

        // 2. Из основного инвентаря: 1-кликовый ContainerInput.SWAP (button=40) с паузой спринта под GrimAC
        MultiPlayerGameMode gm = Minecraft.getInstance().gameMode;
        if (gm == null) return;

        for (int i = 0; i < 36; i++) {
            if (player.getInventory().getItem(i).is(Items.TOTEM_OF_UNDYING)) {
                int containerSlot = i < 9 ? 36 + i : i;
                if (ModConfig.grimAcModeEnabled) {
                    if (player.isSprinting()) {
                        SprintController.pauseSprint(2);
                        return;
                    }
                    try {
                        gm.handleContainerInput(player.inventoryMenu.containerId, containerSlot, 40, ContainerInput.SWAP, player);
                        autoTotemCooldown = 4;
                        return;
                    } catch (Throwable ignored) {
                    }
                }
                if (MovementFeatures.equipOffhandItem(player, st -> st.is(Items.TOTEM_OF_UNDYING))) {
                    autoTotemCooldown = 3;
                    return;
                }
            }
        }
    }

    public static boolean performHitboxDesync(LocalPlayer player) {
        if (player == null || !player.isAlive() || player.isPassenger()) {
            return false;
        }
        Direction dir = player.getDirection();
        AABB aabb = player.getBoundingBox();
        Vec3 center = aabb.getCenter();
        double baseX = Math.floor(center.x) + 0.5 + dir.getStepX() * DESYNC_OFFSET;
        double baseZ = Math.floor(center.z) + 0.5 + dir.getStepZ() * DESYNC_OFFSET;

        double targetX = dir.getStepX() != 0 ? baseX : player.getX();
        double targetZ = dir.getStepZ() != 0 ? baseZ : player.getZ();

        player.setPos(targetX, player.getY(), targetZ);
        ChatCommands.sendChat("§b[VVVariousTweaks] §aHitboxDesync выполнен.");
        return true;
    }
}
