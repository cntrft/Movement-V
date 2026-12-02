package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;

import java.util.HashSet;
import java.util.Set;

/**
 * AutoMine (из Open-Zio / Mio 2.4.4):
 * Автоматически выбирает и передаёт лучшие цели в SpeedMine (PacketMine):
 * 1. Anti-Crawl — ломает блок над головой, если игрок застрял в позе ползания.
 * 2. AntiRegear — ломает вражеские шалкеры и энд-сундуки рядом с врагом.
 * 3. Burrow — выкапывает блок в ногах врага.
 * 4. Auto-City — выкапывает обсидиан surround врага (с проверкой AvoidSelf и поддержкой DoubleBreak).
 */
public final class AutoMine {
    private static int scanCooldown = 0;

    private AutoMine() {}

    public static void reset() {
        scanCooldown = 0;
    }

    public static void toggle() {
        ModConfig.autoMineEnabled = !ModConfig.autoMineEnabled;
        if (ModConfig.autoMineEnabled) {
            if (!ModConfig.speedMineEnabled || ModConfig.speedMineMode != 0) {
                ModConfig.speedMineEnabled = true;
                ModConfig.speedMineMode = 0;
            }
        } else {
            reset();
        }
        ModConfig.save();
        ChatCommands.sendChat("§b[VVVariousTweaks] §fAutoMine: " + (ModConfig.autoMineEnabled ? "§aВКЛ" : "§7ВЫКЛ"));
    }

    public static void tick(LocalPlayer player) {
        if (scanCooldown > 0) scanCooldown--;

        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.autoMineEnabled
                || player == null
                || mc.level == null
                || !player.isAlive()
                || player.isCreative()
                || player.isSpectator()
                || LavaSpoofState.isActive()
                || BedrockBreaker.isActive()) {
            return;
        }
        if (!SetbackTracker.hasPassed(220L) || scanCooldown > 0) {
            return;
        }

        // AutoMine работает в связке с пакетным SpeedMine
        if (!SpeedMine.isPacketMode()) {
            return;
        }

        boolean primaryBusy = SpeedMine.getPrimaryPos() != null;
        boolean canQueueDouble = ModConfig.speedMineDoubleBreak && SpeedMine.getSecondaryPos() == null;
        if (primaryBusy && !canQueueDouble) {
            return;
        }

        Level level = mc.level;
        double range = ModConfig.clamp(ModConfig.autoMineRangeTenths, 30, 60) / 10.0;
        double rangeSq = range * range;
        Vec3 eye = player.getEyePosition();

        // 1. Anti-Crawl: если над головой твёрдый блок и игрок в позе ползания
        if (ModConfig.autoMineAntiCrawl && !primaryBusy && player.isVisuallyCrawling()) {
            BlockPos aboveHead = player.blockPosition().above();
            if (isMineableBlock(level, aboveHead, eye, rangeSq)) {
                if (SpeedMine.startMining(player, aboveHead, Direction.DOWN, true)) {
                    scanCooldown = 3;
                    return;
                }
            }
        }

        // 2. AntiRegear: вражеские шалкеры и энд-сундуки поблизости
        if (ModConfig.autoMineAntiRegear && !primaryBusy) {
            BlockPos regear = findEnemyRegearBlock(player, level, eye, rangeSq);
            if (regear != null && !SpeedMine.isMining(regear)) {
                if (SpeedMine.startMining(player, regear, pickBestFace(player, eye, regear), true)) {
                    scanCooldown = 3;
                    return;
                }
            }
        }

        // 3. Поиск ближайшего врага для Burrow / Auto-City
        Player enemy = findNearestEnemy(player, range + 3.0);
        if (enemy == null) {
            return;
        }

        Set<BlockPos> selfProtected = ModConfig.autoMineAvoidSelf ? collectSelfSurround(player) : Set.of();
        BlockPos enemyFeet = enemy.blockPosition();

        // 3a. Burrow блок в ногах врага
        if (isBreakableCombatBlock(level, enemyFeet)
                && eye.distanceToSqr(Vec3.atCenterOf(enemyFeet)) <= rangeSq
                && !selfProtected.contains(enemyFeet)
                && !SpeedMine.isMining(enemyFeet)) {
            if (SpeedMine.startMining(player, enemyFeet, pickBestFace(player, eye, enemyFeet), true)) {
                scanCooldown = 4;
                return;
            }
        }

        // 3b. Auto-City: выбираем лучший блок surround врага (приоритет: где можно сразу поставить кристалл)
        BlockPos bestCity = null;
        double bestScore = -1000.0;

