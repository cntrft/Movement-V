package org.lavaelytraunfix.core;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Потокобезопасная очередь входящих пакетов для Backtrack и Velocity Grim-2.3.71.
 * Пакеты перехватываются в ConnectionMixin.genericsFtw и воспроизводятся строго на главном потоке.
 */
public final class IncomingPacketQueue {
    private static final int MAX_QUEUED = 600;
    private static final ConcurrentLinkedQueue<QueuedPacket> QUEUE = new ConcurrentLinkedQueue<>();
    public static volatile boolean replaying = false;

    private IncomingPacketQueue() {}

    public static boolean enqueue(Packet<?> packet) {
        if (packet == null) return false;
        if (QUEUE.size() >= MAX_QUEUED) {
            flushAllOnMainThread();
            return false;
        }
        QUEUE.add(new QueuedPacket(packet, System.currentTimeMillis()));
        return true;
    }

    public static boolean isEmpty() {
        return QUEUE.isEmpty();
    }

    public static int size() {
        return QUEUE.size();
    }

    public static void clearWithoutHandling() {
        QUEUE.clear();
    }

    /**
     * Безопасно сбрасывает всю очередь на главном потоке игры (можно вызывать и из Netty-потока).
     */
    public static void flushAllOnMainThread() {
        if (QUEUE.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            QUEUE.clear();
            return;
        }
        if (mc.isSameThread()) {
            flushAllNow(mc);
        } else {
            mc.execute(() -> flushAllNow(mc));
        }
    }

    /**
     * Вызывается на главном потоке: воспроизводит все пакеты старше cutoffMs.
     */
    public static void flushOlderThan(long cutoffMs) {
        if (QUEUE.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || !mc.isSameThread()) return;
        ClientPacketListener conn = mc.getConnection();
        if (conn == null) {
            QUEUE.clear();
            return;
        }

        List<Packet<?>> ready = new ArrayList<>();
        while (true) {
            QueuedPacket head = QUEUE.peek();
            if (head == null || head.timestampMs > cutoffMs) {
                break;
            }
            QueuedPacket polled = QUEUE.poll();
            if (polled != null) {
                ready.add(polled.packet);
            }
        }
        replayList(conn, ready);
    }

    private static void flushAllNow(Minecraft mc) {
        ClientPacketListener conn = mc.getConnection();
        if (conn == null) {
            QUEUE.clear();
            return;
        }
        List<Packet<?>> all = new ArrayList<>();
        QueuedPacket qp;
        while ((qp = QUEUE.poll()) != null) {
            all.add(qp.packet);
        }
        replayList(conn, all);
    }

    @SuppressWarnings("unchecked")
    private static void replayList(ClientPacketListener conn, List<Packet<?>> packets) {
        if (packets.isEmpty()) return;
        replaying = true;
        try {
            for (Packet<?> pkt : packets) {
                try {
                    ((Packet<ClientGamePacketListener>) pkt).handle(conn);
                } catch (Throwable ignored) {
                }
            }
        } finally {
            replaying = false;
        }
    }

    private record QueuedPacket(Packet<?> packet, long timestampMs) {}
}
