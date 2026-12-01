package org.lavaelytraunfix.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.lavaelytraunfix.RocketExtender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {

    @Inject(method = "removeEntity", at = @At("HEAD"), cancellable = true, require = 0)
    private void onRemoveEntity(int entityId, Entity.RemovalReason reason, CallbackInfo ci) {
        if (RocketExtender.shouldCancelRemoveEntity(entityId)) {
            ci.cancel();
        }
    }
}