        Direction[] cardinals = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        for (Direction dir : cardinals) {
            BlockPos wall = enemyFeet.relative(dir);
            if (!isBreakableCombatBlock(level, wall)) continue;
            if (selfProtected.contains(wall)) continue;
            if (SpeedMine.isMining(wall)) continue;

            double distSq = eye.distanceToSqr(Vec3.atCenterOf(wall));
            if (distSq > rangeSq) continue;

            double score = 10.0 - Math.sqrt(distSq);
            // Бонус, если под блоком обсидиан/бедрок (можно сразу ставить кристалл после слома)
            BlockState below = level.getBlockState(wall.below());
            if (below.is(Blocks.OBSIDIAN) || below.is(Blocks.BEDROCK)) {
                score += 6.0;
            }
            // Бонус, если снаружи уже стоит обсидиан/бедрок и воздух над ним
            BlockPos outer = wall.relative(dir);
            BlockState outerBelow = level.getBlockState(outer.below());
            if (level.getBlockState(outer).isAir()
                    && (outerBelow.is(Blocks.OBSIDIAN) || outerBelow.is(Blocks.BEDROCK))) {
                score += 4.0;
            }
            // Предпочитаем не энд-сундук, если рядом есть обсидиан (или наоборот, энд-сундук ломается быстрее)
            if (level.getBlockState(wall).getBlock() instanceof EnderChestBlock) {
                score += 2.0;
            }

            if (score > bestScore) {
                bestScore = score;
                bestCity = wall;
            }
        }

        if (bestCity != null) {
            if (SpeedMine.startMining(player, bestCity, pickBestFace(player, eye, bestCity), true)) {
                scanCooldown = 4;
            }
        }
    }

    private static BlockPos findEnemyRegearBlock(LocalPlayer player, Level level, Vec3 eye, double rangeSq) {
        BlockPos origin = player.blockPosition();
        int r = (int) Math.ceil(Math.sqrt(rangeSq));
        BlockPos best = null;
        double bestDistSq = rangeSq;

        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -2; dy <= 3; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos bp = origin.offset(dx, dy, dz);
                    BlockState st = level.getBlockState(bp);
                    if (!(st.getBlock() instanceof ShulkerBoxBlock) && !(st.getBlock() instanceof EnderChestBlock)) continue;
                    double dSq = eye.distanceToSqr(Vec3.atCenterOf(bp));
                    if (dSq < bestDistSq) {
                        // Проверяем, что рядом с шалкером действительно есть враг (чтобы не ломать свои на базе)
                        if (hasEnemyNear(player, bp, 6.0)) {
                            bestDistSq = dSq;
                            best = bp;
                        }
                    }
                }
            }
        }
        return best;
    }

    private static boolean hasEnemyNear(LocalPlayer self, BlockPos pos, double rad) {
        double rSq = rad * rad;
        Vec3 c = Vec3.atCenterOf(pos);
        for (Player p : self.level().players()) {
            if (p == self || !p.isAlive() || p.isSpectator() || p.isCreative()) continue;
            if (ModConfig.friendProtectEnabled && ModConfig.isFriend(p.getScoreboardName())) continue;
            if (p.position().distanceToSqr(c) <= rSq) {
                return true;
            }
        }
        return false;
    }

    private static Set<BlockPos> collectSelfSurround(LocalPlayer player) {
        Set<BlockPos> set = new HashSet<>(Surround.collectSurroundPositions(player, false));
        AABB bb = player.getBoundingBox().deflate(0.001, 0.0, 0.001);
        int footY = Mth.floor(player.getY() + 0.15);
        for (int x = Mth.floor(bb.minX); x <= Mth.floor(bb.maxX); x++) {
            for (int z = Mth.floor(bb.minZ); z <= Mth.floor(bb.maxZ); z++) {
                BlockPos cell = new BlockPos(x, footY, z);
                set.add(cell);
                set.add(cell.below());
            }
        }
        return set;
    }

    private static Direction pickBestFace(LocalPlayer player, Vec3 eye, BlockPos pos) {
        Direction bestVis = null;
        double bestVisSq = Double.MAX_VALUE;
        Direction closest = Direction.UP;
        double closestSq = Double.MAX_VALUE;
        for (Direction d : Direction.values()) {
            Vec3 pt = Vec3.atCenterOf(pos).add(d.getStepX() * 0.5, d.getStepY() * 0.5, d.getStepZ() * 0.5);
            double dSq = eye.distanceToSqr(pt);
            if (dSq < closestSq) {
                closestSq = dSq;
                closest = d;
            }
            if (RotationManager.canSeeBlockFace(player, eye, pos, pt) && dSq < bestVisSq) {
                bestVisSq = dSq;
                bestVis = d;
            }
        }
        return bestVis != null ? bestVis : closest;
    }

    private static boolean isMineableBlock(Level level, BlockPos pos, Vec3 eye, double rangeSq) {
        BlockState st = level.getBlockState(pos);
        if (st.isAir() || st.canBeReplaced()) return false;
        if (st.getDestroySpeed(level, pos) < 0.0F) return false;
        return eye.distanceToSqr(Vec3.atCenterOf(pos)) <= rangeSq;
    }

    private static boolean isBreakableCombatBlock(Level level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (st.isAir() || st.canBeReplaced()) return false;
        float hardness = st.getDestroySpeed(level, pos);
        return hardness > 0.0F && !st.is(Blocks.BEDROCK);
    }

    private static Player findNearestEnemy(LocalPlayer self, double maxRange) {
        double bestSq = maxRange * maxRange;
        Player best = null;
        for (Player p : self.level().players()) {
            if (p == self || !p.isAlive() || p.isSpectator() || p.isCreative()) continue;
            if (ModConfig.friendProtectEnabled && ModConfig.isFriend(p.getScoreboardName())) continue;
            double dSq = self.distanceToSqr(p);
            if (dSq < bestSq) {
                bestSq = dSq;
                best = p;
            }
        }
        return best;
    }
}
