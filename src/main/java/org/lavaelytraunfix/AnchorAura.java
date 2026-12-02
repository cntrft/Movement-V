package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.PostRotationExecutor;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;
import org.lavaelytraunfix.core.SlotManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * AnchorAura 4.7.1:
 * - Post-Travel дорасчёт угла и строгий серверный Raycast по грани блока (независимо от MoveFix)
 * - NoSelfPop с прогнозом собственной скорости (CrystalAura.calcSelfCrystalDamage)
 * - Точная проверка дистанции и видимости до реальной опорной грани при установке якоря
 * - Точка клика строго на поверхности (0.50), StrictDirection через canSeeBlockFace()
 * - Мульти-целевая оценка + Target Hysteresis + NoFriendPop + синхронизация с Surround/Blocker
 */
public final class AnchorAura {
    public static final String ROT_OWNER = "AnchorAura";
    private static int actionDelay = 0;
    private static Player lastTarget = null;

    private AnchorAura() {}

    public static void reset() {
        actionDelay = 0;
        lastTarget = null;
        RotationManager.clearOwner(ROT_OWNER);
    }

    public static void toggle() {
        ModConfig.anchorAuraEnabled = !ModConfig.anchorAuraEnabled;
        if (!ModConfig.anchorAuraEnabled) {
            reset();
        }
        ModConfig.save();
        ChatCommands.sendChat("§b[VVVariousTweaks] §fAnchorAura: " + (ModConfig.anchorAuraEnabled ? "§aВКЛ" : "§7ВЫКЛ"));
    }

