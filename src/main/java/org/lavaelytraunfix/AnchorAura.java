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

/**
 * AnchorAura (из Open-Zio / Meteor 26.3):
 * Автоматически ставит якорь возрождения, заряжает его светящимся камнем и взрывает
 * (вне Незера), проверяя минимальный урон по врагу, максимальный себе и NoSelfPop.
 */
public final class AnchorAura {
    public static final String ROT_OWNER = "AnchorAura";
    private static int actionDelay = 0;

    private AnchorAura() {}

    public static void reset() {
        actionDelay = 0;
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

        if (actionDelay > 0 || !SetbackTracker.hasPassed(220L)
                || BedrockBreaker.isActive() || AutoXP.isActiveNow() || AutoEat.isEatingNow()) {
            return;
        }

        int anchorSlot = findSlot(player, Items.RESPAWN_ANCHOR);
        int glowSlot = findSlot(player, Items.GLOWSTONE);
        int detonateSlot = findNonGlowstoneSlot(player);
        if (glowSlot == -1 || detonateSlot == -1) {
            return;
        }

        Player target = findBestEnemy(player, 10.0);
        if (target == null) {
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        double range = ModConfig.clamp(ModConfig.anchorRangeTenths, 25, 55) / 10.0;
        float minDmg = ModConfig.clamp(ModConfig.anchorMinDmg, 1, 36);
        float maxSelf = ModConfig.clamp(ModConfig.anchorMaxSelfDmg, 1, 36);
        float selfHp = player.getHealth() + player.getAbsorptionAmount();

        Level level = mc.level;
        Vec3 eye = player.getEyePosition();
        BlockPos center = target.blockPosition();

        BlockPos bestPos = null;
        double bestScore = -1.0;

        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    BlockPos bp = center.offset(dx, dy, dz);
                    if (eye.distanceTo(Vec3.atCenterOf(bp)) > range) continue;

                    BlockState st = level.getBlockState(bp);
                    boolean isAnchor = st.is(Blocks.RESPAWN_ANCHOR);
                    if (!isAnchor) {
                        if (anchorSlot == -1 || !st.canBeReplaced() || Surround.hasBlockingEntity(level, bp)) {
                            continue;
                        }
                        if (Surround.findSupportHit(level, bp) == null) continue;
                    }

                    Vec3 boomPos = Vec3.atCenterOf(bp);
                    // Якорь имеет силу взрыва 5.0 (против 6.0 у кристалла -> ~0.83x коэффициент)
                    double selfDmg = CrystalAura.calcCrystalDamage(level, boomPos, player, false) * 0.85;
                    if (selfDmg > maxSelf || (ModConfig.crystalNoSelfPop && selfDmg >= selfHp - 1.5)) {
                        continue;
                    }
                    double enemyDmg = CrystalAura.calcCrystalDamage(level, boomPos, target, true) * 0.85;
                    if (enemyDmg < minDmg && enemyDmg < (target.getHealth() + target.getAbsorptionAmount())) {
                        continue;
                    }

                    double score = enemyDmg - selfDmg * 0.5 + (isAnchor ? 3.0 : 0.0);
                    if (score > bestScore) {
                        bestScore = score;
                        bestPos = bp;
                    }
                }
            }
        }

        if (bestPos == null) {
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        MultiPlayerGameMode gm = mc.gameMode;
        BlockState st = level.getBlockState(bestPos);

        if (!st.is(Blocks.RESPAWN_ANCHOR)) {
            BlockHitResult hit = Surround.findSupportHit(level, bestPos);
            if (hit == null) return;
            executeWithOptionalRotation(player, gm, hit, new AABB(hit.getBlockPos()), anchorSlot, range);
            return;
        }

        int charges = st.hasProperty(BlockStateProperties.RESPAWN_ANCHOR_CHARGES)
                ? st.getValue(BlockStateProperties.RESPAWN_ANCHOR_CHARGES)
                : 0;
        BlockHitResult anchorHit = new BlockHitResult(Vec3.atCenterOf(bestPos), Direction.UP, bestPos, false);
        int useSlot = (charges == 0) ? glowSlot : detonateSlot;
        executeWithOptionalRotation(player, gm, anchorHit, new AABB(bestPos), useSlot, range);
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
            RotationManager.request(
                    ROT_OWNER, RotationManager.PRIO_CRYSTAL - 1,
                    RotationManager.getYawTo(eye, hit.getLocation()),
                    RotationManager.getPitchTo(eye, hit.getLocation()),
                    3, false
            );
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

    private static Player findBestEnemy(LocalPlayer self, double maxRange) {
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
