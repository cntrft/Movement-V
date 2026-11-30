package org.lavaelytraunfix.core;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.FreeCameraState;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;

import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Единый менеджер серверных ротаций (4.4.0):
 * - Приоритеты запросов (PearlPhase > Bedrock > Blocker > Surround > CrystalAura > SpeedMine > KillAura > GrimScaffold)
 * - GCD-квантование по чувствительности мыши
 * - Опциональная гуманизация (Nurik HumanAimSmoothing + RotationPatternAvoider):
 *   нелинейная кривая ускорения/торможения и микро-сдвиг для обхода детекторов линейных поворотов
 * - MoveFix (moveRelative + travel + ServerboundPlayerInputPacket) и JumpFix (jumpFromGround)
 * - Контроль фактически отправленных на сервер углов (lastSentYaw / lastSentPitch)
 */
public final class RotationManager {
    public static final int PRIO_PEARL_PHASE = 100;
    public static final int PRIO_BEDROCK = 90;
    public static final int PRIO_BLOCKER = 82;
    public static final int PRIO_SURROUND = 80;
    public static final int PRIO_CRYSTAL = 70;
    public static final int PRIO_MINE = 65;
    public static final int PRIO_AURA = 60;
    public static final int PRIO_SCAFFOLD = 50;

    private static String activeOwner = null;
    private static int activePriority = -1;
    private static float targetYaw = 0.0F;
    private static float targetPitch = 0.0F;
    private static int holdTicksLeft = 0;
    private static boolean requestInstant = false;

    private static boolean rotating = false;
    private static float currentYaw = 0.0F;
    private static float currentPitch = 0.0F;

    private static float lastSentYaw = 0.0F;
    private static float lastSentPitch = 0.0F;
    private static boolean hasSentRotation = false;

    // Анти-паттерн трекер последних дельт
    private static float prevDeltaYaw = 0.0F;
    private static float prevDeltaPitch = 0.0F;

    private RotationManager() {}

    public static void reset() {
        activeOwner = null;
        activePriority = -1;
        holdTicksLeft = 0;
        requestInstant = false;
        rotating = false;
        hasSentRotation = false;
        prevDeltaYaw = 0.0F;
        prevDeltaPitch = 0.0F;
    }

    public static void clearOwner(String owner) {
        if (owner != null && owner.equals(activeOwner)) {
            activeOwner = null;
            activePriority = -1;
            holdTicksLeft = 0;
        }
    }

    public static boolean request(
            String owner, int priority, float yaw, float pitch, int holdTicks, boolean instant
    ) {
        if (owner == null) return false;
        if (activeOwner != null && !activeOwner.equals(owner) && priority < activePriority && holdTicksLeft > 0) {
            return false;
        }
        activeOwner = owner;
        activePriority = priority;
        targetYaw = yaw;
        targetPitch = Mth.clamp(pitch, -90.0F, 90.0F);
        holdTicksLeft = Math.max(1, holdTicks);
        requestInstant = instant && !ModConfig.moveFixEnabled;
        return true;
    }

