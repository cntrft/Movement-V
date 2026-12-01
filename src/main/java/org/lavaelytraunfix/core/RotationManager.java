package org.lavaelytraunfix.core;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.FreeCameraState;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;

import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Единый менеджер серверных ротаций и MoveFix (4.7.0, Minecraft 26.3):
 * - Пре-тиковое обновление ДО KeyboardInput.tick(), jumpFromGround() и travel() (убирает лаг в 1 тик)
 * - Нативный MoveFix (Silent: точный 8-направленный WASD-ремап в KeyboardInputMixin; Strict: по серверу)
 *   с умными исключениями на лестницах, в воде/лаве, на элитрах и в транспорте
 * - Точный GCD без залипания на низкой сенсе + гуманизация Ease-Out + анти-паттерн дельт
 * - Aim-Lock Deadzone + Lead Aim (упреждение скорости цели) + 6-точечный Multi-Point Raytrace по внутреннему хитбоксу
 * - Визуальная синхронизация головы/тела в 3-м лице (F5)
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
    private static boolean dirtyLateRequest = false;

    private static boolean rotating = false;
    private static float currentYaw = 0.0F;
    private static float currentPitch = 0.0F;

    private static float lastSentYaw = 0.0F;
    private static float lastSentPitch = 0.0F;
    private static boolean hasSentRotation = false;

    // Плавное визуальное отображение поворотов в 3-м лице (F5)
    private static boolean visualActive = false;
    private static float visualYaw = 0.0F;
    private static float prevVisualYaw = 0.0F;
    private static float visualPitch = 0.0F;
    private static float prevVisualPitch = 0.0F;

    // Анти-паттерн трекер последних дельт
    private static float prevDeltaYaw = 0.0F;
    private static float prevDeltaPitch = 0.0F;

    private RotationManager() {}

    public static void reset() {
        activeOwner = null;
        activePriority = -1;
        holdTicksLeft = 0;
        requestInstant = false;
        dirtyLateRequest = false;
        rotating = false;
        hasSentRotation = false;
        visualActive = false;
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
        if (owner == null || Float.isNaN(yaw) || Float.isNaN(pitch)) return false;
        if (activeOwner != null && !activeOwner.equals(owner) && priority < activePriority && holdTicksLeft > 0) {
            return false;
        }
        activeOwner = owner;
        activePriority = priority;
        targetYaw = yaw;
        targetPitch = Mth.clamp(pitch, -90.0F, 90.0F);
        holdTicksLeft = Math.max(1, holdTicks);
        requestInstant = instant && !ModConfig.moveFixEnabled;
        dirtyLateRequest = true;
        return true;
    }

    public static void tick(LocalPlayer player) {
        dirtyLateRequest = false;
        if (player == null || !player.isAlive() || LavaSpoofState.isActive()) {
            reset();
            return;
        }

        if (!hasSentRotation) {
            lastSentYaw = player.getYRot();
            lastSentPitch = player.getXRot();
            currentYaw = lastSentYaw;
            currentPitch = lastSentPitch;
            visualYaw = lastSentYaw;
            prevVisualYaw = lastSentYaw;
            visualPitch = lastSentPitch;
            prevVisualPitch = lastSentPitch;
            hasSentRotation = true;
        }

        if (activeOwner == null || holdTicksLeft <= 0) {
            if (rotating) {
                float yawDiff = Mth.wrapDegrees(player.getYRot() - currentYaw);
                float pitchDiff = player.getXRot() - currentPitch;
                float returnStep = ModConfig.rotHumanizeEnabled
                        ? Math.max(20.0F, ModConfig.clamp(ModConfig.rotSmoothSpeed, 15, 90) * 0.95F)
                        : (ModConfig.moveFixEnabled ? 58.0F : 180.0F);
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
        applyStepTowardTarget();
    }

    /**
     * Если какой-то модуль (например, Clutch или GrimScaffold) запросил поворот в aiStep TAIL
     * уже после пре-тикового RotationManager.tick(), применяем его до sendPosition().
     */
    public static void refreshLateRequest(LocalPlayer player) {
        if (!dirtyLateRequest || player == null || !player.isAlive() || LavaSpoofState.isActive()) {
            dirtyLateRequest = false;
            return;
        }
        dirtyLateRequest = false;
        if (activeOwner != null && holdTicksLeft > 0) {
            applyStepTowardTarget();
        }
    }

    private static void applyStepTowardTarget() {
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
            maxStep = ModConfig.moveFixEnabled ? 52.0F : 120.0F;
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
        // Нелинейное сглаживание Ease-Out: быстрый разворот на дистанции, плавное доведение возле цели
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
            float dYaw = Mth.wrapDegrees(desiredYaw - lastSentYaw);
            float dPitch = desiredPitch - lastSentPitch;

            float qYaw = Math.round(dYaw / gcd) * gcd;
            float qPitch = Math.round(dPitch / gcd) * gcd;

            // Защита от залипания на низкой чувствительности мыши (гарантируем шаг >= 1 GCD, если цель не достигнута)
            if (Math.abs(qYaw) < 1.0e-5F && Math.abs(dYaw) >= gcd * 0.25F) {
                qYaw = Math.signum(dYaw) * gcd;
            }
            if (Math.abs(qPitch) < 1.0e-5F && Math.abs(dPitch) >= gcd * 0.25F) {
                qPitch = Math.signum(dPitch) * gcd;
            }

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
        prevVisualYaw = visualYaw;
        prevVisualPitch = visualPitch;
        visualYaw = yaw;
        visualPitch = pitch;
        visualActive = rotating;
        lastSentYaw = yaw;
        lastSentPitch = pitch;
        hasSentRotation = true;
    }

    public static boolean isRotating() {
        return rotating;
    }

    public static boolean shouldSyncVisualHead() {
        return ModConfig.rotVisualSync && (rotating || visualActive);
    }

    public static float getVisualYaw() {
        return visualYaw;
    }

    public static float getPrevVisualYaw() {
        return prevVisualYaw;
    }

    public static float getVisualPitch() {
        return visualPitch;
    }

    public static float getPrevVisualPitch() {
        return prevVisualPitch;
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

    /**
     * MoveFix с умными исключениями: не вмешивается на лестницах, в воде/лаве,
     * в полёте на элитрах и верхом на транспорте (где ремап вызывает ложные откаты).
     */
    public static boolean isMoveFixActive(LocalPlayer player) {
        return rotating
                && ModConfig.moveFixEnabled
                && player != null
                && !player.isPassenger()
                && !player.isFallFlying()
                && !player.onClimbable()
                && !player.isInWater()
                && !player.isInLava()
                && !player.isSwimming();
    }

    public static boolean isSilentMoveFix(LocalPlayer player) {
        return isMoveFixActive(player) && ModConfig.moveFixMode == 0;
    }

    public static boolean isStrictMoveFix(LocalPlayer player) {
        return isMoveFixActive(player) && ModConfig.moveFixMode == 1;
    }

    /**
     * Нативный MoveFix для KeyboardInputMixin.tick():
     * - Режим Silent: пересчитывает WASD в ближайший из 8 дискретных векторов, чтобы игрок двигался
     *   туда, куда смотрит камера, но серверная физика GrimAC совпадала на 100%.
     * - Режим Strict: оставляет WASD как есть (игрок движется строго по серверному взгляду).
     * В обоих режимах снимает sprint, если по серверному взгляду движение идёт не вперёд.
     */
    public static Input remapKeyboardInput(LocalPlayer player, Input original) {
        if (original == null || !isMoveFixActive(player)) {
            return original;
        }

        if (isStrictMoveFix(player)) {
            boolean canSprint = original.sprint() && original.forward() && !original.backward() && !original.shift();
            if (canSprint == original.sprint()) {
                return original;
            }
            return new Input(
                    original.forward(), original.backward(), original.left(), original.right(),
                    original.jump(), original.shift(), canSprint
            );
        }

        int fwdIn = (original.forward() ? 1 : 0) - (original.backward() ? 1 : 0);
        int leftIn = (original.left() ? 1 : 0) - (original.right() ? 1 : 0);
        if (fwdIn == 0 && leftIn == 0) {
            if (!original.sprint()) return original;
            return new Input(false, false, false, false, original.jump(), original.shift(), false);
        }

        float moveYaw = FreeCameraState.isCameraRelativeMove(player) ? FreeCameraState.camYaw : player.getYRot();
        double radIn = Math.toRadians(moveYaw);
        double sinIn = Math.sin(radIn);
        double cosIn = Math.cos(radIn);
        double wantX = leftIn * cosIn - fwdIn * sinIn;
        double wantZ = fwdIn * cosIn + leftIn * sinIn;
        double wantLen = Math.hypot(wantX, wantZ);
        if (wantLen < 1.0e-6) {
            return original;
        }
        wantX /= wantLen;
        wantZ /= wantLen;

        double radSrv = Math.toRadians(currentYaw);
        double sinSrv = Math.sin(radSrv);
        double cosSrv = Math.cos(radSrv);

        int bestFwd = 0;
        int bestLeft = 0;
        double bestDot = -2.0;

        for (int f = -1; f <= 1; f++) {
            for (int l = -1; l <= 1; l++) {
                if (f == 0 && l == 0) continue;
                double sx = l * cosSrv - f * sinSrv;
                double sz = f * cosSrv + l * sinSrv;
                double sLen = Math.hypot(sx, sz);
                double dot = (wantX * sx + wantZ * sz) / sLen;
                if (dot > bestDot) {
                    bestDot = dot;
                    bestFwd = f;
                    bestLeft = l;
                }
            }
        }

        boolean outFwd = bestFwd > 0;
        boolean outBack = bestFwd < 0;
        boolean outLeft = bestLeft > 0;
        boolean outRight = bestLeft < 0;
        boolean outSprint = original.sprint() && outFwd && !outBack && !original.shift();

        return new Input(outFwd, outBack, outLeft, outRight, original.jump(), original.shift(), outSprint);
    }

    public static boolean isAdjustedForwardSprintSafe(LocalPlayer player) {
        if (player == null || player.input == null || !isMoveFixActive(player)) {
            return true;
        }
        Input kp = player.input.keyPresses;
        return kp != null && kp.forward() && !kp.backward() && !kp.shift();
    }

    // === Утилиты наведения: Lead Aim, 6-точечный Raytrace, FOV, Deadzone ===

    public static AABB predictTargetBox(Entity target, boolean leadAim) {
        AABB box = target.getBoundingBox();
        if (!leadAim || !ModConfig.rotLeadAim) {
            return box;
        }
        double vx = Mth.clamp(target.getX() - target.xo, -0.6, 0.6);
        double vy = Mth.clamp((target.getY() - target.yo) * 0.5, -0.4, 0.4);
        double vz = Mth.clamp(target.getZ() - target.zo, -0.6, 0.6);
        if (vx * vx + vy * vy + vz * vz < 1.0e-5) {
            return box;
        }
        return box.move(vx, vy, vz);
    }

    public static AABB shrinkBox(AABB box, double inset) {
        double dx = (box.maxX - box.minX) * 0.5;
        double dy = (box.maxY - box.minY) * 0.5;
        double dz = (box.maxZ - box.minZ) * 0.5;
        double ix = Math.min(inset, Math.max(0.0, dx - 0.02));
        double iy = Math.min(inset, Math.max(0.0, dy - 0.02));
        double iz = Math.min(inset, Math.max(0.0, dz - 0.02));
        return box.deflate(ix, iy, iz);
    }

    /**
     * 6-точечный Multi-Point Raytrace по сжатому внутреннему хитбоксу:
     * ищет ближайшую видимую точку (ближняя точка, грудь, голова, низ, левый/правый край).
     * Если цель за стеной, но в пределах wallRange > 0 — возвращает ближайшую точку.
     */
    public static Vec3 findBestAimPoint(
            LocalPlayer player, Vec3 eye, AABB rawBox, double range, double wallRange
    ) {
        AABB inner = shrinkBox(rawBox, 0.06);
        double minX = inner.minX, maxX = inner.maxX;
        double minY = inner.minY, maxY = inner.maxY;
        double minZ = inner.minZ, maxZ = inner.maxZ;
        double cx = (minX + maxX) * 0.5;
        double cz = (minZ + maxZ) * 0.5;
        double h = maxY - minY;

        Vec3 closest = clampPointToBox(eye, inner);
        Vec3[] candidates = new Vec3[]{
                closest,
                new Vec3(cx, minY + h * 0.60, cz),
                new Vec3(cx, minY + h * 0.85, cz),
                new Vec3(cx, minY + h * 0.25, cz),
                new Vec3(minX, minY + h * 0.60, cz),
                new Vec3(maxX, minY + h * 0.60, cz)
        };

        double rangeSq = range * range;
        Vec3 bestVisible = null;
        double bestVisDistSq = Double.MAX_VALUE;
        for (Vec3 pt : candidates) {
            double dSq = eye.distanceToSqr(pt);
            if (dSq > rangeSq) continue;
            if (canSeePoint(player, eye, pt)) {
                if (dSq < bestVisDistSq) {
                    bestVisDistSq = dSq;
                    bestVisible = pt;
                }
            }
        }
        if (bestVisible != null) {
            return bestVisible;
        }

        if (wallRange > 0.0) {
            double effWall = Math.min(range, wallRange);
            if (eye.distanceToSqr(closest) <= effWall * effWall) {
                return closest;
            }
        }
        return null;
    }

    public static boolean canSeePoint(LocalPlayer player, Vec3 eye, Vec3 point) {
        HitResult hit = player.level().clip(new ClipContext(
                eye, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
        ));
        return hit.getType() == HitResult.Type.MISS
                || hit.getLocation().distanceToSqr(point) < 0.25;
    }

    /**
     * Aim-Lock Deadzone: проверяет, попадает ли текущий серверный луч уже внутрь хитбокса цели.
     * Если да — ауре не нужно дёргать камеру лишними микроповоротами.
     */
    public static boolean isDeadzoneHolding(LocalPlayer player, Vec3 eye, AABB rawBox, double range, double wallRange) {
        if (!ModConfig.rotDeadzone || !rotating) {
            return false;
        }
        AABB inner = shrinkBox(rawBox, 0.04);
        Vec3 look = viewVector(lastSentYaw, lastSentPitch);
        Vec3 end = eye.add(look.scale(range));
        Optional<Vec3> hit = inner.clip(eye, end);
        if (hit.isEmpty()) {
            return false;
        }
        Vec3 hitPt = hit.get();
        if (canSeePoint(player, eye, hitPt)) {
            return true;
        }
        return wallRange > 0.0 && eye.distanceTo(hitPt) <= Math.min(range, wallRange);
    }

    public static boolean isWithinFov(LocalPlayer player, Vec3 eye, Vec3 point, int fovDeg) {
        if (fovDeg >= 360 || player == null) {
            return true;
        }
        float yawDiff = Math.abs(Mth.wrapDegrees(getYawTo(eye, point) - player.getYRot()));
        float pitchDiff = Math.abs(getPitchTo(eye, point) - player.getXRot());
        double angle = Math.hypot(yawDiff, pitchDiff);
        return angle <= (fovDeg * 0.5);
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
