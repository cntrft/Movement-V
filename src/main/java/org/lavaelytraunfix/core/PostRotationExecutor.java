package org.lavaelytraunfix.core;

import java.util.ArrayDeque;

/**
 * Выполняет отложенные боевые/блоковые действия сразу ПОСЛЕ отправки пакета ротации
 * в LocalPlayer.sendPosition() (TAIL) в том же самом тике — убирает задержку в 1 тик
 * на KillAura и CrystalAura при сохранении 100% синхронизации с GrimAC.
 */
public final class PostRotationExecutor {
    private static Runnable priorityTask = null;
    private static final ArrayDeque<Runnable> POST_MOVE_TASKS = new ArrayDeque<>();

    private PostRotationExecutor() {}

    public static void reset() {
        priorityTask = null;
        POST_MOVE_TASKS.clear();
    }

    public static void schedulePriority(Runnable task) {
        if (task != null) {
            priorityTask = task;
        }
    }

    public static void schedule(Runnable task) {
        if (task != null && POST_MOVE_TASKS.size() < 16) {
            POST_MOVE_TASKS.addLast(task);
        }
    }

    /**
     * Вызывается из LocalPlayerMixin.afterSendPosition() сразу после RotationManager.onSentRotation().
     */
    public static void onPostSendPosition() {
        Runnable prio = priorityTask;
        priorityTask = null;
        if (prio != null) {
            try {
                prio.run();
            } catch (Throwable ignored) {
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
