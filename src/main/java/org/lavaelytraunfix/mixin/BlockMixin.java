package org.lavaelytraunfix.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.lavaelytraunfix.UtilityModules;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Block.class)
public abstract class BlockMixin {

    @Inject(method = "getFriction", at = @At("RETURN"), cancellable = true)
    private void removeIceSlip(CallbackInfoReturnable<Float> cir) {
        if (ModConfig.noSlipEnabled
                && cir.getReturnValueF() > 0.6F
                && Minecraft.getInstance().player != null) {
            cir.setReturnValue(0.6F);
        }
    }

    @Inject(method = "getCollisionShape", at = @At("HEAD"), cancellable = true, require = 0)
    private void applyAvoidCollision(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext context,
            CallbackInfoReturnable<VoxelShape> cir
    ) {
        if (UtilityModules.shouldAvoidBlock((Block) (Object) this)) {
            cir.setReturnValue(Shapes.block());
        }
    }
}
