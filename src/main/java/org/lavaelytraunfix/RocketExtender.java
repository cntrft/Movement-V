package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * RocketExtender (из Open-Zio / Mio 2.4.4 RocketExtenderModule):
 * Продлевает время жизни активной ракеты фейерверка за счёт удержания входящих ClientboundPingPacket
 * и блокировки клиентского удаления сущности ракеты (с жёстким контролем таймаута и дистанции).
 */
public final class RocketExtender {
    private static final ConcurrentLinkedQueue<ClientboundPingPacket> HELD_PINGS = new ConcurrentLinkedQueue<>();

    private static volatile int trackedRocketId = -1;
    private static volatile boolean serverRemovalReceived = false;
    private static Vec3 launchPosition = null;
    private static BlockPos rangeAnchor = null;
    private static boolean needsRangeAnchor = false;
    private static long extensionStartMs = 0L;

    private RocketExtender() {}

    public static void reset() {
        trackedRocketId = -1;
        serverRemovalReceived = false;
        launchPosition = null;
        rangeAnchor = null;
        needsRangeAnchor = false;
        extensionStartMs = 0L;
        HELD_PINGS.clear();
    }

    public static void toggle() {
        ModConfig.rocketExtenderEnabled = !ModConfig.rocketExtenderEnabled;
        if (!ModConfig.rocketExtenderEnabled) {
            endExtension();
        }
        ModConfig.save();
        ChatCommands.sendChat("§b[VVVariousTweaks] §fRocketExtender: " + (ModConfig.rocketExtenderEnabled ? "§aВКЛ" : "§7ВЫКЛ"));
    }

    public static boolean isTrackedRocket(FireworkRocketEntity entity) {
        return ModConfig.rocketExtenderEnabled
                && !ModConfig.antiMovedWronglyEnabled
                && entity != null
                && trackedRocketId != -1
                && entity.getId() == trackedRocketId;
    }

    public static boolean isExtending() {
        return ModConfig.rocketExtenderEnabled && trackedRocketId != -1;
    }

    public static double getRemainingSeconds() {
        if (!isExtending() || extensionStartMs == 0L) {
            return 0.0;
        }
        long timeoutMs = ModConfig.clamp(ModConfig.rocketExtenderTimeoutSec, 3, 55) * 1000L;
        long rem = Math.max(0L, timeoutMs - (System.currentTimeMillis() - extensionStartMs));
        return rem / 1000.0;
    }

    public static void onOutgoingPacket(Packet<?> packet) {
        if (!ModConfig.rocketExtenderEnabled || ModConfig.antiMovedWronglyEnabled || packet == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;

        if (packet instanceof ServerboundUseItemPacket useItem) {
            if (player.getItemInHand(useItem.hand()).is(Items.FIREWORK_ROCKET)) {
                launchPosition = player.position();
                serverRemovalReceived = false;
            }
        } else if (packet instanceof ServerboundInteractPacket && trackedRocketId != -1 && serverRemovalReceived) {
            mc.execute(RocketExtender::endExtension);
        }
    }

    public static void onEntitySpawn(ClientboundAddEntityPacket packet) {
        if (!ModConfig.rocketExtenderEnabled || ModConfig.antiMovedWronglyEnabled || packet == null) {
            return;
        }
        if (packet.getType() != EntityTypes.FIREWORK_ROCKET || launchPosition == null) {
            return;
        }
        Vec3 rocketPos = new Vec3(packet.getX(), packet.getY(), packet.getZ());
        if (launchPosition.distanceToSqr(rocketPos) <= 36.0) {
            trackedRocketId = packet.getId();
            needsRangeAnchor = true;
            serverRemovalReceived = false;
            extensionStartMs = System.currentTimeMillis();
        }
    }

    /**
     * Вызывается из ClientLevelMixin.removeEntity (HEAD).
     * Возвращает true, если удаление ракеты нужно отменить.
     */
    public static boolean shouldCancelRemoveEntity(int entityId) {
        if (ModConfig.rocketExtenderEnabled
                && !ModConfig.antiMovedWronglyEnabled
                && trackedRocketId != -1
                && entityId == trackedRocketId) {
            serverRemovalReceived = true;
            return true;
        }
        return false;
    }

    /**
     * Вызывается из ConnectionMixin (может быть Netty-поток!).
     */
    public static boolean onIncomingPacket(Packet<?> packet) {
        if (!ModConfig.rocketExtenderEnabled || ModConfig.antiMovedWronglyEnabled || packet == null) {
            return false;
        }
        if (packet instanceof ClientboundPingPacket ping && trackedRocketId != -1 && serverRemovalReceived) {
            HELD_PINGS.add(ping);
            return true;
        }
        if (packet instanceof ClientboundPlayerPositionPacket && trackedRocketId != -1) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) {
                mc.execute(RocketExtender::endExtension);
            }
        }
        return false;
    }

    public static void tick(LocalPlayer player) {
        if (!ModConfig.rocketExtenderEnabled || ModConfig.antiMovedWronglyEnabled
                || player == null || !player.isAlive() || player.level() == null) {
            if (trackedRocketId != -1 || !HELD_PINGS.isEmpty()) {
                endExtension();
            }
            return;
        }

        if (trackedRocketId == -1) {
            return;
        }

        if (needsRangeAnchor) {
            serverRemovalReceived = false;
            needsRangeAnchor = false;
            ChunkPos cp = player.chunkPosition();
            rangeAnchor = cp.getBlockAt(8, 0, 8);
        }

        if (!serverRemovalReceived) {
            ChunkPos cp = player.chunkPosition();
            rangeAnchor = cp.getBlockAt(8, 0, 8);
        }

        // Контроль дистанции от якоря чанка
        if (rangeAnchor != null) {
            int maxDist = Math.max(48, Minecraft.getInstance().options.getEffectiveRenderDistance() * 16);
            BlockPos flatPos = player.blockPosition().atY(0);
            if (!rangeAnchor.closerThan(flatPos, maxDist)) {
                endExtension();
                return;
            }
        }

        // Контроль таймаута
        long timeoutMs = ModConfig.clamp(ModConfig.rocketExtenderTimeoutSec, 3, 55) * 1000L;
        if (System.currentTimeMillis() - extensionStartMs >= timeoutMs) {
            endExtension();
            return;
        }

        if (!ModConfig.rocketExtenderHold && !player.isFallFlying()) {
            endExtension();
        }
    }

    public static void endExtension() {
        int prevId = trackedRocketId;
        trackedRocketId = -1;
        serverRemovalReceived = false;
        needsRangeAnchor = false;
        rangeAnchor = null;

        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.level instanceof ClientLevel level && prevId != -1) {
            List<Integer> toRemove = new ArrayList<>();
            for (Entity e : level.entitiesForRendering()) {
                if (e instanceof FireworkRocketEntity) {
                    toRemove.add(e.getId());
                }
            }
            for (int id : toRemove) {
                level.removeEntity(id, Entity.RemovalReason.KILLED);
            }
        }

        releaseHeldPings();
    }

    private static void releaseHeldPings() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc != null ? mc.player : null;
        if (player == null || player.connection == null) {
            HELD_PINGS.clear();
            return;
        }
        LavaSpoofState.sendingInternalPacket = true;
        try {
            ClientboundPingPacket ping;
            while ((ping = HELD_PINGS.poll()) != null) {
                player.connection.send(new ServerboundPongPacket(ping.getId()));
            }
        } finally {
            LavaSpoofState.sendingInternalPacket = false;
        }
    }
}
