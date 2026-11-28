package org.lavaelytraunfix;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class LavaSpoofState {
    // Количество тиков удержания в воздухе (при очень высоком пинге можно поднять до 4)
    public static final int HOLD_TICKS = 3;

    public enum Phase {
        IDLE,
        // Режим 1: лёгкий взлёт с поверхности воды или лавы
        SURFACE_HOLD,
        FIREWORK_WAIT,
        // Режим 2: скрытая подмена в глубине лавы / под потолком
        GOING_OUT,
        HOLDING,
        POST_START_WAIT,
        RETURNING,
        FINAL_SYNC
    }

    public static Phase phase = Phase.IDLE;
    public static boolean wasJumping = false;

    public static Vec3 startPos = Vec3.ZERO;
    public static Vec3 lastSentPos = Vec3.ZERO;
    public static Vec3 surfaceTakeoffPos = Vec3.ZERO;
    public static List<Vec3> path = Collections.emptyList();
    public static int stepIndex = 0;
    public static int waitTicks = 0;

    private LavaSpoofState() {}

    public static boolean isActive() {
        return phase != Phase.IDLE;
    }

    public static void startSurfaceTakeoff(Vec3 takeoffPos) {
        surfaceTakeoffPos = takeoffPos;
        lastSentPos = takeoffPos;
        waitTicks = HOLD_TICKS;
        phase = Phase.SURFACE_HOLD;
    }

    public static void startDeepSpoof(Vec3 start, List<Vec3> waypoints) {
        startPos = start;
        lastSentPos = start;
        path = waypoints;
        stepIndex = 0;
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

    public static boolean hasUsableElytra(LocalPlayer player) {
        if (!player.isAlive() || player.isSpectator() || player.isPassenger() || player.getAbilities().flying) {
            return false;
        }
        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (!chest.has(DataComponents.GLIDER)) {
            return false;
        }
        return !chest.isDamageableItem() || chest.getDamageValue() < chest.getMaxDamage() - 1;
    }

    public static InteractionHand findFireworkHand(LocalPlayer player) {
        if (player.getMainHandItem().is(Items.FIREWORK_ROCKET)) {
            return InteractionHand.MAIN_HAND;
        }
        if (player.getOffhandItem().is(Items.FIREWORK_ROCKET)) {
            return InteractionHand.OFF_HAND;
        }
        return null;
    }

    /**
     * Ищет точку взлёта прямо над поверхностью воды или лавы (до 2.5 блоков вверх без потолка).
     * Если есть место, поднимает точку ещё на ~1.2 блока выше поверхности для чистого старта.
     */
    public static Vec3 findSurfaceTakeoffPos(LocalPlayer player) {
        Level level = player.level();
        Vec3 start = player.position();
        AABB baseBox = player.getBoundingBox();

        double surfaceDy = -1.0;
        for (double dy = 0.25; dy <= 2.5; dy += 0.25) {
            AABB testBox = baseBox.move(0.0, dy, 0.0);
            if (!level.noCollision(player, testBox)) {
                return null;
            }
            if (!level.containsAnyLiquid(testBox)) {
                surfaceDy = dy;
                break;
            }
        }

        if (surfaceDy < 0.0) {
            return null;
        }

        // Добавляем комфортный запас высоты над водой/лавой, если сверху нет потолка
        double bestDy = surfaceDy;
        for (double extra = 0.25; extra <= 1.25; extra += 0.25) {
            AABB higherBox = baseBox.move(0.0, surfaceDy + extra, 0.0);
            if (level.noCollision(player, higherBox) && !level.containsAnyLiquid(higherBox)) {
                bestDy = surfaceDy + extra;
            } else {
                break;
            }
        }

        return new Vec3(start.x, start.y + bestDy, start.z);
    }

    /**
     * Полный поиск сухого воздуха для глубокой лавы:
     * 1) VClip до 20.5 блоков сквозь потолок/пол
     * 2) 3D-поиск по туннелю в стороны
     * 3) Многошаговый VClip до 60 блоков
     * 4) Аварийный VClip под бедрок / на крышу Незера
     */
    public static List<Vec3> findDeepEscapePath(LocalPlayer player) {
        Level level = player.level();
        Vec3 start = player.position();
        AABB baseBox = player.getBoundingBox();

        int minY = level.getMinY();
        int maxY = level.getMaxY() - 2;
        boolean isNether = level.dimension() == Level.NETHER;
        int safeMaxY = isNether ? Math.min(maxY, 125) : maxY;

        List<Vec3> vclip = findSingleVClip(level, player, start, baseBox, minY, safeMaxY);
        if (vclip != null) {
            return vclip;
        }

        List<Vec3> tunnel = findTunnelPath(level, player, start, baseBox, minY, safeMaxY);
        if (tunnel != null) {
            return tunnel;
        }

        List<Vec3> multiHop = findMultiHopVClip(level, player, start, baseBox, minY, safeMaxY);
        if (multiHop != null) {
            return multiHop;
        }

        return findSingleVClip(level, player, start, baseBox, minY - 3, maxY);
    }

    private static List<Vec3> findSingleVClip(
            Level level, LocalPlayer player, Vec3 start, AABB baseBox, double minAllowedY, double maxAllowedY
    ) {
        for (double dy = 0.5; dy <= 20.5; dy += 0.5) {
            double upY = start.y + dy;
            if (upY <= maxAllowedY && isDryAir(level, player, baseBox.move(0.0, dy, 0.0))) {
                return List.of(new Vec3(start.x, upY, start.z));
            }

            double downY = start.y - dy;
            if (downY >= minAllowedY && isDryAir(level, player, baseBox.move(0.0, -dy, 0.0))) {
                return List.of(new Vec3(start.x, downY, start.z));
            }
        }
        return null;
    }

    private static List<Vec3> findTunnelPath(
            Level level, LocalPlayer player, Vec3 start, AABB baseBox, int minY, int maxY
    ) {
        final int maxXZ = 12;
        final int maxYOff = 6;
        final int maxVisited = 1500;
        final int[][] dirs = {
                {1, 0, 0}, {-1, 0, 0},
                {0, 0, 1}, {0, 0, -1},
                {0, 1, 0}, {0, -1, 0}
        };

        int startKey = pack(0, 0, 0);
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        Map<Integer, Integer> parent = new HashMap<>();
        queue.add(startKey);
        parent.put(startKey, Integer.MIN_VALUE);

        int visited = 0;
        while (!queue.isEmpty() && visited < maxVisited) {
            int curKey = queue.poll();
            visited++;

            int cx = unpackX(curKey);
            int cy = unpackY(curKey);
            int cz = unpackZ(curKey);

            for (int[] d : dirs) {
                int nx = cx + d[0];
                int ny = cy + d[1];
                int nz = cz + d[2];

                if (Math.abs(nx) > maxXZ || Math.abs(nz) > maxXZ || Math.abs(ny) > maxYOff) {
                    continue;
                }
                double targetY = start.y + ny;
                if (targetY < minY || targetY > maxY) {
                    continue;
                }

                int nextKey = pack(nx, ny, nz);
                if (parent.containsKey(nextKey)) {
                    continue;
                }

                AABB midBox = baseBox.move((cx + nx) * 0.5, (cy + ny) * 0.5, (cz + nz) * 0.5);
                AABB nextBox = baseBox.move(nx, ny, nz);
                if (!level.noCollision(player, midBox) || !level.noCollision(player, nextBox)) {
                    continue;
                }

                parent.put(nextKey, curKey);

                if (!level.containsAnyLiquid(nextBox)) {
                    return compressTunnelPath(start, parent, nextKey);
                }

                queue.add(nextKey);
            }
        }
        return null;
    }

    private static List<Vec3> compressTunnelPath(Vec3 start, Map<Integer, Integer> parent, int goalKey) {
        List<int[]> raw = new ArrayList<>();
        int cur = goalKey;
        while (cur != Integer.MIN_VALUE) {
            raw.add(new int[]{unpackX(cur), unpackY(cur), unpackZ(cur)});
            cur = parent.get(cur);
        }
        Collections.reverse(raw);

        List<Vec3> waypoints = new ArrayList<>();
        int idx = 0;
        while (idx < raw.size() - 1) {
            int dx = raw.get(idx + 1)[0] - raw.get(idx)[0];
            int dy = raw.get(idx + 1)[1] - raw.get(idx)[1];
            int dz = raw.get(idx + 1)[2] - raw.get(idx)[2];

            int end = idx + 1;
            while (end + 1 < raw.size() && (end + 1 - idx) <= 8) {
                int ndx = raw.get(end + 1)[0] - raw.get(end)[0];
                int ndy = raw.get(end + 1)[1] - raw.get(end)[1];
                int ndz = raw.get(end + 1)[2] - raw.get(end)[2];
                if (ndx == dx && ndy == dy && ndz == dz) {
                    end++;
                } else {
                    break;
                }
            }

            int[] p = raw.get(end);
            waypoints.add(new Vec3(start.x + p[0], start.y + p[1], start.z + p[2]));
            idx = end;
        }
        return waypoints;
    }

    private static List<Vec3> findMultiHopVClip(
            Level level, LocalPlayer player, Vec3 start, AABB baseBox, int minY, int maxY
    ) {
        final int range = 60;
        final int maxStep = 18;
        boolean[] visited = new boolean[range * 2 + 1];
        int[] parent = new int[range * 2 + 1];

        ArrayDeque<Integer> queue = new ArrayDeque<>();
        visited[range] = true;
        parent[range] = Integer.MIN_VALUE;
        queue.add(0);

        while (!queue.isEmpty()) {
            int cur = queue.poll();

            for (int step = 1; step <= maxStep; step++) {
                for (int dir = 1; dir >= -1; dir -= 2) {
                    int next = cur + step * dir;
                    if (next < -range || next > range || visited[next + range]) {
                        continue;
                    }

                    double targetY = start.y + next;
                    if (targetY < minY || targetY > maxY) {
                        continue;
                    }

                    AABB box = baseBox.move(0.0, next, 0.0);
                    if (!level.noCollision(player, box)) {
                        continue;
                    }

                    visited[next + range] = true;
                    parent[next + range] = cur;

                    if (!level.containsAnyLiquid(box)) {
                        List<Vec3> result = new ArrayList<>();
                        int node = next;
                        while (node != 0) {
                            result.add(new Vec3(start.x, start.y + node, start.z));
                            node = parent[node + range];
                        }
                        Collections.reverse(result);
                        return result;
                    }

                    queue.add(next);
                }
            }
        }
        return null;
    }

    private static boolean isDryAir(Level level, LocalPlayer player, AABB box) {
        return level.noCollision(player, box) && !level.containsAnyLiquid(box);
    }

    private static int pack(int x, int y, int z) {
        return ((x + 16) & 0x3F) | (((y + 16) & 0x3F) << 6) | (((z + 16) & 0x3F) << 12);
    }

    private static int unpackX(int key) {
        return (key & 0x3F) - 16;
    }

    private static int unpackY(int key) {
        return ((key >> 6) & 0x3F) - 16;
    }

    private static int unpackZ(int key) {
        return ((key >> 12) & 0x3F) - 16;
    }
}
