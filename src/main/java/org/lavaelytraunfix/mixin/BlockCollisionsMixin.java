package org.lavaelytraunfix.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockCollisions;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.lavaelytraunfix.UtilityModules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockCollisions.class)
public abstract class BlockCollisionsMixin {

    @WrapOperation(
            method = "computeNext",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/phys/shapes/CollisionContext;getCollisionShape(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/CollisionGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;"
            ),
            require = 0
    )
    private VoxelShape applyAvoidCollisionShape(
            CollisionContext context,
            BlockState blockState,
            CollisionGetter collisionGetter,
            BlockPos pos,
            Operation<VoxelShape> original
    ) {
        VoxelShape shape = original.call(context, blockState, collisionGetter, pos);
        if (pos == null || blockState == null || !UtilityModules.shouldAvoidBlock(blockState.getBlock())) {
            return shape;
        }
        if (!(context instanceof EntityCollisionContext ecc) || !(ecc.getEntity() instanceof LocalPlayer player)) {
            return shape;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || player != mc.player || !player.isAlive() || player.isSpectator() || player.getAbilities().flying) {
            return shape;
        }
        // Не запираем игрока, если он уже находится внутри опасного блока
        if (player.getBoundingBox().intersects(new AABB(pos))) {
            return shape;
        }
        return Shapes.block();
    }
}
