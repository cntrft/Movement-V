package org.lavaelytraunfix.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import org.lavaelytraunfix.core.PacketRateLimiter;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.AirFreezeState;
import org.lavaelytraunfix.BlinkState;
import org.lavaelytraunfix.ChatCommands;
import org.lavaelytraunfix.GrimModules;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.MovementFeatures;
import org.lavaelytraunfix.RocketExtender;
import org.lavaelytraunfix.StriderPigFly;
import org.lavaelytraunfix.UtilityModules;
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
        if (LavaSpoofState.sendingInternalPacket) {
            return;
        }

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !player.isAlive()) {
            if (BlinkState.active) BlinkState.abort();
            if (AirFreezeState.active) AirFreezeState.disable();
            return;
        }

        // XCarry: отменяем пакет закрытия собственного инвентаря (containerId == 0)
        if (ModConfig.xCarryEnabled
                && packet instanceof ServerboundContainerClosePacket
                && player.containerMenu == player.inventoryMenu) {
            ci.cancel();
            return;
        }

        RocketExtender.onOutgoingPacket(packet);
        if (UtilityModules.onChorusOutgoing(packet)) {
            ci.cancel();
            return;
        }

        if (PacketRateLimiter.shouldCancelPacket(packet)) {
            ci.cancel();
            return;
        }

        if (LavaSpoofState.isActive()) {
            return;
        }

        // Strider/Pig Fly (EXP-02): на dummy-тиках отменяем VEHICLE_MOVE, оставляя PLAYER_ROTATION и CLIENT_TICK_END
        if (StriderPigFly.shouldCancelOutgoing(packet)) {
            ci.cancel();
            return;
        }

        // Grim Velocity 2.3.71: отслеживание кликов/Pong и заморозка Pos-пакетов (PosRot понижаем до Rot, чтобы pitch=90° дошёл до сервера)
        if (GrimModules.onVelocity2371Outgoing(packet)) {
            if (packet instanceof ServerboundMovePlayerPacket.PosRot pr) {
                LavaSpoofState.sendingInternalPacket = true;
                try {
                    this.send(new ServerboundMovePlayerPacket.Rot(
                            pr.getYRot(0.0F), pr.getXRot(0.0F), pr.isOnGround(), pr.horizontalCollision()
                    ));
                    GrimModules.markVel2371RotSentThisTick();
                } finally {
                    LavaSpoofState.sendingInternalPacket = false;
                }
            }
            ci.cancel();
            return;
        }

        // Grim Velocity (GRIM_SKIP): тихий тик без пакета позиции
        if (GrimModules.isVelocityGrimSkipActive()
                && GrimModules.grimVelocityFreezeTicks > 0
                && packet instanceof ServerboundMovePlayerPacket) {
            ci.cancel();
            return;
        }

        // Air Freeze: полностью замораживаем пакеты движения
        if (AirFreezeState.active) {
            if (!ModConfig.airFreezeEnabled || ModConfig.antiMovedWronglyEnabled) {
                AirFreezeState.disable();
            } else if (packet instanceof ServerboundMovePlayerPacket) {
                ci.cancel();
                return;
            }
        }

        // Blink: копим пакеты движения в буфер (и сохраняем строгий порядок FIFO во время пошагового сброса)
        if (BlinkState.active) {
            if (!ModConfig.blinkEnabled || ModConfig.antiMovedWronglyEnabled) {
                BlinkState.flush(player);
            } else if (packet instanceof ServerboundMovePlayerPacket move) {
                BlinkState.enqueue(move);
                ci.cancel();
                if (BlinkState.QUEUE.size() >= BlinkState.MAX_QUEUED_PACKETS) {
                    BlinkState.flush(player);
                    ChatCommands.sendChat("§b[VVVariousTweaks] §eБлинк: достигнут лимит 400 пакетов, выполнен сброс.");
                }
                return;
            }
        } else if (BlinkState.isFlushing() && packet instanceof ServerboundMovePlayerPacket move) {
            BlinkState.enqueue(move);
            ci.cancel();
            return;
        }

        // 0. Синхронизация углов в ServerboundUseItemPacket с актуальным углом этого тика (GrimAC 2.3.75 BadPacketsJ — строгое !=)
        if (packet instanceof ServerboundUseItemPacket usePkt && RotationManager.isRotating()) {
            float yaw = RotationManager.getEffectiveYaw();
            float pitch = RotationManager.getEffectivePitch();
            if (!Float.isNaN(yaw) && !Float.isNaN(pitch)
                    && (usePkt.yRot() != yaw || usePkt.xRot() != pitch)) {
                LavaSpoofState.sendingInternalPacket = true;
                try {
                    this.send(new ServerboundUseItemPacket(usePkt.hand(), usePkt.sequence(), yaw, pitch));
                } finally {
                    LavaSpoofState.sendingInternalPacket = false;
                }
                ci.cancel();
                return;
            }
        }

        // 1. Максимальный прыжок лошади / маунта
        if (ModConfig.maxHorseJumpEnabled
                && packet instanceof ServerboundPlayerCommandPacket cmd
                && cmd.getAction() == ServerboundPlayerCommandPacket.Action.START_RIDING_JUMP
                && cmd.getData() < 100) {
            LavaSpoofState.sendingInternalPacket = true;
            try {
                this.send(new ServerboundPlayerCommandPacket(
                        player,
                        ServerboundPlayerCommandPacket.Action.START_RIDING_JUMP,
                        100
                ));
            } finally {
                LavaSpoofState.sendingInternalPacket = false;
            }
            ci.cancel();
            return;
        }

        // 2. Отмена START_SPRINTING для NoHunger
        if (ModConfig.noHungerEnabled
                && packet instanceof ServerboundPlayerCommandPacket cmd
                && cmd.getAction() == ServerboundPlayerCommandPacket.Action.START_SPRINTING) {
            ci.cancel();
            return;
        }

        if (!(packet instanceof ServerboundMovePlayerPacket move)) {
            return;
        }

        // 3. NoFall (вне GrimAC; в режиме GrimAC используется NoFallGrim2371 в LocalPlayerMixin)
        if (ModConfig.noFallEnabled
                && ModConfig.noFallMode == 0
                && !move.isOnGround()
                && !player.isFallFlying()
                && !player.isInWater()
                && !player.isInLava()
                && !player.onClimbable()
                && !player.isPassenger()
                && !player.getAbilities().flying
                && player.getDeltaMovement().y < -0.1
                && player.fallDistance > 2.0F) {
            LavaSpoofState.sendingInternalPacket = true;
            try {
                this.send(withOnGround(move, true));
            } finally {
                LavaSpoofState.sendingInternalPacket = false;
            }
            ci.cancel();
            return;
        }

        // 4. Безопасный NoHunger
        if (ModConfig.noHungerEnabled && move.isOnGround()) {
            if (player.isFallFlying()
                    || LavaSpoofState.elytraLandGraceTicks > 0
                    || MovementFeatures.isElytraBouncing(player)
                    || player.isInWater()
                    || player.isInLava()
                    || player.onClimbable()
                    || player.isPassenger()
                    || player.getAbilities().flying
                    || player.fallDistance >= 2.0F) {
                LavaSpoofState.spoofedFallAccum = 0.0;
                return;
            }

            if (!LavaSpoofState.wasOnGround || LavaSpoofState.spoofedFallAccum >= 1.5) {
                LavaSpoofState.spoofedFallAccum = 0.0;
                if (ModConfig.moveFixEnabled) {
                    // Под GrimAC 2.3.75 TickTimer нельзя слать второй MovePlayerPacket в том же тике
                    return;
                }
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

            LavaSpoofState.sendingInternalPacket = true;
            try {
                this.send(withOnGround(move, false));
            } finally {
                LavaSpoofState.sendingInternalPacket = false;
            }
            ci.cancel();
        }
    }

    @Unique
    private static ServerboundMovePlayerPacket withOnGround(ServerboundMovePlayerPacket p, boolean onGround) {
        boolean hCol = p.horizontalCollision();
        if (p instanceof ServerboundMovePlayerPacket.PosRot) {
            return new ServerboundMovePlayerPacket.PosRot(
                    p.getX(0.0), p.getY(0.0), p.getZ(0.0),
                    p.getYRot(0.0F), p.getXRot(0.0F),
                    onGround, hCol
            );
        }
        if (p instanceof ServerboundMovePlayerPacket.Pos) {
            return new ServerboundMovePlayerPacket.Pos(
                    p.getX(0.0), p.getY(0.0), p.getZ(0.0),
                    onGround, hCol
            );
        }
        if (p instanceof ServerboundMovePlayerPacket.Rot) {
            return new ServerboundMovePlayerPacket.Rot(
                    p.getYRot(0.0F), p.getXRot(0.0F),
                    onGround, hCol
            );
        }
        return new ServerboundMovePlayerPacket.StatusOnly(onGround, hCol);
    }
}
