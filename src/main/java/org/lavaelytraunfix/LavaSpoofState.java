package org.lavaelytraunfix;

import net.minecraft.world.phys.Vec3;

import java.util.Collections;
import java.util.List;

public final class LavaSpoofState {
    public enum Phase {
        IDLE,
        GOING_OUT,
        HOLDING,
        RETURNING
    }

    public static Phase phase = Phase.IDLE;
    public static Vec3 startPos = Vec3.ZERO;
    public static Vec3 lastSentPos = Vec3.ZERO;
    public static List<Vec3> path = Collections.emptyList();
    public static int stepIndex = 0;
    public static int waitTicks = 0;

    private LavaSpoofState() {}

    public static boolean isActive() {
        return phase != Phase.IDLE;
    }

    public static void start(Vec3 start, List<Vec3> waypoints) {
        startPos = start;
        lastSentPos = start;
        path = waypoints;
        stepIndex = 0;
        // Если нужен 5-пакетный рывок (>18 блоков), ждём 1 тик для чистого счётчика пакетов на сервере
        double firstDist = start.distanceTo(waypoints.get(0));
        waitTicks = firstDist > 18.0 ? 1 : 0;
        phase = Phase.GOING_OUT;
    }

    public static void reset() {
        phase = Phase.IDLE;
        path = Collections.emptyList();
        stepIndex = 0;
        waitTicks = 0;
    }
}
