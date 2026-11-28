package org.lavaelytraunfix.mixin;

import org.lavaelytraunfix.LavaSpoofState;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {

    @Inject(method = "sendPosition", at = @At("HEAD"), cancellable = true)
    private void handleLavaElytraSpoof(CallbackInfo ci) {
        if (!LavaSpoofState.isActive()) {
            return;
        }

        LocalPlayer player = (LocalPlayer) (Object) this;

        if (!player.isAlive() || player.isFallFlying()) {
            LavaSpoofState.reset();
            return;
        }

        LavaSpoofState.spoofTicks--;

        if (LavaSpoofState.spoofTicks > 0) {
            player.connection.send(new ServerboundMovePlayerPacket.Pos(
                    LavaSpoofState.spoofX,
                    LavaSpoofState.spoofY,
                    LavaSpoofState.spoofZ,
                    false,
                    false
            ));
            ci.cancel();
            return;
        }

        // Сервер уже считает игрока в воздухе: включаем элитры и возвращаемся в лаву
        player.connection.send(new ServerboundPlayerCommandPacket(
                player,
                ServerboundPlayerCommandPacket.Action.START_FALL_FLYING
        ));
        player.connection.send(new ServerboundMovePlayerPacket.Pos(
                player.getX(),
                player.getY(),
                player.getZ(),
                false,
                false
        ));
        player.startFallFlying();
        ci.cancel();
    }
}
