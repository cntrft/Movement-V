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
    private void uncapFireworkVelocity(
            LivingEntity entity, Vec3 vanillaNewDelta, Operation<Void> original
    ) {
        if (!(entity instanceof LocalPlayer player)
                || !player.isFallFlying()
                || !ModConfig.uncapFireworkSpeed) {
            original.call(entity, vanillaNewDelta);
            return;
        }

        original.call(entity, computeBoostedVelocity(player));
    }

    @Unique
    private static Vec3 computeBoostedVelocity(LocalPlayer player) {
        Vec3 look = player.getLookAngle();
        Vec3 delta = player.getDeltaMovement();

        double forward = delta.dot(look);
        Vec3 lateral = delta.subtract(look.scale(forward));
        double newForward;

        if (ModConfig.maxFireworkSpeedBps <= 0) {
            // Без лимита: быстрый разгон до 30 бл/с, дальше чистое ускорение без торможения
            newForward = forward < 1.5
                    ? forward + 0.1 + (1.5 - forward) * 0.5
                    : forward + 0.1;
        } else {
            double targetBpt = ModConfig.maxFireworkSpeedBps / 20.0;
            if (forward >= targetBpt) {
                // Если уже летите быстрее (например, в пике) — фейерверк не тормозит
                newForward = forward;
            } else {
                // Компенсация сопротивления воздуха (0.99), чтобы выйти ровно на 50 / 60 / 75 бл/с
                double d = 2.0 * (targetBpt * 0.5101 - 0.1);
                newForward = forward + 0.1 + (d - forward) * 0.5;
            }
        }

        return lateral.scale(0.5).add(look.scale(newForward));
    }
}
