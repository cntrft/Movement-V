package org.lavaelytraunfix.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class ClientCommonPacketListenerMixin {

    @Shadow
    public abstract void send(Packet<?> packet);

    @Inject(method = "send", at = @At("HEAD"), cancellable = true)
    private void onSendPacket(Packet<?> packet, CallbackInfo ci) {
        if (LavaSpoofState.sendingInternalPacket
                || !ModConfig.noHungerEnabled
                || LavaSpoofState.isActive()) {
            return;
        }

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !player.isAlive()) {
            return;
        }

        // 1. Отменяем только START_SPRINTING — сервер не тратит голод за бег
        if (packet instanceof ServerboundPlayerCommandPacket cmd
                && cmd.getAction() == ServerboundPlayerCommandPacket.Action.START_SPRINTING) {
            ci.cancel();
            return;
        }

        // 2. Безопасная подмена onGround = false (убирает трату голода от прыжков,
        // не мешает приземлению на элитрах и не накапливает урон от падения)
        if (packet instanceof ServerboundMovePlayerPacket move) {
            if (!move.isOnGround()) {
                return;
            }

            if (player.isFallFlying()
                    || LavaSpoofState.elytraLandGraceTicks > 0
                    || player.isInWater()
                    || player.isInLava()
                    || player.onClimbable()
                    || player.isPassenger()
                    || player.getAbilities().flying
                    || player.fallDistance >= 2.0F) {
                LavaSpoofState.spoofedFallAccum = 0.0;
                return;
            }

            // При касании земли после прыжка или спуска пропускаем реальный onGround = true
            // (сбрасывает fallDistance на сервере без урона), затем сразу ставим false при dy = 0
            if (!LavaSpoofState.wasOnGround || LavaSpoofState.spoofedFallAccum >= 1.5) {
                LavaSpoofState.spoofedFallAccum = 0.0;
                LavaSpoofState.sendingInternalPacket = true;
                try {
                    this.send(move);
                    this.send(new ServerboundMovePlayerPacket.StatusOnly(false, move.horizontalCollision()));
                } finally {
                    LavaSpoofState.sendingInternalPacket = false;
                }
                ci.cancel();
                return;
            }

            ServerboundMovePlayerPacket spoofed = withOnGroundFalse(move);
            LavaSpoofState.sendingInternalPacket = true;
            try {
                this.send(spoofed);
            } finally {
                LavaSpoofState.sendingInternalPacket = false;
            }
            ci.cancel();
        }
    }

    @Unique
    private static ServerboundMovePlayerPacket withOnGroundFalse(ServerboundMovePlayerPacket p) {
        boolean hCol = p.horizontalCollision();
        if (p instanceof ServerboundMovePlayerPacket.PosRot) {
            return new ServerboundMovePlayerPacket.PosRot(
                    p.getX(0.0), p.getY(0.0), p.getZ(0.0),
                    p.getYRot(0.0F), p.getXRot(0.0F),
                    false, hCol
            );
        }
        if (p instanceof ServerboundMovePlayerPacket.Pos) {
            return new ServerboundMovePlayerPacket.Pos(
                    p.getX(0.0), p.getY(0.0), p.getZ(0.0),
                    false, hCol
            );
        }
        if (p instanceof ServerboundMovePlayerPacket.Rot) {
            return new ServerboundMovePlayerPacket.Rot(
                    p.getYRot(0.0F), p.getXRot(0.0F),
                    false, hCol
            );
        }
        return new ServerboundMovePlayerPacket.StatusOnly(false, hCol);
    }
}
