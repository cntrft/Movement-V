package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.PostRotationExecutor;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;
import org.lavaelytraunfix.core.SlotManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Тактические модули обстройки и контр-игры (из Open-Zio / Mio 2.4.4):
 * - AutoTrap: закрывает ближайшего врага обсидианом (стены + крыша над головой).
 * - SelfTrap: закрывает голову игрока сверху от кристаллов/булавы.
 * - HoleFiller: заливает безопасные холки рядом с врагом.
 * - AntiPhase: ставит блок/лестницу в ноги врага, пытающегося зафазиться в стену.
 * - AntiPearl: перехватывает траекторию вражеского эндер-жемчуга и ставит обсидиан в точку прилёта.
 */
public final class TacticalTrap {
    public static final String ROT_OWNER = "TacticalTrap";
    private static int placeDelay = 0;
    private static final Map<BlockPos, Long> PEARL_INTERCEPT_TARGETS = new LinkedHashMap<>();
    private static final Map<Integer, Long> IGNORED_OWN_PEARLS = new LinkedHashMap<>();

    private TacticalTrap() {}

    public static void reset() {
        placeDelay = 0;
        PEARL_INTERCEPT_TARGETS.clear();
        IGNORED_OWN_PEARLS.clear();
        RotationManager.clearOwner(ROT_OWNER);
    }

    public static void onEntitySpawn(ClientboundAddEntityPacket packet) {
        if (!ModConfig.antiPearlEnabled || packet == null || packet.getType() != EntityTypes.ENDER_PEARL) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !player.isAlive()) return;

        Vec3 spawn = new Vec3(packet.getX(), packet.getY(), packet.getZ());
        // Запоминаем собственный жемчуг по ID, чтобы tick() не застраивал точку своего же прилёта
        if (spawn.distanceToSqr(player.getEyePosition()) <= 6.25) {
            IGNORED_OWN_PEARLS.put(packet.getId(), System.currentTimeMillis() + 10_000L);
            return;
        }

