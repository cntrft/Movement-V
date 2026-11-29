package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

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

    // === 1. AutoLog (мгновенный выход при низком ХП) ===

    private static void tickAutoLog(LocalPlayer player) {
        if (!ModConfig.autoLogEnabled || player.isSpectator() || player.isCreative()) {
            return;
        }
        float totalHp = player.getHealth() + player.getAbsorptionAmount();
        if (totalHp <= ModConfig.autoLogHealth) {
            // Выключаем AutoLog перед выходом, чтобы не кикало сразу при перезаходе
            ModConfig.autoLogEnabled = false;
            ModConfig.save();
            if (player.connection != null && player.connection.getConnection() != null) {
                player.connection.getConnection().disconnect(
                        Component.literal("§b[VVVariousTweaks] §cAutoLog: здоровье <= " + ModConfig.autoLogHealth)
                );
            }
        }
    }

    // === 2. AutoTotem (автоподстановка тотема в левую руку) ===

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

        if (MovementFeatures.equipOffhandItem(player, st -> st.is(Items.TOTEM_OF_UNDYING))) {
            autoTotemCooldown = 3;
        }
    }

    // === 3. HitboxDesync (одноразовое микро-смещение хитбокса на углу блока) ===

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
