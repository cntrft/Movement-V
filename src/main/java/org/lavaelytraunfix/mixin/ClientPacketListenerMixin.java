package org.lavaelytraunfix.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.ChatCommands;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    @Unique
    private Vec3 mv$savedMotionVelocity = null;
    @Unique
    private Vec3 mv$savedExplosionVelocity = null;

    @Inject(method = "sendChat", at = @At("HEAD"), cancellable = true)
    private void interceptClientCommands(String message, CallbackInfo ci) {
        if (ChatCommands.handle(message)) {
            ci.cancel();
        }
    }

    @Inject(method = "handleSetEntityMotion", at = @At("HEAD"))
    private void beforeEntityMotion(ClientboundSetEntityMotionPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread() || !ModConfig.antiVelocityEnabled || ModConfig.velocityPercent >= 100) {
            return;
        }
        LocalPlayer player = mc.player;
        if (player != null) {
            this.mv$savedMotionVelocity = player.getDeltaMovement();
        }
    }

    @Inject(method = "handleSetEntityMotion", at = @At("TAIL"))
    private void afterEntityMotion(ClientboundSetEntityMotionPacket packet, CallbackInfo ci) {
        if (this.mv$savedMotionVelocity == null) {
            return;
        }
        Vec3 before = this.mv$savedMotionVelocity;
        this.mv$savedMotionVelocity = null;

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !ModConfig.antiVelocityEnabled) {
            return;
        }
        Vec3 after = player.getDeltaMovement();
        if (after == before) {
            return;
        }
        if (ModConfig.velocityPercent <= 0) {
            player.setDeltaMovement(before);
        } else {
            double factor = ModConfig.velocityPercent / 100.0;
            player.setDeltaMovement(before.add(after.subtract(before).scale(factor)));
        }
    }

    @Inject(method = "handleExplosion", at = @At("HEAD"))
    private void beforeExplosion(ClientboundExplodePacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread() || !ModConfig.antiVelocityEnabled || ModConfig.velocityPercent >= 100) {
            return;
        }
        LocalPlayer player = mc.player;
        if (player != null) {
            this.mv$savedExplosionVelocity = player.getDeltaMovement();
        }
    }

    @Inject(method = "handleExplosion", at = @At("TAIL"))
    private void afterExplosion(ClientboundExplodePacket packet, CallbackInfo ci) {
        if (this.mv$savedExplosionVelocity == null) {
            return;
        }
        Vec3 before = this.mv$savedExplosionVelocity;
        this.mv$savedExplosionVelocity = null;

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !ModConfig.antiVelocityEnabled) {
            return;
        }
        Vec3 after = player.getDeltaMovement();
        if (after == before) {
            return;
        }
        if (ModConfig.velocityPercent <= 0) {
            player.setDeltaMovement(before);
        } else {
            double factor = ModConfig.velocityPercent / 100.0;
            player.setDeltaMovement(before.add(after.subtract(before).scale(factor)));
        }
    }
}
