package org.lavaelytraunfix.mixin;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.LavaSpoofState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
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

        if (!player.isAlive()
                || (LavaSpoofState.phase != LavaSpoofState.Phase.RETURNING && player.isFallFlying())) {
            LavaSpoofState.reset();
            return;
        }

        if (LavaSpoofState.waitTicks > 0) {
            LavaSpoofState.waitTicks--;
            ci.cancel();
            return;
        }

        switch (LavaSpoofState.phase) {
            case GOING_OUT -> {
                Vec3 next = LavaSpoofState.path.get(LavaSpoofState.stepIndex);
                int statusUsed = sendBurstMove(player, LavaSpoofState.lastSentPos, next);
                LavaSpoofState.lastSentPos = next;
                LavaSpoofState.stepIndex++;

                if (LavaSpoofState.stepIndex >= LavaSpoofState.path.size()) {
                    // Удерживаем серверную позицию в воздухе 2 тика (при высоком пинге можно поднять до 3)
                    LavaSpoofState.phase = LavaSpoofState.Phase.HOLDING;
                    LavaSpoofState.waitTicks = 3;
                } else if (statusUsed > 0) {
                    // Пауза 1 тик между многопакетными прыжками, чтобы не превысить лимит 5 пакетов/тик
                    LavaSpoofState.waitTicks = 1;
                }
                ci.cancel();
            }

            case HOLDING -> {
                player.connection.send(new ServerboundPlayerCommandPacket(
                        player,
                        ServerboundPlayerCommandPacket.Action.START_FALL_FLYING
                ));
                player.startFallFlying();

                LavaSpoofState.phase = LavaSpoofState.Phase.RETURNING;
                LavaSpoofState.stepIndex = LavaSpoofState.path.size() - 2;
                doReturnStep(player);
                ci.cancel();
            }

            case RETURNING -> {
                doReturnStep(player);
                ci.cancel();
            }

            default -> LavaSpoofState.reset();
        }
    }

    @Unique
    private static void doReturnStep(LocalPlayer player) {
        Vec3 target = LavaSpoofState.stepIndex >= 0
                ? LavaSpoofState.path.get(LavaSpoofState.stepIndex)
                : LavaSpoofState.startPos;

        int statusUsed = sendBurstMove(player, LavaSpoofState.lastSentPos, target);
        LavaSpoofState.lastSentPos = target;
        LavaSpoofState.stepIndex--;

        if (LavaSpoofState.stepIndex < -1) {
            LavaSpoofState.reset();
        } else if (statusUsed > 0) {
            LavaSpoofState.waitTicks = 1;
        }
    }

    @Unique
    private static int sendBurstMove(LocalPlayer player, Vec3 from, Vec3 to) {
        double distSq = from.distanceToSqr(to);
        int neededPackets = (int) Math.ceil(distSq / 85.0);
        int statusPackets = Math.max(0, Math.min(4, neededPackets - 1));

        for (int i = 0; i < statusPackets; i++) {
            player.connection.send(new ServerboundMovePlayerPacket.StatusOnly(false, false));
        }
        player.connection.send(new ServerboundMovePlayerPacket.Pos(to.x, to.y, to.z, false, false));
        return statusPackets;
    }
}
