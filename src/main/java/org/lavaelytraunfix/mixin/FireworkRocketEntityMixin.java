package org.lavaelytraunfix.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.FireworkHyperSpeed;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.RocketExtender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FireworkRocketEntity.class)
public abstract class FireworkRocketEntityMixin {

    @Shadow
    private int life;

    @Inject(method = "tick", at = @At("HEAD"), require = 0)
    private void extendTrackedRocketLife(CallbackInfo ci) {
        if (RocketExtender.isTrackedRocket((FireworkRocketEntity) (Object) this)) {
            this.life = 0;
        }
    }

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

        // GrimAC 2.3.75 Firework HyperSpeed & Control (EXP-09):
        // При активном контроле сохраняем чистую clientVelocity, а точный шаг применяем перед travel()
        if (FireworkHyperSpeed.onRocketTick(player)) {
            original.call(entity, player.getDeltaMovement());
            return;
        }

        // При зажатом Shift отключаем тягу фейерверка, чтобы MovementFeatures плавно гасил скорость
        if (ModConfig.airBrakeEnabled && player.input != null && player.input.keyPresses.shift()) {
            original.call(entity, player.getDeltaMovement());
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