    public static void tick(LocalPlayer player) {
        if (actionDelay > 0) actionDelay--;
        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.anchorAuraEnabled
                || player == null
                || mc.level == null
                || mc.gameMode == null
                || !player.isAlive()
                || player.isSpectator()
                || LavaSpoofState.isActive()) {
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        // В Незере якоря возрождения не взрываются
        if (mc.level.dimension() == Level.NETHER) {
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        if (actionDelay > 0
                || !SetbackTracker.hasPassed(220L)
                || BedrockBreaker.isActive()
                || AutoXP.isActiveNow()
                || AutoEat.isEatingNow()) {
            return;
        }

        int anchorSlot = findSlot(player, Items.RESPAWN_ANCHOR);
        int glowSlot = findSlot(player, Items.GLOWSTONE);
        int detonateSlot = findSafeDetonateSlot(player);
        if (detonateSlot == -1) {
            return;
        }

        List<Player> enemies = findEnemies(player, 10.5);
        if (enemies.isEmpty()) {
            lastTarget = null;
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        double range = ModConfig.clamp(ModConfig.anchorRangeTenths, 25, 55) / 10.0;
        float minDmg = ModConfig.clamp(ModConfig.anchorMinDmg, 1, 36);
        float maxSelf = ModConfig.clamp(ModConfig.anchorMaxSelfDmg, 1, 36);
        float selfHp = player.getHealth() + player.getAbsorptionAmount();

        Level level = mc.level;
        Vec3 eye = player.getEyePosition();

        BlockPos bestPos = null;
        BlockHitResult bestHit = null;
        boolean bestIsAnchor = false;
        Player bestTarget = null;
        double bestScore = -1.0;

        Map<BlockPos, Double> selfDmgCache = new HashMap<>();

        for (Player target : enemies) {
            BlockPos center = target.blockPosition();
            for (int dx = -3; dx <= 3; dx++) {
                for (int dy = -1; dy <= 2; dy++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        BlockPos bp = center.offset(dx, dy, dz);
                        if (Surround.isPlacingAt(bp) || Blocker.isPlacingAt(bp)) continue;

                        BlockState st = level.getBlockState(bp);
                        boolean isAnchor = st.is(Blocks.RESPAWN_ANCHOR);
                        BlockHitResult candidateHit;

                        if (!isAnchor) {
                            if (anchorSlot == -1 || glowSlot == -1 || !st.canBeReplaced() || Surround.hasBlockingEntity(level, bp)) {
                                continue;
                            }
                            candidateHit = findAnchorSupportHit(player, level, eye, bp, range);
                            if (candidateHit == null) continue;
                        } else {
                            int curCharges = st.hasProperty(BlockStateProperties.RESPAWN_ANCHOR_CHARGES)
                                    ? st.getValue(BlockStateProperties.RESPAWN_ANCHOR_CHARGES) : 0;
                            if (curCharges == 0 && glowSlot == -1) {
                                continue;
                            }
                            Direction face = pickAnchorFace(player, eye, bp);
                            if (face == null) continue;
                            Vec3 hitVec = Vec3.atCenterOf(bp).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
                            if (eye.distanceTo(hitVec) > range) continue;
                            candidateHit = new BlockHitResult(hitVec, face, bp, false);
                        }

                        Vec3 boomPos = Vec3.atCenterOf(bp);
                        // Кэшируем selfDmg / NoFriendPop на позицию, чтобы не пересчитывать для каждого врага
                        Double cachedSelf = selfDmgCache.get(bp);
                        double selfDmg;
                        if (cachedSelf != null) {
                            if (cachedSelf < 0.0) continue;
                            selfDmg = cachedSelf;
                        } else {
                            selfDmg = CrystalAura.calcSelfCrystalDamage(level, boomPos, player) * 0.85;
                            boolean unsafe = selfDmg > maxSelf
                                    || (ModConfig.crystalNoSelfPop && selfDmg >= selfHp - 1.5)
                                    || (ModConfig.anchorNoFriendPop && CrystalAura.wouldHarmFriend(level, player, boomPos, 0.85));
                            selfDmgCache.put(bp.immutable(), unsafe ? -1.0 : selfDmg);
                            if (unsafe) continue;
                        }

                        double enemyDmg = CrystalAura.calcCrystalDamage(level, boomPos, target, true) * 0.85;
                        if (enemyDmg < minDmg && enemyDmg < (target.getHealth() + target.getAbsorptionAmount())) {
                            continue;
                        }

                        double hyst = (target == lastTarget) ? 1.0 : 0.0;
                        double score = enemyDmg - selfDmg * 0.5 + (isAnchor ? 3.5 : 0.0) + hyst;
                        if (score > bestScore) {
                            bestScore = score;
                            bestPos = bp;
                            bestHit = candidateHit;
                            bestIsAnchor = isAnchor;
                            bestTarget = target;
                        }
                    }
                }
            }
        }

        if (bestPos == null || bestHit == null) {
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }
        lastTarget = bestTarget;

        MultiPlayerGameMode gm = mc.gameMode;
        if (!bestIsAnchor) {
            executeWithOptionalRotation(player, gm, bestHit, anchorSlot, range);
            return;
        }

        BlockState st = level.getBlockState(bestPos);
        int charges = st.hasProperty(BlockStateProperties.RESPAWN_ANCHOR_CHARGES)
                ? st.getValue(BlockStateProperties.RESPAWN_ANCHOR_CHARGES) : 0;
        int useSlot = (charges == 0) ? glowSlot : detonateSlot;
        if (useSlot == -1) return;
        executeWithOptionalRotation(player, gm, bestHit, useSlot, range);
    }

    /**
     * Подбирает опорную грань соседнего блока в пределах range (и с проверкой видимости при StrictDirection).
     */
    private static BlockHitResult findAnchorSupportHit(
            LocalPlayer player, Level level, Vec3 eye, BlockPos targetPos, double range
    ) {
        double rangeSq = range * range;
        BlockHitResult best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (Direction d : Direction.values()) {
            BlockPos neighbor = targetPos.relative(d);
            if (level.getBlockState(neighbor).canBeReplaced()) continue;
            Direction face = d.getOpposite();
            Vec3 hitVec = Vec3.atCenterOf(neighbor).add(
                    face.getStepX() * 0.5,
                    face.getStepY() * 0.5,
                    face.getStepZ() * 0.5
            );
            double dSq = eye.distanceToSqr(hitVec);
            if (dSq > rangeSq) continue;
            if (ModConfig.anchorStrictDirection
                    && !RotationManager.canSeeBlockFace(player, eye, neighbor, hitVec)) {
                continue;
            }
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = new BlockHitResult(hitVec, face, neighbor, false);
            }
        }
        return best;
    }

    private static Direction pickAnchorFace(LocalPlayer player, Vec3 eye, BlockPos bp) {
        if (!ModConfig.anchorStrictDirection) {
            return Direction.UP;
        }
        Direction bestVisible = null;
        double bestVisDist = Double.MAX_VALUE;

        for (Direction dir : Direction.values()) {
            Vec3 facePt = Vec3.atCenterOf(bp).add(dir.getStepX() * 0.5, dir.getStepY() * 0.5, dir.getStepZ() * 0.5);
            if (!RotationManager.canSeeBlockFace(player, eye, bp, facePt)) {
                continue;
            }
            double dSq = eye.distanceToSqr(facePt);
            if (dSq < bestVisDist) {
                bestVisDist = dSq;
                bestVisible = dir;
            }
        }
        return bestVisible;
    }