    public static void tick(LocalPlayer player) {
        if (player == null || !player.isAlive() || LavaSpoofState.isActive()) {
            reset();
            return;
        }

        if (!hasSentRotation) {
            lastSentYaw = player.getYRot();
            lastSentPitch = player.getXRot();
            currentYaw = lastSentYaw;
            currentPitch = lastSentPitch;
            hasSentRotation = true;
        }

        if (activeOwner == null || holdTicksLeft <= 0) {
            if (rotating) {
                float yawDiff = Mth.wrapDegrees(player.getYRot() - currentYaw);
                float pitchDiff = player.getXRot() - currentPitch;
                float returnStep = ModConfig.rotHumanizeEnabled
                        ? Math.max(18.0F, ModConfig.clamp(ModConfig.rotSmoothSpeed, 15, 90) * 0.9F)
                        : (ModConfig.moveFixEnabled ? 55.0F : 180.0F);
                if (Math.abs(yawDiff) <= returnStep && Math.abs(pitchDiff) <= returnStep) {
                    rotating = false;
                    currentYaw = player.getYRot();
                    currentPitch = player.getXRot();
                } else {
                    float nextYaw = currentYaw + computeStep(yawDiff, returnStep, false);
                    float nextPitch = Mth.clamp(currentPitch + computeStep(pitchDiff, returnStep * 0.85F, false), -90.0F, 90.0F);
                    applyGcdAndStore(nextYaw, nextPitch);
                }
            } else {
                currentYaw = player.getYRot();
                currentPitch = player.getXRot();
            }
            activeOwner = null;
            activePriority = -1;
            return;
        }

        holdTicksLeft--;
        if (!rotating) {
            currentYaw = lastSentYaw;
            currentPitch = lastSentPitch;
        }

        float yawDiff = Mth.wrapDegrees(targetYaw - currentYaw);
        float pitchDiff = targetPitch - currentPitch;

        boolean useHumanize = ModConfig.rotHumanizeEnabled && !requestInstant;
        float maxStep;
        if (requestInstant) {
            maxStep = 180.0F;
        } else if (useHumanize) {
            maxStep = ModConfig.clamp(ModConfig.rotSmoothSpeed, 15, 90);
        } else {
            maxStep = ModConfig.moveFixEnabled ? 48.0F : 120.0F;
        }

        float stepYaw = computeStep(yawDiff, maxStep, useHumanize);
        float stepPitch = computeStep(pitchDiff, useHumanize ? maxStep * 0.80F : maxStep, useHumanize);

        // Анти-паттерн: избегаем точного повторения одинаковой ненулевой дельты два тика подряд
        if (useHumanize) {
            float gcd = Math.max(0.05F, getMouseGcd());
            if (Math.abs(stepYaw) > gcd && Math.abs(stepYaw - prevDeltaYaw) < gcd * 0.5F) {
                stepYaw += (ThreadLocalRandom.current().nextBoolean() ? gcd : -gcd);
            }
            if (Math.abs(stepPitch) > gcd && Math.abs(stepPitch - prevDeltaPitch) < gcd * 0.5F) {
                stepPitch += (ThreadLocalRandom.current().nextBoolean() ? gcd : -gcd);
            }
        }

        float nextYaw = currentYaw + stepYaw;
        float nextPitch = Mth.clamp(currentPitch + stepPitch, -90.0F, 90.0F);

        applyGcdAndStore(nextYaw, nextPitch);
        prevDeltaYaw = currentYaw - lastSentYaw;
        prevDeltaPitch = currentPitch - lastSentPitch;
        rotating = true;
    }

    private static float computeStep(float diff, float maxStep, boolean humanize) {
        float abs = Math.abs(diff);
        if (abs <= 1.0e-3F) {
            return 0.0F;
        }
        if (!humanize) {
            return Mth.clamp(diff, -maxStep, maxStep);
        }
        // Нелинейное сглаживание: быстрый старт на большой дистанции, плавное доведение возле цели
        float norm = Mth.clamp(abs / Math.max(12.0F, maxStep), 0.0F, 1.0F);
        float ease = 0.35F + 0.65F * (float) Math.sin(norm * (Math.PI * 0.5));
        float jitter = 0.88F + ThreadLocalRandom.current().nextFloat() * 0.22F;
        float allowed = Math.max(2.0F, maxStep * ease * jitter);
        if (abs <= allowed) {
            return diff;
        }
        return Math.signum(diff) * allowed;
    }

    private static void applyGcdAndStore(float desiredYaw, float desiredPitch) {
        float gcd = getMouseGcd();
        if (gcd > 1.0e-5F) {
            float dYaw = desiredYaw - lastSentYaw;
            float dPitch = desiredPitch - lastSentPitch;
            float qYaw = Math.round(dYaw / gcd) * gcd;
            float qPitch = Math.round(dPitch / gcd) * gcd;
            currentYaw = lastSentYaw + qYaw;
            currentPitch = Mth.clamp(lastSentPitch + qPitch, -90.0F, 90.0F);
        } else {
            currentYaw = desiredYaw;
            currentPitch = Mth.clamp(desiredPitch, -90.0F, 90.0F);
        }
    }

    public static float getMouseGcd() {
        Minecraft mc = Minecraft.getInstance();
        double sens = 0.5;
        if (mc != null && mc.options != null) {
            try {
                sens = mc.options.sensitivity().get();
            } catch (Throwable ignored) {
            }
        }
        double f = sens * 0.6 + 0.2;
        return (float) (f * f * f * 1.2);
    }

    public static void onSentRotation(float yaw, float pitch) {
        lastSentYaw = yaw;
        lastSentPitch = pitch;
        hasSentRotation = true;
    }

    public static boolean isRotating() {
        return rotating;
    }

    public static float getCurrentYaw() {
        return currentYaw;
    }

