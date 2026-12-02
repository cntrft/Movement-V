package org.lavaelytraunfix.core;

import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.util.Mth;

/**
 * Точный измеритель TPS сервера (схема CheatUtils 26.3 TpsCounterController).
 * Работает по скользящему окну из 20 пакетов ClientboundSetTimePacket.gameTime().
 */
public final class TickManager {
    private static final int WINDOW_SIZE = 20;
    private static final long[] LOCAL_NS = new long[WINDOW_SIZE];
    private static final long[] GAME_TICKS = new long[WINDOW_SIZE];
    private static int sampleCount = 0;
    private static long lastTimePacketMs = 0L;

    private TickManager() {}

    public static synchronized void reset() {
        sampleCount = 0;
        lastTimePacketMs = 0L;
    }

    public static synchronized void onTimePacket(ClientboundSetTimePacket packet) {
        if (packet == null) return;
        long nowNs = System.nanoTime();
        long gTicks = packet.gameTime();
        if (sampleCount > 0) {
            long prevTicks = GAME_TICKS[(sampleCount - 1) % WINDOW_SIZE];
            // Сброс окна при смене мира или скачке времени назад
            if (gTicks <= prevTicks || gTicks - prevTicks > 1200L) {
                sampleCount = 0;
            }
        }
        LOCAL_NS[sampleCount % WINDOW_SIZE] = nowNs;
        GAME_TICKS[sampleCount % WINDOW_SIZE] = gTicks;
        sampleCount++;
        lastTimePacketMs = System.currentTimeMillis();
    }

    public static synchronized boolean hasData() {
        return sampleCount >= 2;
    }

    public static synchronized float getTps() {
        if (sampleCount < 2) {
            return 20.0F;
        }
        int from = sampleCount < WINDOW_SIZE ? 0 : (sampleCount % WINDOW_SIZE);
        int to = sampleCount < WINDOW_SIZE ? (sampleCount - 1) : ((sampleCount - 1) % WINDOW_SIZE);
        long dtNs = LOCAL_NS[to] - LOCAL_NS[from];
        long dTicks = GAME_TICKS[to] - GAME_TICKS[from];
        if (dtNs <= 0L || dTicks <= 0L) {
            return 20.0F;
        }
        long silenceMs = getTimeSinceLastTickPacketMs();
        if (silenceMs > 1500L) {
            dtNs += (silenceMs - 1000L) * 1_000_000L;
        }
        double tps = dTicks / (dtNs / 1_000_000_000.0);
        return (float) Mth.clamp(tps, 0.0, 20.0);
    }

    public static float getTickFactor() {
        return Mth.clamp(getTps() / 20.0F, 0.1F, 1.0F);
    }

    public static long getTimeSinceLastTickPacketMs() {
        if (lastTimePacketMs == 0L) return 0L;
        return Math.max(0L, System.currentTimeMillis() - lastTimePacketMs);
    }
}