    private static void executeWithOptionalRotation(
            LocalPlayer player, MultiPlayerGameMode gm, BlockHitResult hit, int useSlot, double range
    ) {
        Runnable action = () -> {
            Minecraft m = Minecraft.getInstance();
            LocalPlayer lp = m.player;
            MultiPlayerGameMode mgm = m.gameMode;
            if (!ModConfig.anchorAuraEnabled || lp == null || mgm == null || !lp.isAlive()) return;
            if (ModConfig.moveFixEnabled && (PostRotationExecutor.hasEntityActionThisTick() || PostRotationExecutor.hasBlockActionThisTick())) return;
            Vec3 postEye = lp.getEyePosition();
            if (postEye.distanceTo(hit.getLocation()) > range + 0.08) return;
            if (ModConfig.anchorRotate
                    && !RotationManager.isServerAimedAtBlock(lp, postEye, hit.getBlockPos(), range, !ModConfig.anchorStrictDirection)) {
                return;
            }
            if (SlotManager.acquireSilent(lp, ROT_OWNER, useSlot)) {
                try {
                    mgm.useItemOn(lp, InteractionHand.MAIN_HAND, hit);
                    lp.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
                    PostRotationExecutor.markBlockAction();
                    actionDelay = ModConfig.clamp(ModConfig.anchorDelayTicks, 0, 8);
                } finally {
                    SlotManager.release(lp);
                }
            }
        };

        if (ModConfig.anchorRotate) {
            Vec3 predEye = RotationManager.predictSelfEyePos(player);
            float yaw = RotationManager.getYawTo(predEye, hit.getLocation());
            float pitch = RotationManager.getPitchTo(predEye, hit.getLocation());
            RotationManager.request(ROT_OWNER, RotationManager.PRIO_CRYSTAL - 1, yaw, pitch, 3, false, lp -> {
                Vec3 postEye = lp.getEyePosition();
                if (postEye.distanceTo(hit.getLocation()) > range + 0.08) return null;
                return new float[]{
                        RotationManager.getYawTo(postEye, hit.getLocation()),
                        RotationManager.getPitchTo(postEye, hit.getLocation())
                };
            });
            PostRotationExecutor.schedule(action);
        } else {
            action.run();
        }
    }

    private static int findSlot(LocalPlayer player, net.minecraft.world.item.Item item) {
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(item)) return i;
        }
        return -1;
    }

    private static int findSafeDetonateSlot(LocalPlayer player) {
        int cur = player.getInventory().getSelectedSlot();
        if (isSafeDetonateItem(player.getInventory().getItem(cur))) return cur;
        for (int i = 0; i < 9; i++) {
            if (isSafeDetonateItem(player.getInventory().getItem(i))) return i;
        }
        if (!player.getInventory().getItem(cur).is(Items.GLOWSTONE)) return cur;
        for (int i = 0; i < 9; i++) {
            if (!player.getInventory().getItem(i).is(Items.GLOWSTONE)) return i;
        }
        return -1;
    }

    private static boolean isSafeDetonateItem(ItemStack st) {
        if (st == null || st.isEmpty()) return true;
        if (st.is(Items.GLOWSTONE) || st.is(Items.RESPAWN_ANCHOR)) return false;
        if (st.is(ItemTags.SWORDS) || st.is(ItemTags.PICKAXES) || st.is(ItemTags.AXES) || st.is(Items.TOTEM_OF_UNDYING)) {
            return true;
        }
        return !(st.getItem() instanceof BlockItem)
                && !st.is(Items.ENDER_PEARL)
                && !st.is(Items.END_CRYSTAL)
                && !st.is(Items.WIND_CHARGE)
                && !st.is(Items.FIREWORK_ROCKET)
                && !st.is(Items.EXPERIENCE_BOTTLE)
                && !st.is(Items.SPLASH_POTION)
                && !st.is(Items.LINGERING_POTION);
    }

    private static List<Player> findEnemies(LocalPlayer self, double maxRange) {
        double maxSq = maxRange * maxRange;
        List<Player> list = new ArrayList<>();
        for (Player p : self.level().players()) {
            if (p == self || !p.isAlive() || p.isSpectator() || p.isCreative()) continue;
            if (ModConfig.friendProtectEnabled && ModConfig.isFriend(p.getScoreboardName())) continue;
            if (self.distanceToSqr(p) <= maxSq) {
                list.add(p);
            }
        }
        return list;
    }
}