    public static float getCurrentPitch() {
        return currentPitch;
    }

    public static float getLastSentYaw() {
        return lastSentYaw;
    }

    public static float getLastSentPitch() {
        return lastSentPitch;
    }

    public static boolean isMoveFixActive(LocalPlayer player) {
        return rotating
                && player != null
                && !player.isPassenger()
                && !player.isFallFlying()
                && ModConfig.moveFixEnabled;
    }

    public static int[] computeAdjustedWasd(LocalPlayer player) {
        if (player == null || player.input == null) {
            return new int[]{0, 0};
        }
        int f = (player.input.keyPresses.forward() ? 1 : 0) - (player.input.keyPresses.backward() ? 1 : 0);
        int s = (player.input.keyPresses.left() ? 1 : 0) - (player.input.keyPresses.right() ? 1 : 0);
        if (f == 0 && s == 0) {
            return new int[]{0, 0};
        }

        float moveYaw = FreeCameraState.isCameraRelativeMove(player) ? FreeCameraState.camYaw : player.getYRot();
        float deltaRad = (float) Math.toRadians(Mth.wrapDegrees(moveYaw - currentYaw));
        float cos = Mth.cos(deltaRad);
        float sin = Mth.sin(deltaRad);

        float rotS = s * cos - f * sin;
        float rotF = f * cos + s * sin;

        int adjS = Math.abs(rotS) > 0.35F ? (rotS > 0 ? 1 : -1) : 0;
        int adjF = Math.abs(rotF) > 0.35F ? (rotF > 0 ? 1 : -1) : 0;
        return new int[]{adjS, adjF};
    }

    public static boolean isAdjustedForwardSprintSafe(LocalPlayer player) {
        int[] wasd = computeAdjustedWasd(player);
        return wasd[1] > 0;
    }

    public static Input rewritePlayerInputPacket(LocalPlayer player, Input original) {
        if (!isMoveFixActive(player) || original == null) {
            return original;
        }
        int f = (original.forward() ? 1 : 0) - (original.backward() ? 1 : 0);
        int s = (original.left() ? 1 : 0) - (original.right() ? 1 : 0);
        if (f == 0 && s == 0) {
            return original;
        }

        float moveYaw = FreeCameraState.isCameraRelativeMove(player) ? FreeCameraState.camYaw : player.getYRot();
        float deltaRad = (float) Math.toRadians(Mth.wrapDegrees(moveYaw - currentYaw));
        float cos = Mth.cos(deltaRad);
        float sin = Mth.sin(deltaRad);

        float rotS = s * cos - f * sin;
        float rotF = f * cos + s * sin;

        boolean fwd = rotF > 0.35F;
        boolean back = rotF < -0.35F;
        boolean left = rotS > 0.35F;
        boolean right = rotS < -0.35F;
        boolean sprint = original.sprint() && fwd && !back;

        return new Input(fwd, back, left, right, original.jump(), original.shift(), sprint);
    }

    public static float getYawTo(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        return (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
    }

    public static float getPitchTo(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        return (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
    }

    public static Vec3 clampPointToBox(Vec3 eye, AABB box) {
        return new Vec3(
                Mth.clamp(eye.x, box.minX, box.maxX),
                Mth.clamp(eye.y, box.minY, box.maxY),
                Mth.clamp(eye.z, box.minZ, box.maxZ)
        );
    }

    public static Vec3 viewVector(float yaw, float pitch) {
        float pitchRad = pitch * Mth.DEG_TO_RAD;
        float yawRad = -yaw * Mth.DEG_TO_RAD;
        float cosYaw = Mth.cos(yawRad);
        float sinYaw = Mth.sin(yawRad);
        float cosPitch = Mth.cos(pitchRad);
        float sinPitch = Mth.sin(pitchRad);
        return new Vec3(sinYaw * cosPitch, -sinPitch, cosYaw * cosPitch);
    }

    public static boolean isServerAimedAtBox(Vec3 eye, AABB box, double range) {
        if (box.contains(eye)) {
            return true;
        }
        float useYaw = ModConfig.moveFixEnabled ? lastSentYaw : currentYaw;
        float usePitch = ModConfig.moveFixEnabled ? lastSentPitch : currentPitch;
        Vec3 look = viewVector(useYaw, usePitch);
        Vec3 end = eye.add(look.scale(range + 0.15));
        Optional<Vec3> hit = box.inflate(0.05).clip(eye, end);
        return hit.isPresent();
    }
}
