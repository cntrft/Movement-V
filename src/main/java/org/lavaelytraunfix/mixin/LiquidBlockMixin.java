package org.lavaelytraunfix.mixin;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LiquidBlock.class)
public abstract class LiquidBlockMixin {

    @Inject(method = "getCollisionShape", at = @At("HEAD"), cancellable = true)
    private void applyJesusCollision(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext context,
            CallbackInfoReturnable<VoxelShape> cir
    ) {
        if (!ModConfig.jesusEnabled) {
            return;
        }
        if (!(context instanceof EntityCollisionContext ecc) || !(ecc.getEntity() instanceof LocalPlayer player)) {
            return;
        }
        if (player.isShiftKeyDown()
                || player.isFallFlying()
                || player.isInWater()
                || player.isInLava()
                || player.fallDistance >= 3.0F) {
            return;
        }
        if (context.isAbove(Shapes.block(), pos, true)) {
            cir.setReturnValue(Shapes.block());
        }
    }
}
