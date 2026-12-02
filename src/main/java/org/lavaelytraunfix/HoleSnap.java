package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * HoleSnap (из Open-Zio / Mio 2.4.4):
 * Находит ближайшую безопасную холку 1×1 (обсидиан/бедрок) в радиусе и затягивает игрока в её центр,
 * автоматически выключаясь при попадании внутрь или по таймауту.
 */
public final class HoleSnap {
    private static BlockPos targetHole = null;
    private static int activeTicks = 0;

    private HoleSnap() {}

    public static void reset() {
        targetHole = null;
        activeTicks = 0;
    }

    public static void toggle() {
        ModConfig.holeSnapEnabled = !ModConfig.holeSnapEnabled;
        if (!ModConfig.holeSnapEnabled) {
            reset();
        } else {
            activeTicks = 0;
            targetHole = null;
        }
        ModConfig.save();
        ChatCommands.sendChat("§b[VVVariousTweaks] §fHoleSnap: " + (ModConfig.holeSnapEnabled ? "§aВКЛ" : "§7ВЫКЛ"));
    }

    public static void tick(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.holeSnapEnabled
                || ModConfig.antiMovedWronglyEnabled
                || player == null
                || mc.level == null
                || !player.isAlive()
                || player.isFallFlying()
                || player.isPassenger()
                || player.isInWater()
                || player.isInLava()
                || LavaSpoofState.isActive()) {
            reset();
            return;
        }

        Level level = mc.level;
        if (isSafeHole(level, player.blockPosition())) {
            // Уже в холке — центрируемся и выключаемся
            if (ModConfig.holeSnapAutoDisable) {
                ModConfig.holeSnapEnabled = false;
                reset();
                ModConfig.save();
            }
            return;
        }

        activeTicks++;
        if (activeTicks > 50) {
            ModConfig.holeSnapEnabled = false;
            reset();
            ModConfig.save();
            return;
        }

        int range = ModConfig.clamp(ModConfig.holeSnapRange, 2, 8);
        if (targetHole == null || !isSafeHole(level, targetHole)
                || player.position().distanceToSqr(Vec3.atBottomCenterOf(targetHole)) > (range + 1.5) * (range + 1.5)) {
            targetHole = findNearestHole(level, player, range);
        }

        if (targetHole == null) {
            return;
        }

        double cx = targetHole.getX() + 0.5;
        double cz = targetHole.getZ() + 0.5;
        double dx = cx - player.getX();
        double dz = cz - player.getZ();
        double dist = Math.hypot(dx, dz);

        if (dist <= 0.08 && Math.abs(player.getY() - targetHole.getY()) <= 0.25) {
            player.setDeltaMovement(0.0, player.getDeltaMovement().y, 0.0);
            if (ModConfig.holeSnapAutoDisable) {
                ModConfig.holeSnapEnabled = false;
                reset();
                ModConfig.save();
            }
            return;
        }

        double speed = ModConfig.antiMovedWronglyEnabled ? 0.24 : 0.32;
        double step = Math.min(speed, dist);
        double vx = (dx / Math.max(1.0e-5, dist)) * step;
        double vz = (dz / Math.max(1.0e-5, dist)) * step;
        double vy = player.getDeltaMovement().y;
        if (!player.onGround() && dist < 0.45 && player.getY() > targetHole.getY()) {
            vy = Math.min(vy, -0.35);
        }
        player.setDeltaMovement(vx, vy, vz);
    }

    public static BlockPos findNearestHole(Level level, LocalPlayer player, int range) {
        BlockPos origin = player.blockPosition();
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int dx = -range; dx <= range; dx++) {
            for (int dy = -2; dy <= 1; dy++) {
                for (int dz = -range; dz <= range; dz++) {
                    BlockPos bp = origin.offset(dx, dy, dz);
                    if (!isSafeHole(level, bp)) continue;
                    double dSq = player.position().distanceToSqr(Vec3.atBottomCenterOf(bp));
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq;
                        best = bp;
                    }
                }
            }
        }
        return best;
    }

    public static boolean isSafeHole(Level level, BlockPos pos) {
        BlockState stFeet = level.getBlockState(pos);
        BlockState stHead = level.getBlockState(pos.above());
        boolean feetOpen = (stFeet.isAir() || stFeet.getCollisionShape(level, pos).isEmpty())
                && level.getFluidState(pos).isEmpty();
        boolean headOpen = (stHead.isAir() || stHead.getCollisionShape(level, pos.above()).isEmpty())
                && level.getFluidState(pos.above()).isEmpty();
        if (!feetOpen || !headOpen) {
            return false;
        }
        if (!isBlastProof(level.getBlockState(pos.below()))) {
            return false;
        }
        for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            if (!isBlastProof(level.getBlockState(pos.relative(d)))) {
                return false;
            }
        }
        return true;
    }

    public static boolean isBlastProof(BlockState state) {
        Block b = state.getBlock();
        return b == Blocks.OBSIDIAN
                || b == Blocks.CRYING_OBSIDIAN
                || b == Blocks.BEDROCK
                || b == Blocks.ENDER_CHEST
                || b == Blocks.NETHERITE_BLOCK
                || b == Blocks.ANCIENT_DEBRIS
                || b == Blocks.RESPAWN_ANCHOR;
    }
}
