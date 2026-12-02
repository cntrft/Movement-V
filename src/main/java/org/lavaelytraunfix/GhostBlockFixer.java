package org.lavaelytraunfix;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;

public final class GhostBlockFixer {
    private static final ArrayDeque<BlockPos> QUEUE = new ArrayDeque<>();
    private static long nextFixMs = 0L;

    private GhostBlockFixer() {}

    public static void reset() {
        QUEUE.clear();
        nextFixMs = 0L;
    }

    public static void onBlockBroken(BlockPos pos) {
        if (!ModConfig.ghostBlockFixerEnabled || pos == null) {
            return;
        }
        if (QUEUE.size() < 64) {
            QUEUE.addLast(pos.immutable());
        }
    }

    public static void tick(LocalPlayer player) {
        if (!ModConfig.ghostBlockFixerEnabled || player == null || player.level() == null || player.connection == null) {
            if (!QUEUE.isEmpty()) QUEUE.clear();
            return;
        }
        if (QUEUE.isEmpty()) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now < nextFixMs) {
            return;
        }

        BlockPos pos = QUEUE.pollFirst();
        if (pos == null) return;
        if (SpeedMine.isMining(pos) || SpeedMine.isRebreakTarget(pos)) {
            return;
        }

        BlockState state = player.level().getBlockState(pos);
        if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 36.0 && state.isAir()) {
            nextFixMs = now + ModConfig.clamp(ModConfig.ghostFixDelayMs, 20, 250);
            player.connection.send(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, pos, Direction.DOWN, 0
            ));
        }
    }
}
