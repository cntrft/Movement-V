package org.lavaelytraunfix;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;

public final class BlinkState {
    public static final int MAX_QUEUED_PACKETS = 400;
    private static final int MAX_FLUSH_PER_TICK = 20;

    public static boolean active = false;
    private static boolean flushing = false;
    public static Vec3 startPos = Vec3.ZERO;
    public static final ArrayDeque<ServerboundMovePlayerPacket> QUEUE = new ArrayDeque<>();

    private BlinkState() {}

    public static boolean isFlushing() {
        return flushing && !QUEUE.isEmpty();
    }

    public static void toggle(LocalPlayer player) {
        if (player == null) {
            return;
        }
        if (active) {
            flush(player);
            ChatCommands.sendChat("§b[VVVariousTweaks] §fБлинк: §7ВЫКЛ");
        } else {
            if (ModConfig.antiMovedWronglyEnabled) {
                ChatCommands.sendChat("§b[VVVariousTweaks] §cБлинк заблокирован режимом «Без moved wrongly».");
                return;
            }
            start(player);
            ChatCommands.sendChat("§b[VVVariousTweaks] §fБлинк: §aВКЛ");
        }
    }

    public static void start(LocalPlayer player) {
        if (player == null || ModConfig.antiMovedWronglyEnabled) {
            return;
        }
        QUEUE.clear();
        flushing = false;
        startPos = player.position();
        active = true;
        ModConfig.blinkEnabled = true;
    }

    public static void enqueue(ServerboundMovePlayerPacket packet) {
        if (packet != null && QUEUE.size() < MAX_QUEUED_PACKETS + 60) {
            QUEUE.addLast(packet);
        }
    }

    public static void flush(LocalPlayer player) {
        active = false;
        ModConfig.blinkEnabled = false;
        if (player == null || player.connection == null || QUEUE.isEmpty()) {
            flushing = false;
            QUEUE.clear();
            return;
        }
        flushing = true;
        tickFlush(player);
    }

    public static void tickFlush(LocalPlayer player) {
        if (!flushing) {
            return;
        }
        if (player == null || player.connection == null || QUEUE.isEmpty()) {
            flushing = false;
            QUEUE.clear();
            return;
        }
        int sent = 0;
        LavaSpoofState.sendingInternalPacket = true;
        try {
            while (!QUEUE.isEmpty() && sent < MAX_FLUSH_PER_TICK) {
                player.connection.send(QUEUE.pollFirst());
                sent++;
            }
        } finally {
            LavaSpoofState.sendingInternalPacket = false;
        }
        if (QUEUE.isEmpty()) {
            flushing = false;
        }
    }

    public static void abort() {
        active = false;
        flushing = false;
        ModConfig.blinkEnabled = false;
        QUEUE.clear();
    }
}
