package org.lavaelytraunfix;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;

public final class BlinkState {
    public static final int MAX_QUEUED_PACKETS = 400;

    public static boolean active = false;
    public static Vec3 startPos = Vec3.ZERO;
    public static final ArrayDeque<ServerboundMovePlayerPacket> QUEUE = new ArrayDeque<>();

    private BlinkState() {}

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
        startPos = player.position();
        active = true;
        ModConfig.blinkEnabled = true;
    }

    public static void enqueue(ServerboundMovePlayerPacket packet) {
        QUEUE.addLast(packet);
    }

    public static void flush(LocalPlayer player) {
        active = false;
        ModConfig.blinkEnabled = false;
        if (player == null || player.connection == null || QUEUE.isEmpty()) {
            QUEUE.clear();
            return;
        }
        LavaSpoofState.sendingInternalPacket = true;
        try {
            while (!QUEUE.isEmpty()) {
                player.connection.send(QUEUE.pollFirst());
            }
        } finally {
            LavaSpoofState.sendingInternalPacket = false;
        }
    }

    public static void abort() {
        active = false;
        ModConfig.blinkEnabled = false;
        QUEUE.clear();
    }
}
