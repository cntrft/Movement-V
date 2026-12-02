package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.PostRotationExecutor;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;
import org.lavaelytraunfix.core.SlotManager;

import java.util.ArrayList;
import java.util.List;
import java.util.SortedSet;

/**
 * Blocker (из Open-Zio / Mio 2.4.4 BlockerModule для 26.3):
 * Отслеживает чужое копание наших стен surround и потолка через ClientLevel.destructionProgress()
 * и заранее выставляет защитный обсидиан снаружи / сверху (Anti-City + Anti-CEV).
 */
public final class Blocker {
    public static final String ROT_OWNER = "Blocker";
    private static int placeDelay = 0;
    private static BlockPos lastPlacedPos = null;
    private static long lastPlacedMs = 0L;

    private Blocker() {}

    public static void reset() {
        placeDelay = 0;
        lastPlacedPos = null;
        lastPlacedMs = 0L;
        RotationManager.clearOwner(ROT_OWNER);
    }

    public static boolean isPlacingAt(BlockPos pos) {
        if (pos == null || lastPlacedPos == null) return false;
        if (System.currentTimeMillis() - lastPlacedMs > 250L) {
            lastPlacedPos = null;
            return false;
        }
        return lastPlacedPos.equals(pos) || lastPlacedPos.equals(pos.above());
    }

    public static void toggle() {
        ModConfig.blockerEnabled = !ModConfig.blockerEnabled;
        if (!ModConfig.blockerEnabled) {
            reset();
        }
        ModConfig.save();
        ChatCommands.sendChat("§b[VVVariousTweaks] §fBlocker: " + (ModConfig.blockerEnabled ? "§aВКЛ" : "§7ВЫКЛ"));
    }

    public static void tick(LocalPlayer player) {
        if (placeDelay > 0) placeDelay--;

        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.blockerEnabled
                || player == null
                || mc.level == null
                || mc.gameMode == null
                || !player.isAlive()
                || player.isPassenger()
                || LavaSpoofState.isActive()) {
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }
        if (placeDelay > 0 || BedrockBreaker.isActive() || AutoEat.isEatingNow() || !SetbackTracker.hasPassed(200L)) {
            return;
        }

        int obiSlot = Surround.findBlastResistantSlot(player);
        if (obiSlot == -1) {
            return;
        }

        ClientLevel level = mc.level;
        List<BlockPos> minedTargets = collectThreatenedPositions(player, level);
        if (minedTargets.isEmpty()) {
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        BlockPos feet = player.blockPosition();
        List<BlockPos> placements = new ArrayList<>();

        for (BlockPos mined : minedTargets) {
            // 1. Защита потолка (Anti-CEV): ставим блок ещё на 1 выше головы
            if (ModConfig.blockerAntiCev && mined.equals(feet.above(2))) {
                addIfPlaceable(level, mined.above(), placements);
                continue;
            }

            // 2. Защита стен surround: ставим обсидиан снаружи и сверху от ломаемого блока
            if (ModConfig.blockerSurround) {
                Direction away = directionFromTo(feet, mined);
                if (away != null) {
                    addIfPlaceable(level, mined.relative(away), placements);
                    if (ModConfig.blockerFace) {
                        addIfPlaceable(level, mined.above(), placements);
                    }
                }
            }
        }

        if (placements.isEmpty()) {
            return;
        }

        MultiPlayerGameMode gm = mc.gameMode;
        int maxPerTick = ModConfig.moveFixEnabled ? 1 : 2;
        int placed = 0;

        for (BlockPos targetPos : placements) {
            if (placed >= maxPerTick) break;
            if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(targetPos)) > 23.04) continue;

            if (Surround.breakBlockingCrystalIfSafe(player, gm, targetPos)) {
                placed++;
                continue;
            }
            if (Surround.hasBlockingEntity(level, targetPos)) continue;

            BlockHitResult hit = Surround.findSupportHit(level, targetPos);
            if (hit == null) continue;

            if (ModConfig.surroundRotate) {
                Vec3 predEye = RotationManager.predictSelfEyePos(player);
                final BlockHitResult fHit = hit;
                final BlockPos fTarget = targetPos.immutable();
                final int fObiSlot = obiSlot;
                RotationManager.request(
                        ROT_OWNER, RotationManager.PRIO_BLOCKER,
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
                    if (!ModConfig.blockerEnabled || lp == null || mgm == null || !lp.isAlive()) return;
                    if (ModConfig.moveFixEnabled
                            && (PostRotationExecutor.hasEntityActionThisTick() || PostRotationExecutor.hasBlockActionThisTick())) {
                        return;
                    }
                    if (ModConfig.moveFixEnabled
                            && !RotationManager.isServerAimedAtBlock(lp, lp.getEyePosition(), fHit.getBlockPos(), 4.8, true)) {
                        return;
                    }
                    if (!SlotManager.acquireSilent(lp, ROT_OWNER, fObiSlot)) return;
                    try {
                        mgm.useItemOn(lp, InteractionHand.MAIN_HAND, fHit);
                        lp.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
                        PostRotationExecutor.markBlockAction();
                        lastPlacedPos = fTarget;
                        lastPlacedMs = System.currentTimeMillis();
                        placeDelay = ModConfig.moveFixEnabled ? 1 : 0;
                    } finally {
                        SlotManager.release(lp);
                    }
                });
                return;
            }

            if (!SlotManager.acquireSilent(player, ROT_OWNER, obiSlot)) {
                return;
            }
            try {
                gm.useItemOn(player, InteractionHand.MAIN_HAND, hit);
                player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
                lastPlacedPos = targetPos.immutable();
                lastPlacedMs = System.currentTimeMillis();
                placed++;
            } finally {
                SlotManager.release(player);
            }
        }

        if (placed > 0) {
            placeDelay = ModConfig.moveFixEnabled ? 1 : 0;
        }
    }

    private static List<BlockPos> collectThreatenedPositions(LocalPlayer player, ClientLevel level) {
        List<BlockPos> watched = new ArrayList<>();
        BlockPos feet = player.blockPosition();
        if (ModConfig.blockerSurround) {
            for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
                watched.add(feet.relative(d));
            }
        }
        if (ModConfig.blockerAntiCev) {
            watched.add(feet.above(2));
        }

        List<BlockPos> threatened = new ArrayList<>();
        int minStage = ModConfig.clamp(ModConfig.blockerMinStage, 1, 9);

        for (SortedSet<BlockDestructionProgress> set : level.destructionProgress().values()) {
            if (set == null || set.isEmpty()) continue;
            BlockDestructionProgress info = set.last();
            if (info == null || info.getProgress() < minStage) continue;
            BlockPos pos = info.getPos();
            if (SpeedMine.isMining(pos)) continue; // Свои блоки не контрим
            if (watched.contains(pos) && !threatened.contains(pos)) {
                threatened.add(pos.immutable());
            }
        }
        return threatened;
    }

    private static void addIfPlaceable(ClientLevel level, BlockPos pos, List<BlockPos> out) {
        if (level.getBlockState(pos).canBeReplaced() && !out.contains(pos)) {
            out.add(pos.immutable());
        }
    }

    private static Direction directionFromTo(BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX();
        int dz = to.getZ() - from.getZ();
        if (dx == 1 && dz == 0) return Direction.EAST;
        if (dx == -1 && dz == 0) return Direction.WEST;
        if (dx == 0 && dz == 1) return Direction.SOUTH;
        if (dx == 0 && dz == -1) return Direction.NORTH;
        return null;
    }
}
