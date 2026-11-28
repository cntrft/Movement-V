package org.lavaelytraunfix.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.MovementFeatures;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {

    @Inject(method = "aiStep", at = @At("TAIL"))
    private void onAiStepTail(CallbackInfo ci) {
        MovementFeatures.onAiStepTail((LocalPlayer) (Object) this);
    }

    @Inject(method = "sendPosition", at = @At("HEAD"), cancellable = true)
    private void handlePacketEngine(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;

        if (LavaSpoofState.lastLevel != player.level() || !player.isAlive()) {
            LavaSpoofState.lastLevel = player.level();
            LavaSpoofState.reset();
            LavaSpoofState.resetNoHungerTracking();
            MovementFeatures.resetCounters();
        }

        // Трекеры NoHunger (защитная пауза при приземлении на элитрах)
        if (player.isFallFlying()) {
            LavaSpoofState.elytraLandGraceTicks = 12;
            LavaSpoofState.spoofedFallAccum = 0.0;
        } else if (LavaSpoofState.elytraLandGraceTicks > 0) {
            LavaSpoofState.elytraLandGraceTicks--;
        }

        double curY = player.getY();
        if (!Double.isNaN(LavaSpoofState.lastTrackedY)) {
            double dy = curY - LavaSpoofState.lastTrackedY;
            if (player.isInWater() || player.isInLava() || player.onClimbable()
                    || player.isPassenger() || player.getAbilities().flying || player.isFallFlying()) {
                LavaSpoofState.spoofedFallAccum = 0.0;
            } else if (dy < 0.0) {
                LavaSpoofState.spoofedFallAccum += (-dy);
            }
        }
        LavaSpoofState.lastTrackedY = curY;

        boolean jumpPressed = LavaSpoofState.jumpPressedThisTick;
        LavaSpoofState.jumpPressedThisTick = false;

        // Запуск подмены в воде или лаве по одному нажатию пробела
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

            if (ModConfig.lavaSpoofEnabled && inLava) {
                List<Vec3> path = LavaSpoofState.findDeepEscapePath(player);
                if (path != null && !path.isEmpty()) {
                    LavaSpoofState.startDeepSpoof(player.level(), player.position(), path);
                    holdPlayerAt(player, LavaSpoofState.startPos);
                    ci.cancel();
                }
            }
            return;
        }

        switch (LavaSpoofState.phase) {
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

            case DIRECT_CLIP -> {
                if (LavaSpoofState.waitTicks > 0) {
                    holdPlayerAt(player, LavaSpoofState.lastSentPos);
                    LavaSpoofState.waitTicks--;
                    ci.cancel();
                    return;
                }

                Vec3 next = LavaSpoofState.path.get(LavaSpoofState.stepIndex);
                boolean usedBurst = sendMoveStep(player, LavaSpoofState.lastSentPos, next);
                LavaSpoofState.lastSentPos = next;
                player.setPos(next.x, next.y, next.z);
                player.setDeltaMovement(Vec3.ZERO);
                player.resetFallDistance();
                LavaSpoofState.stepIndex++;

                if (LavaSpoofState.stepIndex >= LavaSpoofState.path.size()) {
                    LavaSpoofState.reset();
                } else if (usedBurst) {
                    LavaSpoofState.waitTicks = 1;
                }
                ci.cancel();
            }

            case GOING_OUT -> {
                if (player.isFallFlying() || isTeleportedAway(player)) {
                    LavaSpoofState.reset();
                    return;
                }
                holdPlayerAt(player, LavaSpoofState.startPos);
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
                if (player.isFallFlying() || isTeleportedAway(player)) {
                    LavaSpoofState.reset();
                    return;
                }
                holdPlayerAt(player, LavaSpoofState.startPos);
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

                LavaSpoofState.phase = LavaSpoofState.Phase.POST_START_WAIT;
                LavaSpoofState.waitTicks = 1;
                ci.cancel();
            }

            case POST_START_WAIT -> {
                if (isTeleportedAway(player)) {
                    LavaSpoofState.reset();
                    return;
                }
                holdPlayerAt(player, LavaSpoofState.startPos);
                if (LavaSpoofState.waitTicks > 0) {
                    LavaSpoofState.waitTicks--;
                    ci.cancel();
                    return;
                }

                LavaSpoofState.phase = LavaSpoofState.Phase.RETURNING;
                LavaSpoofState.stepIndex = LavaSpoofState.path.size() - 2;
                LavaSpoofState.waitTicks = 0;
                ci.cancel();
            }

            case RETURNING -> {
                if (isTeleportedAway(player)) {
                    LavaSpoofState.reset();
                    return;
                }
                holdPlayerAt(player, LavaSpoofState.startPos);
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
                if (LavaSpoofState.waitTicks > 0) {
                    holdPlayerAt(player, LavaSpoofState.startPos);
                    LavaSpoofState.waitTicks--;
                    ci.cancel();
                    return;
                }

                Vec3 launchPos = liftOffFloorIfNeeded(player, LavaSpoofState.startPos);
                player.setPos(launchPos.x, launchPos.y, launchPos.z);
                player.setOnGround(false);
                player.resetFallDistance();
                if (!player.isFallFlying()) {
                    player.startFallFlying();
                }

                Vec3 look = player.getLookAngle();
                player.setDeltaMovement(look.x * 0.25, Math.max(0.18, look.y * 0.25), look.z * 0.25);
                sendPos(player, launchPos);

                LavaSpoofState.reset();
                ci.cancel();
            }

            default -> LavaSpoofState.reset();
        }
    }

    @Inject(method = "sendPosition", at = @At("TAIL"))
    private void afterSendPosition(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;
        LavaSpoofState.wasOnGround = player.onGround();
    }

    @Unique
    private static boolean isTeleportedAway(LocalPlayer player) {
        return player.position().distanceToSqr(LavaSpoofState.startPos) > 2.25;
    }

    @Unique
    private static Vec3 liftOffFloorIfNeeded(LocalPlayer player, Vec3 pos) {
        AABB base = player.getBoundingBox().move(
                pos.x - player.getX(),
                pos.y - player.getY(),
                pos.z - player.getZ()
        );
        if (!player.level().noCollision(player, base.move(0.0, -0.08, 0.0))) {
            if (player.level().noCollision(player, base.move(0.0, 0.3, 0.0))) {
                return new Vec3(pos.x, pos.y + 0.3, pos.z);
            }
        }
        return pos;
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
        int statusPackets;
        if (distSq <= 72.25) {
            statusPackets = 0;
        } else if (distSq <= 156.25) {
            statusPackets = 1;
        } else if (distSq <= 240.25) {
            statusPackets = 2;
        } else {
            statusPackets = 3;
        }

        for (int i = 0; i < statusPackets; i++) {
            player.connection.send(new ServerboundMovePlayerPacket.StatusOnly(false, false));
        }
        sendPos(player, to);
        return statusPackets > 0;
    }
}
