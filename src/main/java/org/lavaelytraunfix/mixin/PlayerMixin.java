package org.lavaelytraunfix.mixin;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.LavaSpoofState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Mixin(Player.class)
public abstract class PlayerMixin {

    @Shadow
    protected abstract boolean canGlide();

    @Inject(
            method = "tryToStartFallFlying",
            at = @At("HEAD"),
            cancellable = true
    )
    private void lavaElytraPacketSpoof(CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof LocalPlayer player)) {
            return;
        }

        if (player.isInLava() && !player.isFallFlying() && this.canGlide()) {
            if (!LavaSpoofState.isActive()) {
                List<Vec3> path = findBestEscapePath(player);
                if (path != null && !path.isEmpty()) {
                    LavaSpoofState.start(player.position(), path);
                }
            }

            // Пакеты отправит LocalPlayerMixin в этом же тике
            cir.setReturnValue(false);
        }
    }

    @Unique
    private static List<Vec3> findBestEscapePath(LocalPlayer player) {
        Level level = player.level();
        Vec3 start = player.position();
        AABB baseBox = player.getBoundingBox();

        int minY = level.getMinY();
        int maxY = level.getMaxY() - 2;
        boolean isNether = level.dimension() == Level.NETHER;
        // Сначала избегаем крыши Незера (Y>=128) и зоны под бедроком на случай серверных плагинов
        int safeMaxY = isNether ? Math.min(maxY, 125) : maxY;

        // 1. Одиночный VClip вверх или вниз до 20.5 блоков (пробивает сплошной потолок и пол)
        List<Vec3> vclip = findSingleVClip(level, player, start, baseBox, minY, safeMaxY);
        if (vclip != null) {
            return vclip;
        }

        // 2. Поиск сухого воздуха по сторонам через открытую лаву / туннель (до 12 блоков)
        List<Vec3> tunnel = findTunnelPath(level, player, start, baseBox, minY, safeMaxY);
        if (tunnel != null) {
            return tunnel;
        }

        // 3. Многошаговый VClip до 60 блоков вверх или вниз через промежуточные полости / глубокую лаву
        List<Vec3> multiHop = findMultiHopVClip(level, player, start, baseBox, minY, safeMaxY);
        if (multiHop != null) {
            return multiHop;
        }

        // 4. Аварийный VClip под бедрок (minY - 3) или на крышу Незера (до 20.5 блоков)
        return findSingleVClip(level, player, start, baseBox, minY - 3, maxY);
    }

    @Unique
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

    @Unique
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

    @Unique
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

    @Unique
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

    @Unique
    private static boolean isDryAir(Level level, LocalPlayer player, AABB box) {
        return level.noCollision(player, box) && !level.containsAnyLiquid(box);
    }

    @Unique
    private static int pack(int x, int y, int z) {
        return ((x + 16) & 0x3F) | (((y + 16) & 0x3F) << 6) | (((z + 16) & 0x3F) << 12);
    }

    @Unique
    private static int unpackX(int key) {
        return (key & 0x3F) - 16;
    }

    @Unique
    private static int unpackY(int key) {
        return ((key >> 6) & 0x3F) - 16;
    }

    @Unique
    private static int unpackZ(int key) {
        return ((key >> 12) & 0x3F) - 16;
    }
}
