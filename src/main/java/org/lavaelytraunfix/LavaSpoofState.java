package org.lavaelytraunfix;

public final class LavaSpoofState {
    public static int spoofTicks = 0;
    public static double spoofX;
    public static double spoofY;
    public static double spoofZ;

    private LavaSpoofState() {}

    public static boolean isActive() {
        return spoofTicks > 0;
    }

    public static void start(double x, double y, double z, int ticks) {
        spoofX = x;
        spoofY = y;
        spoofZ = z;
        spoofTicks = ticks;
    }

    public static void reset() {
        spoofTicks = 0;
    }
}
