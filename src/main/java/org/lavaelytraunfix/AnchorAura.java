package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.PostRotationExecutor;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;
import org.lavaelytraunfix.core.SlotManager;

import java.util.ArrayList;
import java.util.List;

/**
 * AnchorAura 4.7.0:
 * - Мульти-целевая оценка урона по всем врагам в радиусе + Target Hysteresis
 * - NoFriendPop (защита друзей от сплеша) + NoSelfPop с прогнозом скорости
 * - StrictDirection (выбор видимой грани якоря под GrimAC)
 * - Синхронизация с Surround и Blocker (не ставит в их блоки)
 * - PostRotationExecutor (исполнение без задержки в 1 тик)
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
        int detonateSlot = findNonGlowstoneSlot(player);
        if (glowSlot == -1 || detonateSlot == -1) {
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
        Player bestTarget = null;
        double bestScore = -1.0;

        for (Player target : enemies) {
            BlockPos center = target.blockPosition();
            for (int dx = -3; dx <= 3; dx++) {
                for (int dy = -1; dy <= 2; dy++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        BlockPos bp = center.offset(dx, dy, dz);
                        if (eye.distanceTo(Vec3.atCenterOf(bp)) > range) continue;
                        if (Surround.isPlacingAt(bp) || Blocker.isPlacingAt(bp)) continue;

                        BlockState st = level.getBlockState(bp);
                        boolean isAnchor = st.is(Blocks.RESPAWN_ANCHOR);
                        if (!isAnchor) {
                            if (anchorSlot == -1 || !st.canBeReplaced() || Surround.hasBlockingEntity(level, bp)) {
                                continue;
                            }
                            if (Surround.findSupportHit(level, bp) == null) continue;
                        }

                        Vec3 boomPos = Vec3.atCenterOf(bp);
                        // Якорь имеет силу взрыва 5.0 (против 6.0 у кристалла -> ~0.85x коэффициент)
                        double selfDmg = CrystalAura.calcCrystalDamage(level, boomPos, player, false) * 0.85;
                        if (selfDmg > maxSelf || (ModConfig.crystalNoSelfPop && selfDmg >= selfHp - 1.5)) {
                            continue;
                        }
                        if (ModConfig.anchorNoFriendPop && CrystalAura.wouldHarmFriend(level, player, boomPos, 0.85)) {
                            continue;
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
                            bestTarget = target;
                        }
                    }
                }
            }
        }

        if (bestPos == null) {
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }
        lastTarget = bestTarget;

        MultiPlayerGameMode gm = mc.gameMode;
        BlockState st = level.getBlockState(bestPos);
        if (!st.is(Blocks.RESPAWN_ANCHOR)) {
            BlockHitResult hit = Surround.findSupportHit(level, bestPos);
            if (hit == null) return;
            executeWithOptionalRotation(player, gm, hit, new AABB(hit.getBlockPos()), anchorSlot, range);
            return;
        }

        int charges = st.hasProperty(BlockStateProperties.RESPAWN_ANCHOR_CHARGES)
                ? st.getValue(BlockStateProperties.RESPAWN_ANCHOR_CHARGES) : 0;
        Direction face = pickAnchorFace(player, eye, bestPos);
        Vec3 hitVec = Vec3.atCenterOf(bestPos).add(face.getStepX() * 0.48, face.getStepY() * 0.48, face.getStepZ() * 0.48);
        BlockHitResult anchorHit = new BlockHitResult(hitVec, face, bestPos, false);
        int useSlot = (charges == 0) ? glowSlot : detonateSlot;
        executeWithOptionalRotation(player, gm, anchorHit, new AABB(bestPos), useSlot, range);
    }

    private static Direction pickAnchorFace(LocalPlayer player, Vec3 eye, BlockPos bp) {
        if (!ModConfig.anchorStrictDirection) {
            return Direction.UP;
        }
        Direction bestVisible = null;
        double bestVisDist = Double.MAX_VALUE;
        Direction bestAny = Direction.UP;
        double bestAnyDist = Double.MAX_VALUE;

        for (Direction dir : Direction.values()) {
            Vec3 facePt = Vec3.atCenterOf(bp).add(dir.getStepX() * 0.5, dir.getStepY() * 0.5, dir.getStepZ() * 0.5);
            double dSq = eye.distanceToSqr(facePt);
            if (dSq < bestAnyDist) {
                bestAnyDist = dSq;
                bestAny = dir;
            }
            if (RotationManager.canSeePoint(player, eye, facePt) && dSq < bestVisDist) {
                bestVisDist = dSq;
                bestVisible = dir;
            }
        }
        return bestVisible != null ? bestVisible : bestAny;
    }

    private static void executeWithOptionalRotation(
            LocalPlayer player, MultiPlayerGameMode gm, BlockHitResult hit, AABB box, int useSlot, double range
    ) {
        Runnable action = () -> {
            Minecraft m = Minecraft.getInstance();
            LocalPlayer lp = m.player;
            MultiPlayerGameMode mgm = m.gameMode;
            if (!ModConfig.anchorAuraEnabled || lp == null || mgm == null || !lp.isAlive()) return;
            if (ModConfig.anchorRotate && ModConfig.moveFixEnabled
                    && !RotationManager.isServerAimedAtBox(lp.getEyePosition(), box, range + 0.35)) {
                return;
            }
            if (SlotManager.acquireSilent(lp, ROT_OWNER, useSlot)) {
                try {
                    mgm.useItemOn(lp, InteractionHand.MAIN_HAND, hit);
                    lp.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
                    actionDelay = ModConfig.clamp(ModConfig.anchorDelayTicks, 0, 8);
                } finally {
                    SlotManager.release(lp);
                }
            }
        };

        if (ModConfig.anchorRotate) {
            Vec3 eye = player.getEyePosition();
            float yaw = RotationManager.getYawTo(eye, hit.getLocation());
            float pitch = RotationManager.getPitchTo(eye, hit.getLocation());
            RotationManager.request(ROT_OWNER, RotationManager.PRIO_CRYSTAL - 1, yaw, pitch, 3, false);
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

    private static int findNonGlowstoneSlot(LocalPlayer player) {
        int cur = player.getInventory().getSelectedSlot();
        if (!player.getInventory().getItem(cur).is(Items.GLOWSTONE)) return cur;
        for (int i = 0; i < 9; i++) {
            if (!player.getInventory().getItem(i).is(Items.GLOWSTONE)) return i;
        }
        return -1;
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
