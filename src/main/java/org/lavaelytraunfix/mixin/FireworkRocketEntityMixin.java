package org.lavaelytraunfix.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FireworkRocketEntity.class)
public abstract class FireworkRocketEntityMixin {

    @WrapOperation(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/LivingEntity;setDeltaMovement(Lnet/minecraft/world/phys/Vec3;)V"
            )
    )
    private void adjustFireworkVelocity(
            LivingEntity entity, Vec3 vanillaNewDelta, Operation<Void> original
    ) {
        if (!(entity instanceof LocalPlayer player) || !player.isFallFlying()) {
            original.call(entity, vanillaNewDelta);
            return;
        }

        // Резкий тормоз по Shift перебивает тягу даже во время активного фейерверка
        if (ModConfig.airBrakeEnabled && player.input != null && player.input.keyPresses.shift()) {
            Vec3 dm = player.getDeltaMovement();
            double nx = Math.abs(dm.x) < 0.06 ? 0.0 : dm.x * 0.18;
            double ny = Math.abs(dm.y) < 0.05 ? 0.0 : dm.y * 0.18;
            double nz = Math.abs(dm.z) < 0.06 ? 0.0 : dm.z * 0.18;
            original.call(entity, new Vec3(nx, ny, nz));
            return;
        }

        if (!ModConfig.uncapFireworkSpeed) {
            original.call(entity, vanillaNewDelta);
            return;
        }

        original.call(entity, computeCustomVelocity(player));
    }

    @Unique
    private static Vec3 computeCustomVelocity(LocalPlayer player) {
        Vec3 look = player.getLookAngle();
        Vec3 delta = player.getDeltaMovement();

        double forward = delta.dot(look);
        Vec3 lateral = delta.subtract(look.scale(forward));
        double newForward;

        if (ModConfig.maxFireworkSpeedBps <= 0) {
            newForward = forward < 1.5
                    ? forward + 0.1 + (1.5 - forward) * 0.5
                    : forward + 0.1;
        } else {
            double targetBpt = ModConfig.maxFireworkSpeedBps / 20.0;
            if (ModConfig.maxFireworkSpeedBps > 33 && forward >= targetBpt) {
                newForward = forward;
            } else {
                newForward = forward * 0.5 + targetBpt * 0.5101;
            }
        }

        return lateral.scale(0.5).add(look.scale(newForward));
    }
}
