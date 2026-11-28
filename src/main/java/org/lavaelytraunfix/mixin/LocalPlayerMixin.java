package org.lavaelytraunfix.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.LavaSpoofState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {

    @Inject(method = "sendPosition", at = @At("HEAD"), cancellable = true)
    private void handleLiquidElytra(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;

        // Отслеживаем свежее нажатие прыжка (без спама при удержании)
        boolean jumpDown = player.input != null && player.input.keyPresses.jump();
        boolean jumpPressed = jumpDown && !LavaSpoofState.wasJumping;
        LavaSpoofState.wasJumping = jumpDown;

        // Запуск по одному нажатию пробела в воде или лаве
        if (!LavaSpoofState.isActive()) {
            if (!jumpPressed
                    || Minecraft.getInstance().gui.screen() != null
                    || player.isFallFlying()
                    || !LavaSpoofState.hasUsableElytra(player)) {
                return;
            }

            boolean inWater = player.isInWater();
            boolean inLava = player.isInLava();
            if (!inWater && !inLava) {
                return;
            }

            // Взгляд вперёд или вверх (< 25° вниз) на поверхности воды или лавы -> лёгкий взлёт вверх
            if (player.getXRot() < 25.0F) {
                Vec3 surfacePos = LavaSpoofState.findSurfaceTakeoffPos(player);
                if (surfacePos != null) {
                    LavaSpoofState.startSurfaceTakeoff(surfacePos);
                    holdPlayerAt(player, surfacePos);
                    sendPos(player, surfacePos);
                    ci.cancel();
                    return;
                }
            }

            // Глубоко в лаве, под потолком или взгляд вниз -> скрытый VClip-спуф внутри лавы
            if (inLava) {
                List<Vec3> path = LavaSpoofState.findDeepEscapePath(player);
                if (path != null && !path.isEmpty()) {
                    LavaSpoofState.startDeepSpoof(player.position(), path);
                    ci.cancel();
                }
            }
            return;
        }

        // Если игрок умер — сбрасываем состояние
        if (!player.isAlive()) {
            LavaSpoofState.reset();
            return;
        }

        switch (LavaSpoofState.phase) {
            // === РЕЖИМ 1: Лёгкий взлёт с поверхности воды и лавы ===
            case SURFACE_HOLD -> {
                holdPlayerAt(player, LavaSpoofState.surfaceTakeoffPos);
                if (LavaSpoofState.waitTicks > 0) {
                    LavaSpoofState.waitTicks--;
                    sendPos(player, LavaSpoofState.surfaceTakeoffPos);
                    ci.cancel();
                    return;
                }

                // Сервер уже сбросил статус воды/лавы — раскрываем элитры и даём стартовый импульс
                sendPos(player, LavaSpoofState.surfaceTakeoffPos);
                player.connection.send(new ServerboundPlayerCommandPacket(
                        player,
                        ServerboundPlayerCommandPacket.Action.START_FALL_FLYING
                ));
                player.startFallFlying();

                Vec3 look = player.getLookAngle();
                double launchY = Math.max(0.25, look.y * 0.55 + 0.22);
                player.setDeltaMovement(look.x * 0.65, launchY, look.z * 0.65);

                if (LavaSpoofState.findFireworkHand(player) != null) {
                    LavaSpoofState.phase = LavaSpoofState.Phase.FIREWORK_WAIT;
                } else {
                    LavaSpoofState.reset();
                }
                ci.cancel();
            }

            case FIREWORK_WAIT -> {
                // Через 1 тик после старта полёта запускаем 1 фейерверк, если он в руке
                if (player.isFallFlying()) {
                    InteractionHand hand = LavaSpoofState.findFireworkHand(player);
                    Minecraft mc = Minecraft.getInstance();
                    if (hand != null && mc.gameMode != null) {
                        mc.gameMode.useItem(player, hand);
                    }
                }
                LavaSpoofState.reset();
                // Не отменяем sendPosition — дальше игрок летит в обычном режиме
            }

            // === РЕЖИМ 2: Подмена пакетов в глубине лавы / под потолком ===
            case GOING_OUT -> {
                if (player.isFallFlying()) {
                    LavaSpoofState.reset();
                    return;
                }
                if (LavaSpoofState.waitTicks > 0) {
                    LavaSpoofState.waitTicks--;
                    ci.cancel();
                    return;
                }

                Vec3 next = LavaSpoofState.path.get(LavaSpoofState.stepIndex);
                int statusUsed = sendBurstMove(player, LavaSpoofState.lastSentPos, next);
                LavaSpoofState.lastSentPos = next;
                LavaSpoofState.stepIndex++;

                if (LavaSpoofState.stepIndex >= LavaSpoofState.path.size()) {
                    LavaSpoofState.phase = LavaSpoofState.Phase.HOLDING;
                    LavaSpoofState.waitTicks = LavaSpoofState.HOLD_TICKS;
                } else if (statusUsed > 0) {
                    LavaSpoofState.waitTicks = 1;
                }
                ci.cancel();
            }

            case HOLDING -> {
                if (player.isFallFlying()) {
                    LavaSpoofState.reset();
                    return;
                }
                // Каждый тик подтверждаем позицию в воздухе, чтобы сервер не терял состояние
                sendPos(player, LavaSpoofState.lastSentPos);
                if (LavaSpoofState.waitTicks > 0) {
                    LavaSpoofState.waitTicks--;
                    ci.cancel();
                    return;
                }

                player.connection.send(new ServerboundPlayerCommandPacket(
                        player,
                        ServerboundPlayerCommandPacket.Action.START_FALL_FLYING
                ));
                player.startFallFlying();

                // Даём серверу 1 чистый тик в воздухе с включёнными элитрами перед возвратом
                LavaSpoofState.phase = LavaSpoofState.Phase.POST_START_WAIT;
                ci.cancel();
            }

            case POST_START_WAIT -> {
                sendPos(player, LavaSpoofState.lastSentPos);
                LavaSpoofState.phase = LavaSpoofState.Phase.RETURNING;
                LavaSpoofState.stepIndex = LavaSpoofState.path.size() - 2;
                ci.cancel();
            }

            case RETURNING -> {
                if (LavaSpoofState.waitTicks > 0) {
                    LavaSpoofState.waitTicks--;
                    ci.cancel();
                    return;
                }

                Vec3 target = LavaSpoofState.stepIndex >= 0
                        ? LavaSpoofState.path.get(LavaSpoofState.stepIndex)
                        : LavaSpoofState.startPos;

                int statusUsed = sendBurstMove(player, LavaSpoofState.lastSentPos, target);
                LavaSpoofState.lastSentPos = target;
                LavaSpoofState.stepIndex--;

                if (LavaSpoofState.stepIndex < -1) {
                    LavaSpoofState.phase = LavaSpoofState.Phase.FINAL_SYNC;
                } else if (statusUsed > 0) {
                    LavaSpoofState.waitTicks = 1;
                }
                ci.cancel();
            }

            case FINAL_SYNC -> {
                // Синхронизируем сервер с актуальными координатами клиента в лаве
                sendPos(player, player.position());
                LavaSpoofState.reset();
                ci.cancel();
            }

            default -> LavaSpoofState.reset();
        }
    }

    @Unique
    private static void holdPlayerAt(LocalPlayer player, Vec3 pos) {
        player.setPos(pos.x, pos.y, pos.z);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    @Unique
    private static void sendPos(LocalPlayer player, Vec3 pos) {
        player.connection.send(new ServerboundMovePlayerPacket.Pos(pos.x, pos.y, pos.z, false, false));
    }

    @Unique
    private static int sendBurstMove(LocalPlayer player, Vec3 from, Vec3 to) {
        double distSq = from.distanceToSqr(to);
        int neededPackets = (int) Math.ceil(distSq / 85.0);
        int statusPackets = Math.max(0, Math.min(4, neededPackets - 1));

        for (int i = 0; i < statusPackets; i++) {
            player.connection.send(new ServerboundMovePlayerPacket.StatusOnly(false, false));
        }
        sendPos(player, to);
        return statusPackets;
    }
}