        Entity spawned = mc.level.getEntity(packet.getId());
        Vec3 vel = spawned != null ? spawned.getDeltaMovement() : Vec3.ZERO;
        if (vel.lengthSqr() <= 1.0e-5) return;
        predictAndQueuePearlBlock(mc.level, player, spawn, vel);
    }

    public static void tick(LocalPlayer player) {
        if (placeDelay > 0) placeDelay--;

        long now = System.currentTimeMillis();
        PEARL_INTERCEPT_TARGETS.entrySet().removeIf(e -> now > e.getValue());
        IGNORED_OWN_PEARLS.entrySet().removeIf(e -> now > e.getValue());

        Minecraft mc = Minecraft.getInstance();
        if (player == null
                || mc.level == null
                || mc.gameMode == null
                || !player.isAlive()
                || player.isPassenger()
                || LavaSpoofState.isActive()
                || BedrockBreaker.isActive()
                || AutoEat.isEatingNow()
                || !SetbackTracker.hasPassed(200L)) {
            return;
        }

        if (!ModConfig.selfTrapEnabled && !ModConfig.autoTrapEnabled
                && !ModConfig.holeFillerEnabled && !ModConfig.antiPhaseEnabled && !ModConfig.antiPearlEnabled) {
            return;
        }
        if (placeDelay > 0) return;

        Level level = mc.level;
        MultiPlayerGameMode gm = mc.gameMode;
        int obiSlot = Surround.findBlastResistantSlot(player);
        if (obiSlot == -1) return;

        // 1. SelfTrap (высший приоритет — защита своей головы)
        if (ModConfig.selfTrapEnabled) {
            BlockPos feet = player.blockPosition();
            List<BlockPos> selfPositions = new ArrayList<>();
            selfPositions.add(feet.above(2));
            for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
                selfPositions.add(feet.relative(d).above());
            }
            if (placeFirstAvailable(player, gm, level, selfPositions, obiSlot)) {
                placeDelay = ModConfig.moveFixEnabled ? 1 : 0;
                return;
            }
        }

        // 2. AntiPearl (обновляем траектории летящих жемчужин + ставим блок в точку прилёта)
        if (ModConfig.antiPearlEnabled) {
            for (Entity e : level.getEntities(player, player.getBoundingBox().inflate(12.0), ent -> ent instanceof ThrownEnderpearl && ent.isAlive())) {
                if (IGNORED_OWN_PEARLS.containsKey(e.getId())) continue;
                Vec3 vel = e.getDeltaMovement();
                if (vel.lengthSqr() > 0.01) {
                    predictAndQueuePearlBlock(level, player, e.position(), vel);
                }
            }
            if (!PEARL_INTERCEPT_TARGETS.isEmpty()) {
                List<BlockPos> targets = new ArrayList<>(PEARL_INTERCEPT_TARGETS.keySet());
                if (placeFirstAvailable(player, gm, level, targets, obiSlot)) {
                    placeDelay = ModConfig.moveFixEnabled ? 1 : 0;
                    return;
                }
            }
        }

        Player enemy = findNearestEnemy(player, 6.5);
        if (enemy == null) return;

        // 3. AntiPhase: если враг вжимается в стену/пол, ставим блок прямо в его ноги (или лестницу)
        if (ModConfig.antiPhaseEnabled && isPlayerNearWall(level, enemy)) {
            BlockPos enemyFeet = enemy.blockPosition();
            if (level.getBlockState(enemyFeet).canBeReplaced()) {
                int ladderSlot = findLadderOrObsidian(player, obiSlot);
                if (placeFirstAvailable(player, gm, level, List.of(enemyFeet), ladderSlot)) {
                    placeDelay = 2;
                    return;
                }
            }
        }

        // 4. AutoTrap: обстраиваем врага вокруг головы + крыша
        if (ModConfig.autoTrapEnabled) {
            BlockPos ef = enemy.blockPosition();
            List<BlockPos> trapPos = new ArrayList<>();
            for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
                trapPos.add(ef.relative(d));
                trapPos.add(ef.relative(d).above());
            }
            trapPos.add(ef.above(2));
            if (placeFirstAvailable(player, gm, level, trapPos, obiSlot)) {
                placeDelay = ModConfig.moveFixEnabled ? 1 : 0;
                return;
            }
        }

        // 5. HoleFiller: заливаем свободные холки в радиусе 4 блоков от врага
        if (ModConfig.holeFillerEnabled) {
            BlockPos ef = enemy.blockPosition();
            List<BlockPos> holes = new ArrayList<>();
            for (int dx = -3; dx <= 3; dx++) {
                for (int dy = -2; dy <= 1; dy++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        BlockPos bp = ef.offset(dx, dy, dz);
                        if (bp.equals(player.blockPosition())) continue;
                        if (HoleSnap.isSafeHole(level, bp) && !Surround.hasBlockingEntity(level, bp)) {
                            holes.add(bp);
                        }
                    }
                }
            }
            if (!holes.isEmpty() && placeFirstAvailable(player, gm, level, holes, obiSlot)) {
                placeDelay = ModConfig.moveFixEnabled ? 1 : 0;
            }
        }
    }

    private static void predictAndQueuePearlBlock(Level level, LocalPlayer player, Vec3 pos, Vec3 vel) {
        Vec3 cur = pos;
        Vec3 v = vel;
        for (int step = 0; step < 12; step++) {
            Vec3 next = cur.add(v);
            BlockHitResult hr = level.clip(new ClipContext(cur, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            if (hr.getType() == HitResult.Type.BLOCK) {
                BlockPos hitTarget = hr.getBlockPos().relative(hr.getDirection());
                if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(hitTarget)) <= 23.04) {
                    PEARL_INTERCEPT_TARGETS.put(hitTarget.immutable(), System.currentTimeMillis() + 900L);
                }
                return;
            }
            cur = next;
            v = new Vec3(v.x * 0.99, v.y * 0.99 - 0.03, v.z * 0.99);
        }
    }

    private static boolean placeFirstAvailable(
            LocalPlayer player, MultiPlayerGameMode gm, Level level, List<BlockPos> positions, int slot
    ) {
        Vec3 eye = player.getEyePosition();
        for (BlockPos pos : positions) {
            if (!level.getBlockState(pos).canBeReplaced()) continue;
            if (eye.distanceToSqr(Vec3.atCenterOf(pos)) > 23.04) continue;
            if (Surround.hasBlockingEntity(level, pos)) continue;

            BlockHitResult hit = Surround.findSupportHit(level, pos);
            if (hit == null) continue;

            if (ModConfig.surroundRotate) {
                Vec3 predEye = RotationManager.predictSelfEyePos(player);
                final BlockHitResult fHit = hit;
                final int fSlot = slot;
                RotationManager.request(
                        ROT_OWNER, RotationManager.PRIO_SURROUND - 2,
                        RotationManager.getYawTo(predEye, fHit.getLocation()),
                        RotationManager.getPitchTo(predEye, fHit.getLocation()),
                        2, false,
                        lp -> {
                            Vec3 postEye = lp.getEyePosition();
                            return new float[]{
                                    RotationManager.getYawTo(postEye, fHit.getLocation()),
                                    RotationManager.getPitchTo(postEye, fHit.getLocation())
                            };
                        }
                );
                PostRotationExecutor.schedule(() -> {
                    Minecraft m = Minecraft.getInstance();
                    LocalPlayer lp = m.player;
                    MultiPlayerGameMode mgm = m.gameMode;
                    if (lp == null || mgm == null || !lp.isAlive()) return;
                    if (ModConfig.moveFixEnabled
                            && (PostRotationExecutor.hasEntityActionThisTick() || PostRotationExecutor.hasBlockActionThisTick())) {
                        return;
                    }
                    if (ModConfig.moveFixEnabled
                            && !RotationManager.isServerAimedAtBlock(lp, lp.getEyePosition(), fHit.getBlockPos(), 4.8, true)) {
                        return;
                    }
                    if (!SlotManager.acquireSilent(lp, ROT_OWNER, fSlot)) return;
                    try {
                        mgm.useItemOn(lp, InteractionHand.MAIN_HAND, fHit);
                        lp.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
                        PostRotationExecutor.markBlockAction();
                    } finally {
                        SlotManager.release(lp);
                    }
                });
                return true;
            }

            if (!SlotManager.acquireSilent(player, ROT_OWNER, slot)) return false;
            try {
                gm.useItemOn(player, InteractionHand.MAIN_HAND, hit);
                player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
                return true;
            } finally {
                SlotManager.release(player);
            }
        }
        return false;
    }

    private static boolean isPlayerNearWall(Level level, Player enemy) {
        AABB expanded = enemy.getBoundingBox().inflate(0.15, 0.0, 0.15);
        return !level.noCollision(enemy, expanded);
    }

    private static int findLadderOrObsidian(LocalPlayer player, int fallbackObi) {
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(Items.LADDER)
                    || player.getInventory().getItem(i).is(Items.SCAFFOLDING)) {
                return i;
            }
        }
        return fallbackObi;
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
