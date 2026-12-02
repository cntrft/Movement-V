package org.lavaelytraunfix.core;

import java.util.ArrayDeque;

/**
 * GrimAC 2.3.75 Pre-Send исполнитель отложенных боевых и блоковых действий:
 * - Выполняется в LocalPlayerMixin.sendPosition() HEAD (строго ДО отправки EntityAction и MovePlayerPacket),
 *   когда RotationManager уже рассчитал финальный угол текущего тика.
 * - Обеспечивает 100% ванильный порядок пакетов: [Slot/Action] -> [MovePlayer(newYaw, newPitch)] -> [CLIENT_TICK_END],
 *   полностью исключая флаги GrimAC Post, PacketOrderO и PacketOrderF.
 * - Ведёт учёт действий за тик для защиты от MultiActionsF, MultiPlace, MultiBreak и PacketOrderJ при MoveFix.
 */
public final class PostRotationExecutor {
    private static final ArrayDeque<Runnable> PRIORITY_TASKS = new ArrayDeque<>();
    private static final ArrayDeque<Runnable> POST_MOVE_TASKS = new ArrayDeque<>();

    private static boolean entityActionThisTick = false;
    private static boolean blockActionThisTick = false;

    private PostRotationExecutor() {}

    public static void reset() {
        PRIORITY_TASKS.clear();
        POST_MOVE_TASKS.clear();
        entityActionThisTick = false;
        blockActionThisTick = false;
    }

    public static void beginTick() {
        PRIORITY_TASKS.clear();
        POST_MOVE_TASKS.clear();
        entityActionThisTick = false;
        blockActionThisTick = false;
    }

    public static void markEntityAction() {
        entityActionThisTick = true;
    }

    public static void markBlockAction() {
        blockActionThisTick = true;
    }

    public static boolean hasEntityActionThisTick() {
        return entityActionThisTick;
    }

    public static boolean hasBlockActionThisTick() {
        return blockActionThisTick;
    }

    public static void schedulePriority(Runnable task) {
        if (task != null && PRIORITY_TASKS.size() < 16) {
            PRIORITY_TASKS.addLast(task);
        }
    }

    public static void schedule(Runnable task) {
        if (task != null && POST_MOVE_TASKS.size() < 16) {
            POST_MOVE_TASKS.addLast(task);
        }
    }

    /**
     * Вызывается из LocalPlayerMixin.handlePacketEngine() (sendPosition HEAD) ДО отправки пакета движения.
     */
    public static void onPreSendPosition() {
        while (!PRIORITY_TASKS.isEmpty()) {
            Runnable prio = PRIORITY_TASKS.pollFirst();
            if (prio != null) {
                try {
                    prio.run();
                } catch (Throwable ignored) {
                }
            }
        }
        while (!POST_MOVE_TASKS.isEmpty()) {
            Runnable r = POST_MOVE_TASKS.pollFirst();
            if (r != null) {
                try {
                    r.run();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
