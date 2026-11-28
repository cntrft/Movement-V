package org.lavaelytraunfix.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;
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

        // Автосброс при смене мира или смерти
        if (LavaSpoofState.isActive()
                && (!player.isAlive() || LavaSpoofState.activeLevel != player.level())) {
            LavaSpoofState.reset();
        }

        boolean jumpDown = player.input != null && player.input.keyPresses.jump();
        boolean jumpPressed = jumpDown && !LavaSpoofState.wasJumping;
        LavaSpoofState.wasJumping = jumpDown;

        // Запуск по одному нажатию пробела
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

            // Режим 1: Лёгкий взлёт с поверхности воды или лавы
            if (ModConfig.surfaceTakeoffEnabled && player.getXRot() < 25.0F) {
                Vec3 surfacePos = LavaSpoofState.findSurfaceTakeoffPos(player);
                if (surfacePos != null) {
                    LavaSpoofState.startSurfaceTakeoff(player.level(), surfacePos);
                    holdPlayerAt(player, surfacePos);
                    sendPos(player, surfacePos);
                    ci.cancel();
                    return;
                }
            }

            // Режим 2: Глубокая лава / под потолком / взгляд вниз -> VClip-спуф
            if (ModConfig.lavaSpoofEnabled && inLava) {
                List<Vec3> path = LavaSpoofState.findDeepEscapePath(player);
                if (path != null && !path.isEmpty()) {
                    LavaSpoofState.startDeepSpoof(player.level(), player.position(), path);
                    ci.cancel();
                }
            }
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

                sendPos(player, LavaSpoofState.surfaceTakeoffPos);
                player.connection.send(new ServerboundPlayerCommandPacket(
                        player,
                        ServerboundPlayerCommandPacket.Action.START_FALL_FLYING
                ));
                player.setOnGround(false);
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
                if (player.isFallFlying()) {
                    InteractionHand hand = LavaSpoofState.findFireworkHand(player);
                    Minecraft mc = Minecraft.getInstance();
                    if (hand != null && mc.gameMode != null) {
                        mc.gameMode.useItem(player, hand);
                    }
                }
                LavaSpoofState.reset();
            }

            // === РЕЖИМ 2: Подмена пакетов в глубине лавы ===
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
                boolean usedBurst = sendMoveStep(player, LavaSpoofState.lastSentPos, next);
                LavaSpoofState.lastSentPos = next;
                LavaSpoofState.stepIndex++;

                if (LavaSpoofState.stepIndex >= LavaSpoofState.path.size()) {
                    LavaSpoofState.phase = LavaSpoofState.Phase.HOLDING;
                    LavaSpoofState.waitTicks = ModConfig.holdTicks;
                } else if (usedBurst) {
                    LavaSpoofState.waitTicks = 1;
                }
                ci.cancel();
            }

            case HOLDING -> {
                if (player.isFallFlying()) {
                    LavaSpoofState.reset();
                    return;
                }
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
                forceClientGlide(player);

                LavaSpoofState.phase = LavaSpoofState.Phase.POST_START_WAIT;
                ci.cancel();
            }

            case POST_START_WAIT -> {
                forceClientGlide(player);
                LavaSpoofState.phase = LavaSpoofState.Phase.RETURNING;
                LavaSpoofState.stepIndex = LavaSpoofState.path.size() - 2;
                LavaSpoofState.waitTicks = 0;
                ci.cancel();
            }

            case RETURNING -> {
                forceClientGlide(player);
                if (LavaSpoofState.waitTicks > 0) {
                    LavaSpoofState.waitTicks--;
                    ci.cancel();
                    return;
                }

                Vec3 target = LavaSpoofState.stepIndex >= 0
                        ? LavaSpoofState.path.get(LavaSpoofState.stepIndex)
                        : LavaSpoofState.startPos;

                boolean usedBurst = sendMoveStep(player, LavaSpoofState.lastSentPos, target);
                LavaSpoofState.lastSentPos = target;
                LavaSpoofState.stepIndex--;

                if (LavaSpoofState.stepIndex < -1) {
                    LavaSpoofState.phase = LavaSpoofState.Phase.FINAL_SYNC;
                    LavaSpoofState.waitTicks = usedBurst ? 1 : 0;
                } else if (usedBurst) {
                    LavaSpoofState.waitTicks = 1;
                }
                ci.cancel();
            }

            case FINAL_SYNC -> {
                forceClientGlide(player);
                if (LavaSpoofState.waitTicks > 0) {
                    LavaSpoofState.waitTicks--;
                    ci.cancel();
                    return;
                }
                sendPos(player, player.position());
                LavaSpoofState.reset();
                ci.cancel();
            }

            default -> LavaSpoofState.reset();
        }
    }

    @Unique
    private static void forceClientGlide(LocalPlayer player) {
        if (player.onGround()) {
            player.setOnGround(false);
            Vec3 dm = player.getDeltaMovement();
            player.setDeltaMovement(dm.x, Math.max(dm.y, 0.12), dm.z);
        }
        if (!player.isFallFlying()) {
            player.startFallFlying();
        }
    }

    @Unique
    private static void holdPlayerAt(LocalPlayer player, Vec3 pos) {
        player.setPos(pos.x, pos.y, pos.z);
        player.setOnGround(false);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    @Unique
    private static void sendPos(LocalPlayer player, Vec3 pos) {
        player.connection.send(new ServerboundMovePlayerPacket.Pos(pos.x, pos.y, pos.z, false, false));
    }

    @Unique
    private static boolean sendMoveStep(LocalPlayer player, Vec3 from, Vec3 to) {
        double distSq = from.distanceToSqr(to);
        if (distSq <= 72.25) {
            sendPos(player, to);
            return false;
        }
        for (int i = 0; i < 4; i++) {
            player.connection.send(new ServerboundMovePlayerPacket.StatusOnly(false, false));
        }
        sendPos(player, to);
        return true;
    }
}
