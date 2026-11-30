package org.lavaelytraunfix;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.lavaelytraunfix.core.IncomingPacketQueue;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;

/**
 * Backtrack (из LiquidBounce Nextgen):
 * Кратковременно задерживает входящие пакеты позиции цели в бою (по умолчанию 120 мс),
 * повышая стабильность ударов и комбо под GrimAC.
 * Автоматически сбрасывает очередь при setback, выходе цели из дистанции или низком ХП.
 */
public final class Backtrack {
    private static volatile Entity trackedTarget = null;
    private static volatile long lastAttackMs = 0L;
    private static volatile boolean activeDelaying = false;

    private Backtrack() {}

    public static void reset(boolean handlePackets) {
        activeDelaying = false;
        trackedTarget = null;
        lastAttackMs = 0L;
        if (handlePackets) {
            IncomingPacketQueue.flushAllOnMainThread();
        } else {
            IncomingPacketQueue.clearWithoutHandling();
        }
    }

    public static void onAttack(Entity target) {
        if (!ModConfig.backtrackEnabled || !(target instanceof LivingEntity) || !target.isAlive()) {
            return;
        }
        if (target instanceof Player p && ModConfig.friendProtectEnabled && ModConfig.isFriend(p.getScoreboardName())) {
            return;
        }
        lastAttackMs = System.currentTimeMillis();
        if (trackedTarget != target) {
            IncomingPacketQueue.flushAllOnMainThread();
            trackedTarget = target;
        }
    }

    public static void tick(LocalPlayer player) {
        if (!ModConfig.backtrackEnabled || player == null || !player.isAlive() || player.level() == null) {
            if (activeDelaying || !IncomingPacketQueue.isEmpty()) {
                reset(player != null);
            }
            return;
        }

        // Уступаем входящую очередь Velocity Grim-2.3.71, чтобы модули не мешали друг другу
        if (GrimModules.isVelocity2371OwningQueue()) {
            activeDelaying = false;
            return;
        }

        double maxRange = ModConfig.clamp(ModConfig.backtrackRangeTenths, 20, 60) / 10.0;

        if (!ModConfig.backtrackAttackOnly) {
            // Режим по дистанции: ищем ближайшего врага-игрока в радиусе
            Entity nearest = findNearestEnemy(player, maxRange);
            if (nearest != trackedTarget) {
                IncomingPacketQueue.flushAllOnMainThread();
                trackedTarget = nearest;
            }
        }

        boolean shouldHold = evaluateShouldHold(player, maxRange);
        activeDelaying = shouldHold;

        if (shouldHold) {
            long delayMs = ModConfig.clamp(ModConfig.backtrackDelayMs, 20, 350);
            IncomingPacketQueue.flushOlderThan(System.currentTimeMillis() - delayMs);
        } else if (!IncomingPacketQueue.isEmpty()) {
            IncomingPacketQueue.flushAllOnMainThread();
            trackedTarget = null;
        }
    }

    private static boolean evaluateShouldHold(LocalPlayer player, double maxRange) {
        Entity target = trackedTarget;
        if (target == null || !target.isAlive() || target.isRemoved()) {
            return false;
        }
        if (!SetbackTracker.hasPassed(250L)) {
            return false;
        }
        if (ModConfig.backtrackAttackOnly && (System.currentTimeMillis() - lastAttackMs) > 1200L) {
            return false;
        }
        double dist = player.getEyePosition().distanceTo(
                RotationManager.clampPointToBox(player.getEyePosition(), target.getBoundingBox())
        );
        return dist >= 0.8 && dist <= maxRange + 0.5;
    }

    private static Entity findNearestEnemy(LocalPlayer player, double maxRange) {
        double bestSq = maxRange * maxRange;
        Entity best = null;
        AABB search = player.getBoundingBox().inflate(maxRange + 1.0);
        for (Entity e : player.level().getEntities(player, search, ent -> ent instanceof Player && ent.isAlive() && !ent.isSpectator())) {
            Player p = (Player) e;
            if (p.isCreative()) continue;
            if (ModConfig.friendProtectEnabled && ModConfig.isFriend(p.getScoreboardName())) continue;
            double dSq = player.distanceToSqr(p);
            if (dSq < bestSq) {
                bestSq = dSq;
                best = p;
            }
        }
        return best;
    }

    /**
     * Вызывается из ConnectionMixin (может быть Netty-поток!).
     * Возвращает true, если пакет поставлен в очередь и не должен обрабатываться прямо сейчас.
     */
    public static boolean onIncomingPacket(Packet<?> packet) {
        if (!ModConfig.backtrackEnabled || GrimModules.isVelocity2371OwningQueue()) {
            return false;
        }

        // Критические пакеты — мгновенный сброс очереди и пропуск без задержки
        if (packet instanceof ClientboundPlayerPositionPacket
                || packet instanceof ClientboundDisconnectPacket
                || packet instanceof ClientboundRespawnPacket
                || packet instanceof ClientboundLoginPacket) {
            activeDelaying = false;
            trackedTarget = null;
            IncomingPacketQueue.flushAllOnMainThread();
            return false;
        }

        if (packet instanceof ClientboundSetHealthPacket hp && hp.getHealth() <= 0.0F) {
            activeDelaying = false;
            trackedTarget = null;
            IncomingPacketQueue.flushAllOnMainThread();
            return false;
        }

        // KeepAlive, чат и звуки своего урона пропускаем сразу
        if (packet instanceof ClientboundKeepAlivePacket || packet instanceof ClientboundSystemChatPacket) {
            return false;
        }
        if (packet instanceof ClientboundSoundPacket snd) {
            try {
                if (snd.getSound().value() == SoundEvents.PLAYER_HURT) {
                    return false;
                }
            } catch (Throwable ignored) {
            }
        }

        if (!activeDelaying && IncomingPacketQueue.isEmpty()) {
            return false;
        }

        return IncomingPacketQueue.enqueue(packet);
    }

    public static boolean isLagging() {
        return ModConfig.backtrackEnabled && !IncomingPacketQueue.isEmpty();
    }
}
