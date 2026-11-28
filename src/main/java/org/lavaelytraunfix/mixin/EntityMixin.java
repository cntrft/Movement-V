package org.lavaelytraunfix.mixin;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
public abstract class EntityMixin {

    @Inject(
            method = "push(Lnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void disableEntityPush(Entity other, CallbackInfo ci) {
        if (!ModConfig.noCollisionEnabled) {
            return;
        }
        if ((Object) this instanceof LocalPlayer || other instanceof LocalPlayer) {
            ci.cancel();
        }
    }
}
