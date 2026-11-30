package org.lavaelytraunfix;

import net.minecraft.world.entity.player.Input;

/**
 * SnapTap (SOCD — Simultaneous Opposite Cardinal Directions, из LiquidBounce):
 * При одновременном нажатии A+D или W+S приоритет отдаётся клавише, нажатой последней.
 * Даёт мгновенную смену направления стрейфа в PvP и на 100% легитен для любого античита.
 */
public final class SnapTap {
    private static boolean prevLeft = false;
    private static boolean prevRight = false;
    private static long lastLeftNs = 0L;
    private static long lastRightNs = 0L;

    private static boolean prevForward = false;
    private static boolean prevBackward = false;
    private static long lastForwardNs = 0L;
    private static long lastBackwardNs = 0L;

    private SnapTap() {}

    public static void reset() {
        prevLeft = false;
        prevRight = false;
        prevForward = false;
        prevBackward = false;
        lastLeftNs = 0L;
        lastRightNs = 0L;
        lastForwardNs = 0L;
        lastBackwardNs = 0L;
    }

    public static Input apply(Input original) {
        if (original == null) {
            return null;
        }
        long now = System.nanoTime();
        boolean left = original.left();
        boolean right = original.right();
        boolean forward = original.forward();
        boolean backward = original.backward();

        if (left && !prevLeft) lastLeftNs = now;
        if (right && !prevRight) lastRightNs = now;
        if (forward && !prevForward) lastForwardNs = now;
        if (backward && !prevBackward) lastBackwardNs = now;

        prevLeft = left;
        prevRight = right;
        prevForward = forward;
        prevBackward = backward;

        if (!ModConfig.snapTapEnabled) {
            return original;
        }

        boolean outLeft = left;
        boolean outRight = right;
        if (left && right) {
            boolean rightLast = lastRightNs >= lastLeftNs;
            outLeft = !rightLast;
            outRight = rightLast;
        }

        boolean outForward = forward;
        boolean outBackward = backward;
        if (forward && backward) {
            boolean forwardLast = lastForwardNs >= lastBackwardNs;
            outForward = forwardLast;
            outBackward = !forwardLast;
        }

        if (outLeft == left && outRight == right && outForward == forward && outBackward == backward) {
            return original;
        }
        return new Input(
                outForward, outBackward, outLeft, outRight,
                original.jump(), original.shift(), original.sprint()
        );
    }
}
