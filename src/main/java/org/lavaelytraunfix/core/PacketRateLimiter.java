package org.lavaelytraunfix.core;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import org.lavaelytraunfix.ModConfig;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * PacketRateLimiter (из Open-Zio / Mio 2.4.4 AntiCheatModule, адаптирован под Minecraft 26.3):
 * Защищает от кика за спам пакетами ("Too many packets") при одновременной работе
 * SpeedMine, CrystalAura, Surround и Blocker.
 * Никогда не блокирует MovePlayer, KeepAlive, AcceptTeleportation и ContainerClose.
 */
public final class PacketRateLimiter {
    private static final Deque<Long> GLOBAL_TIMESTAMPS = new ArrayDeque<>();
    private static final Deque<Long> INTERACT_TIMESTAMPS = new ArrayDeque<>();
    private static final long WINDOW_MS = 1000L;

    private PacketRateLimiter() {}

    public static synchronized void reset() {
        GLOBAL_TIMESTAMPS.clear();
        INTERACT_TIMESTAMPS.clear();
    }

    public static synchronized boolean shouldCancelPacket(Packet<?> packet) {
        if (!ModConfig.packetLimiterEnabled || packet == null) {
            return false;
        }
        if (packet instanceof ServerboundMovePlayerPacket
                || packet instanceof ServerboundKeepAlivePacket
                || packet instanceof ServerboundAcceptTeleportationPacket
                || packet instanceof ServerboundContainerClosePacket) {
            return false;
        }

        long now = System.currentTimeMillis();
        prune(GLOBAL_TIMESTAMPS, now);
        prune(INTERACT_TIMESTAMPS, now);

        int globalLimit = ModConfig.clamp(ModConfig.packetLimiterMaxPerSec, 120, 450);
        int globalImportant = globalLimit + 40;
        int interactLimit = Math.max(40, globalLimit / 3);
        int interactImportant = interactLimit + 15;

        if (packet instanceof ServerboundPunchPacket) {
            return INTERACT_TIMESTAMPS.size() >= interactLimit;
        }

        boolean important = isImportantPacket(packet);
        boolean isGlobal = isGlobalPacket(packet);
        boolean isInteract = isInteractPacket(packet);

        if (isGlobal && GLOBAL_TIMESTAMPS.size() >= (important ? globalImportant : globalLimit)) {
            return true;
        }
        if (isInteract && INTERACT_TIMESTAMPS.size() >= (important ? interactImportant : interactLimit)) {
            return true;
        }

        if (isGlobal) {
            GLOBAL_TIMESTAMPS.addLast(now);
        }
        if (isInteract) {
            INTERACT_TIMESTAMPS.addLast(now);
        }
        return false;
    }

    private static void prune(Deque<Long> q, long now) {
        while (!q.isEmpty() && now - q.peekFirst() > WINDOW_MS) {
            q.pollFirst();
        }
    }

    private static boolean isImportantPacket(Packet<?> packet) {
        if (packet instanceof ServerboundPlayerActionPacket actionPacket) {
            ServerboundPlayerActionPacket.Action act = actionPacket.getAction();
            return act == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                    || act == ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK
                    || act == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK
                    || act == ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND;
        }
        return packet instanceof ServerboundPongPacket;
    }

    private static boolean isInteractPacket(Packet<?> packet) {
        return packet instanceof ServerboundInteractPacket
                || packet instanceof ServerboundAttackPacket
                || packet instanceof ServerboundPlayerActionPacket;
    }

    private static boolean isGlobalPacket(Packet<?> packet) {
        return packet instanceof ServerboundInteractPacket
                || packet instanceof ServerboundAttackPacket
                || packet instanceof ServerboundUseItemPacket
                || packet instanceof ServerboundUseItemOnPacket
                || packet instanceof ServerboundPlayerActionPacket
                || packet instanceof ServerboundPongPacket;
    }
}
