package org.lavaelytraunfix.core;

import org.lavaelytraunfix.GrimModules;

public final class SetbackTracker {
    private static volatile long lastSetbackMs = 0L;
    private static volatile int recentSetbackCount = 0;

    private SetbackTracker() {}

    public static void onSetback() {
        long now = System.currentTimeMillis();
        if (now - lastSetbackMs < 1500L) {
            recentSetbackCount++;
        } else {
            recentSetbackCount = 1;
        }
        lastSetbackMs = now;
        GrimModules.grimVelocityFreezeTicks = 0;
    }

    public static void reset() {
        lastSetbackMs = 0L;
        recentSetbackCount = 0;
    }

    public static boolean hasPassed(long ms) {
        if (lastSetbackMs == 0L) {
            return true;
        }
        return (System.currentTimeMillis() - lastSetbackMs) >= ms;
    }

    public static long timeSinceMs() {
        if (lastSetbackMs == 0L) {
            return Long.MAX_VALUE;
        }
        return Math.max(0L, System.currentTimeMillis() - lastSetbackMs);
    }

    public static int getRecentCount() {
        if (System.currentTimeMillis() - lastSetbackMs > 3000L) {
            return 0;
        }
        return recentSetbackCount;
    }
}
