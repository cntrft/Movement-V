package org.lavaelytraunfix;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SlimeBlock;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.SetbackTracker;

import java.util.Locale;

/**
 * Strider/Pig Fly v3 (EXP-02 для GrimAC 2.3.75 / Minecraft 26.3):
 * - Прогрев при посадке и взятии удочки (mountWarmupTicks = 4): первые 4 тика не трогает пакеты,
 *   давая Grim закрыть транзакции SET_PASSENGERS и привязать riding.setPositionRaw() -> 0 сбросов при посадке.
 * - Smart Ground (вкл. по умолчанию): на твёрдой земле (или лаве у страйдера) работает ванильная физика
 *   (ступеньки, слизь, удочка-ускорение), а при сходе с края, заходе на воду или зажатом Пробеле мгновенно
 *   подхватывает в полёт.
 * - Vanilla Step Handover: при упоре в ступеньку <= 1.0 бл. передаёт управление на 2 тика ванильному
 *   STEP_HEIGHT = 1.0 вместо телепорта dy=+1.0 (0 откатов и eject).
 * - Точный трекер grimCanSwimHop (обновляется по реально отправленным VEHICLE_MOVE) + реальная высота
 *   воды через FluidState.getOwnHeight() — Water Skim не топит и не прыгает на мелких лужах.
 * - Adaptive Boost: безопасный дефолт +0.22 (safeGain = 0.042 < 0.05 expand Grim), сброс при повороте >45°
 *   или касании земли, 12-тиковый «тихий режим» без буста после серверного отката.
 */
public final class StriderPigFly {
    private static int activeVehicleId = -1;
    private static boolean hadRequiredStick = false;
    private static int mountWarmupTicks = 0;
    private static int stepHandoverTicks = 0;
    private static int quietBoostTicks = 0;

    private static Vec3 serverPos = null;
    private static Vec3 visualPos = null;
    private static Vec3 plannedDelta = Vec3.ZERO;

    private static int dummyTicksSent = 0;
    private static volatile boolean suppressNextVehicleMove = false;
    private static boolean controllingVehicle = false;
    private static boolean missingRequiredStick = false;
    private static boolean ridingStrider = false;
    private static boolean groundVanillaActive = false;

    private static double trackedVelX = 0.0;
    private static double trackedVelY = 0.0;
    private static double trackedVelZ = 0.0;
    private static double lastDirX = 0.0;
    private static double lastDirZ = 0.0;
    private static boolean lastMoveWasOnGround = false;

    private static boolean grimCanSwimHop = false;
    private static boolean climbLaunchReady = false;
    private static boolean submergedDeepWater = false;
    private static double lastSpeedBps = 0.0;
    private static int airborneTicks = 0;
    private static int setbackPauseTicks = 0;

    private StriderPigFly() {}

    public static void reset() {
        activeVehicleId = -1;
        hadRequiredStick = false;
        mountWarmupTicks = 0;
        stepHandoverTicks = 0;
        quietBoostTicks = 0;
        serverPos = null;
        visualPos = null;
        plannedDelta = Vec3.ZERO;
        dummyTicksSent = 0;
        suppressNextVehicleMove = false;
        controllingVehicle = false;
        missingRequiredStick = false;
        ridingStrider = false;
        groundVanillaActive = false;
        trackedVelX = 0.0;
        trackedVelY = 0.0;
        trackedVelZ = 0.0;
        lastDirX = 0.0;
        lastDirZ = 0.0;
        lastMoveWasOnGround = false;
        grimCanSwimHop = false;
        climbLaunchReady = false;
        submergedDeepWater = false;
        lastSpeedBps = 0.0;
        airborneTicks = 0;
        setbackPauseTicks = 0;
    }

    public static void toggle() {
        ModConfig.striderPigFlyEnabled = !ModConfig.striderPigFlyEnabled;
        if (!ModConfig.striderPigFlyEnabled) {
            reset();
        }
        ModConfig.save();
        ChatCommands.sendChat("§b[VVVariousTweaks] §fStrider/Pig Fly: " + (ModConfig.striderPigFlyEnabled ? "§aВКЛ" : "§7ВЫКЛ"));
    }

    public static boolean isControllingVehicle() {
        return ModConfig.striderPigFlyEnabled && controllingVehicle;
    }

    public static boolean isHudVisible() {
        return ModConfig.striderPigFlyEnabled && (controllingVehicle || missingRequiredStick || groundVanillaActive || mountWarmupTicks > 0);
    }

    public static String getHudStatusLine() {
        String mob = ridingStrider ? "STRIDER" : "PIG";
        if (missingRequiredStick) {
            String need = ridingStrider ? "удочку с искаж. грибом" : "удочку с морковью";
            return "§e§l[" + mob + "-FLY] §fВозьмите " + need + "!";
        }
        if (mountWarmupTicks > 0) {
            return "§7§l[" + mob + "-FLY] §fСинхронизация...";
        }
        if (trackedVelY > 0.182 && ModConfig.striderFlyClimb) {
            return String.format(Locale.US, "§d§l[%s-FLY] §aClimb §7(vy=%.2f | %.1f бл/с)", mob, trackedVelY, lastSpeedBps);
        }
        if (submergedDeepWater) {
            return "§b§l[" + mob + "-FLY] §fВода! Зажмите Пробел / к берегу";
        }
        if (climbLaunchReady && ModConfig.striderFlyClimb) {
            return String.format(Locale.US, "§d§l[%s-FLY] §bГОТОВ К ВЗЛЁТУ (Пробел!) §7| %.1f бл/с", mob, lastSpeedBps);
        }
        if (groundVanillaActive) {
            return "§7§l[" + mob + "-FLY] §aЗемля (ваниль)";
        }
        if (quietBoostTicks > 0) {
            return String.format(Locale.US, "§d§l[%s-FLY] §eСтабилизация §7| %.1f бл/с", mob, lastSpeedBps);
        }
        return String.format(Locale.US, "§d§l[%s-FLY] §fHover §7| %.1f бл/с", mob, lastSpeedBps);
    }

    public static void onServerVehicleTeleport() {
        serverPos = null;
        visualPos = null;
        plannedDelta = Vec3.ZERO;
        dummyTicksSent = 0;
        suppressNextVehicleMove = false;
        trackedVelX = 0.0;
        trackedVelY = 0.0;
        trackedVelZ = 0.0;
        lastDirX = 0.0;
        lastDirZ = 0.0;
        grimCanSwimHop = false;
        lastSpeedBps = 0.0;
        setbackPauseTicks = 4;
        quietBoostTicks = 12;
    }

    /**
     * Вызывается из ClientCommonPacketListenerMixin.onSendPacket (HEAD).
     * Отменяет VEHICLE_MOVE на dummy-тиках, оставляя PLAYER_ROTATION и CLIENT_TICK_END штатными.
     */
    public static boolean shouldCancelOutgoing(Packet<?> packet) {
        if (!ModConfig.striderPigFlyEnabled || !suppressNextVehicleMove) {
            return false;
        }
        return packet instanceof ServerboundMoveVehiclePacket;
    }

    public static boolean isPigOrStrider(Entity entity) {
        if (entity == null) return false;
        String path = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath();
        return "pig".equals(path) || "strider".equals(path);
    }

    public static void tick(LocalPlayer player, boolean jumpDown) {
        controllingVehicle = false;
        missingRequiredStick = false;
        groundVanillaActive = false;
        suppressNextVehicleMove = false;
        climbLaunchReady = false;
        submergedDeepWater = false;

        if (!ModConfig.striderPigFlyEnabled
                || player == null
                || !player.isAlive()
                || player.level() == null
                || !player.isPassenger()
                || LavaSpoofState.isActive()) {
            if (activeVehicleId != -1) {
                reset();
            }
            return;
        }

        Entity vehicle = player.getVehicle();
        if (vehicle == null || !vehicle.isAlive() || !isPigOrStrider(vehicle)) {
            if (activeVehicleId != -1) {
                reset();
            }
            return;
        }

        Level level = player.level();
        String path = BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()).getPath();
        ridingStrider = "strider".equals(path);
        Item requiredStick = ridingStrider ? Items.WARPED_FUNGUS_ON_A_STICK : Items.CARROT_ON_A_STICK;
        boolean holdingStick = player.getMainHandItem().is(requiredStick)
                || player.getOffhandItem().is(requiredStick);

        // GrimAC VehicleC + ванильный сервер требуют удочку в руке
        if (!holdingStick || vehicle.getControllingPassenger() != player) {
            missingRequiredStick = true;
            hadRequiredStick = false;
            serverPos = null;
            visualPos = null;
            plannedDelta = Vec3.ZERO;
            dummyTicksSent = 0;
            trackedVelX = 0.0;
            trackedVelY = 0.0;
            trackedVelZ = 0.0;
            lastDirX = 0.0;
            lastDirZ = 0.0;
            grimCanSwimHop = false;
            lastSpeedBps = 0.0;
            airborneTicks = 0;
            return;
        }

        Vec3 livePos = vehicle.position();
        AABB liveBox = vehicle.getBoundingBox();
        double liveVy = vehicle.getDeltaMovement().y;

        // 1. Прогрев при посадке или взятии удочки в руку (4 ванильных тика -> 0 откатов и eject)
        if (vehicle.getId() != activeVehicleId || !hadRequiredStick) {
            activeVehicleId = vehicle.getId();
            hadRequiredStick = true;
            mountWarmupTicks = 4;
            stepHandoverTicks = 0;
            serverPos = livePos;
            visualPos = livePos;
            plannedDelta = Vec3.ZERO;
            dummyTicksSent = 0;
            airborneTicks = 0;
            trackedVelX = 0.0;
            trackedVelZ = 0.0;
            trackedVelY = liveVy > 0.185 ? liveVy : 0.0;
            lastDirX = 0.0;
            lastDirZ = 0.0;
            grimCanSwimHop = isSwimHopReady(level, vehicle, liveBox);
            return;
        }

        if (mountWarmupTicks > 0) {
            mountWarmupTicks--;
            syncVanillaPassThrough(level, vehicle, livePos, liveBox, liveVy);
            return;
        }

        if (setbackPauseTicks > 0) {
            setbackPauseTicks--;
            syncVanillaPassThrough(level, vehicle, livePos, liveBox, liveVy);
            return;
        }

        if (!SetbackTracker.hasPassed(250L)) {
            syncVanillaPassThrough(level, vehicle, livePos, liveBox, liveVy);
            trackedVelY = 0.0;
            return;
        }

        // 2. Vanilla Step Handover (2 ванильных тика для легального заезда на блок по STEP_HEIGHT=1.0)
        if (stepHandoverTicks > 0) {
            stepHandoverTicks--;
            syncVanillaPassThrough(level, vehicle, livePos, liveBox, liveVy);
            groundVanillaActive = true;
            return;
        }

        if (quietBoostTicks > 0) {
            quietBoostTicks--;
        }

        if (liveVy > 0.185) {
            trackedVelY = Math.max(trackedVelY, liveVy);
        }

        if (serverPos == null || livePos.distanceToSqr(serverPos) > 6.25) {
            serverPos = livePos;
            visualPos = livePos;
            plannedDelta = Vec3.ZERO;
            dummyTicksSent = 0;
            airborneTicks = 0;
            trackedVelX = 0.0;
            trackedVelZ = 0.0;
            lastDirX = 0.0;
            lastDirZ = 0.0;
            if (liveVy <= 0.185) {
                trackedVelY = 0.0;
            }
        }

        AABB serverBox = boxAt(vehicle, serverPos);
        double waterSurfaceY = ModConfig.striderFlyWaterSkim ? findWaterSurfaceY(level, serverBox) : Double.NaN;
        boolean hasWaterNear = !Double.isNaN(waterSurfaceY);
        boolean climbableAvailable = isClimbableAvailable(vehicle);
        // Строго проверяем флаг, уже подтверждённый в Grim на прошлом VEHICLE_MOVE
        boolean swimHopReadyForGrim = grimCanSwimHop && isSwimHopReady(level, vehicle, serverBox);
        climbLaunchReady = swimHopReadyForGrim || climbableAvailable;

        boolean standingOnSolid = !level.noCollision(vehicle, liveBox.move(0.0, -0.06, 0.0));
        boolean striderOnLava = ridingStrider && vehicle.isInLava() && !jumpDown;
        boolean wantClimbNow = jumpDown && ModConfig.striderFlyClimb
                && (trackedVelY > 0.182 || climbLaunchReady);

        // 3. Smart Ground: на твёрдой земле (или лаве у страйдера) едем ванильно, в воздухе/воде — полёт
        if (ModConfig.striderFlySmartGround
                && (standingOnSolid || striderOnLava)
                && !hasWaterNear
                && !vehicle.isInWater()
                && !wantClimbNow) {
            syncVanillaPassThrough(level, vehicle, livePos, liveBox, liveVy);
            groundVanillaActive = true;
            lastSpeedBps = Math.hypot(vehicle.getDeltaMovement().x, vehicle.getDeltaMovement().z) * 20.0;
            return;
        }

        controllingVehicle = true;

        boolean climbActive = jumpDown && ModConfig.striderFlyClimb
                && (trackedVelY > 0.182 || climbLaunchReady);
        int baseDummy = ModConfig.clamp(ModConfig.striderFlyDummyTicks, 1, 5);
        int requiredDummy = (climbActive && ModConfig.moveFixEnabled) ? Math.max(baseDummy, 2) : baseDummy;

        boolean isAirborne = level.noCollision(vehicle, serverBox.move(0.0, -0.05, 0.0))
                && !hasWaterNear
                && !vehicle.isInWater()
                && !vehicle.isInLava();
        if (isAirborne) {
            airborneTicks++;
        } else {
            airborneTicks = 0;
        }

        // Фаза 1: Dummy-тики — отменяем VEHICLE_MOVE, но плавно интерполируем клиентскую позицию (0 рывков)
        if (dummyTicksSent < requiredDummy) {
            if (dummyTicksSent == 0) {
                plannedDelta = computeStep(
                        player, vehicle, level, serverBox,
                        jumpDown, waterSurfaceY, swimHopReadyForGrim, climbableAvailable, isAirborne, false
                );
            }
            if (ModConfig.striderFlySmoothVisual) {
                double frac = (double) (dummyTicksSent + 1) / (double) (requiredDummy + 1);
                Vec3 nextVis = serverPos.add(plannedDelta.x * frac, plannedDelta.y * frac, plannedDelta.z * frac);
                if (level.noCollision(vehicle, boxAt(vehicle, nextVis))) {
                    visualPos = nextVis;
                } else {
                    visualPos = serverPos;
                }
            } else {
                visualPos = serverPos;
            }
            vehicle.setPos(visualPos.x, visualPos.y, visualPos.z);
            vehicle.setDeltaMovement(Vec3.ZERO);
            vehicle.resetFallDistance();
            suppressNextVehicleMove = true;
            dummyTicksSent++;
            return;
        }

        // Фаза 2: Move-тик — считаем и применяем точный легальный шаг с обновлением состояния Grim
        Vec3 step = computeStep(
                player, vehicle, level, serverBox,
                jumpDown, waterSurfaceY, swimHopReadyForGrim, climbableAvailable, isAirborne, true
        );

        // Если computeStep запросил Vanilla Step Handover — отдаём этот тик ванильному шагу
        if (stepHandoverTicks > 0) {
            vehicle.setPos(serverPos.x, serverPos.y, serverPos.z);
            suppressNextVehicleMove = false;
            dummyTicksSent = 0;
            grimCanSwimHop = isSwimHopReady(level, vehicle, boxAt(vehicle, serverPos));
            return;
        }

        Vec3 nextPos = serverPos.add(step.x, step.y, step.z);
        serverPos = nextPos;
        visualPos = nextPos;
        plannedDelta = Vec3.ZERO;

        double horizDist = Math.hypot(step.x, step.z);
        lastSpeedBps = (horizDist / (double) (requiredDummy + 1)) * 20.0;

        vehicle.setPos(nextPos.x, nextPos.y, nextPos.z);
        vehicle.setDeltaMovement(Vec3.ZERO);
        vehicle.resetFallDistance();
        suppressNextVehicleMove = false;
        dummyTicksSent = 0;
    }

    private static void syncVanillaPassThrough(Level level, Entity vehicle, Vec3 livePos, AABB liveBox, double liveVy) {
        serverPos = livePos;
        visualPos = livePos;
        plannedDelta = Vec3.ZERO;
        dummyTicksSent = 0;
        airborneTicks = 0;
        trackedVelX = 0.0;
        trackedVelZ = 0.0;
        lastDirX = 0.0;
        lastDirZ = 0.0;
        if (liveVy > 0.185) {
            trackedVelY = Math.max(trackedVelY, liveVy);
        } else {
            trackedVelY = 0.0;
        }
        lastMoveWasOnGround = !level.noCollision(vehicle, liveBox.move(0.0, -0.06, 0.0));
        grimCanSwimHop = isSwimHopReady(level, vehicle, liveBox);
        suppressNextVehicleMove = false;
    }

    private static Vec3 computeStep(
            LocalPlayer player,
            Entity vehicle,
            Level level,
            AABB serverBox,
            boolean jumpDown,
            double waterSurfaceY,
            boolean swimHopReadyForGrim,
            boolean climbableAvailable,
            boolean isAirborne,
            boolean commitState
    ) {
        double trueHalfW = vehicle.getBbWidth() * 0.5;
        double maxSafeRebase = Math.max(0.10, trueHalfW - 0.025);
        double desiredStep = ModConfig.clamp(ModConfig.striderFlyStepHundredths, 15, 43) / 100.0;
        double horizStep = Math.min(desiredStep, maxSafeRebase);

        // Квадратный L_inf ребейз (на диагоналях даёт полные ±horizStep по обеим осям -> +41% скорости)
        Vec3 moveDir = MovementFeatures.getHorizontalMoveDir(player);
        double dirAxisX = 0.0;
        double dirAxisZ = 0.0;
        double unitDirX = 0.0;
        double unitDirZ = 0.0;
        if (moveDir != null) {
            double len = Math.hypot(moveDir.x, moveDir.z);
            if (len > 1.0e-5) {
                unitDirX = moveDir.x / len;
                unitDirZ = moveDir.z / len;
            }
            double maxAxis = Math.max(Math.abs(moveDir.x), Math.abs(moveDir.z));
            if (maxAxis > 1.0e-5) {
                dirAxisX = clampAxis(moveDir.x / maxAxis, 1.0);
                dirAxisZ = clampAxis(moveDir.z / maxAxis, 1.0);
            }
        }

        // Резкий поворот (>45°) сбрасывает Boost в чистый ребейз, чтобы избежать рассинхрона clientVelocity
        boolean sharpTurn = false;
        if (moveDir != null && (lastDirX != 0.0 || lastDirZ != 0.0)) {
            double dot = unitDirX * lastDirX + unitDirZ * lastDirZ;
            if (dot < 0.707) {
                sharpTurn = true;
            }
        }

        boolean inLiquidNow = vehicle.isInWater() || vehicle.isInLava();
        boolean allowMomentum = ModConfig.striderFlyMomentum
                && ModConfig.striderFlyMaxMomentum > 0
                && quietBoostTicks == 0
                && !inLiquidNow
                && !lastMoveWasOnGround
                && !sharpTurn;
        double maxMom = ModConfig.clamp(ModConfig.striderFlyMaxMomentum, 0, 50) / 100.0;
        // Строго ниже базового 0.05 expand в Grim PredictionEngine.java:575 (не зависит от скорости моба)
        double safeGain = 0.042;

        double dx;
        double dz;
        if (moveDir != null) {
            if (allowMomentum) {
                double vInX = trackedVelX * 0.98;
                double vInZ = trackedVelZ * 0.98;
                double momX = clamp(dirAxisX * maxMom, Math.min(0.0, vInX) - safeGain, Math.max(0.0, vInX) + safeGain);
                double momZ = clamp(dirAxisZ * maxMom, Math.min(0.0, vInZ) - safeGain, Math.max(0.0, vInZ) + safeGain);
                dx = dirAxisX * horizStep + momX;
                dz = dirAxisZ * horizStep + momZ;
            } else {
                dx = dirAxisX * horizStep;
                dz = dirAxisZ * horizStep;
            }
        } else if (ModConfig.striderFlySmoothVisual && visualPos != null && serverPos != null) {
            // При отпускании WASD фиксируем уже пройденный визуально кусочек (без рывка назад)
            dx = clampAxis(visualPos.x - serverPos.x, maxSafeRebase);
            dz = clampAxis(visualPos.z - serverPos.z, maxSafeRebase);
        } else {
            dx = 0.0;
            dz = 0.0;
        }

        // Вертикальное движение: Water Skim / Auto-SwimHop / Climbable / Climb / Плавный Descend / Anti-Kick
        double dy = 0.0;
        double nextTrackedVelY = trackedVelY;
        boolean hasWater = !Double.isNaN(waterSurfaceY);
        boolean submerged = hasWater && serverPos.y < waterSurfaceY - 0.04;

        boolean pitchDescend = ModConfig.striderFlyPitchDescend
                && moveDir != null
                && !jumpDown
                && !submerged
                && player.getXRot() > 35.0F;

        if (submerged) {
            // Вытаскиваем моба из воды (только легальным SwimHop если Grim его уже подтвердил, иначе плавно)
            double needUp = waterSurfaceY - serverPos.y;
            if (swimHopReadyForGrim) {
                dy = (jumpDown && ModConfig.striderFlyClimb) ? 0.44 : Math.min(needUp, 0.43);
                nextTrackedVelY = Math.max(0.0, (dy - 0.08) * 0.98);
            } else if (jumpDown) {
                dy = Math.min(needUp, 0.036);
                nextTrackedVelY = 0.0;
                submergedDeepWater = true;
            } else {
                dy = 0.0;
                nextTrackedVelY = 0.0;
                submergedDeepWater = true;
            }
        } else if (jumpDown && ModConfig.striderFlyClimb) {
            if (!ModConfig.moveFixEnabled) {
                dy = 0.36;
                nextTrackedVelY = 0.36;
            } else if (trackedVelY > 0.182) {
                // Точная рекуррентная формула GrimAC 2.3.75 (PredictionEngine.java:568)
                double v0 = trackedVelY * 0.98;
                double maxAllowedDy = Math.max(v0, v0 + (v0 - 0.08) * 0.91);
                dy = Math.min(0.48, Math.max(0.0, maxAllowedDy - 0.01));
                nextTrackedVelY = Math.max(0.0, (dy - 0.08) * 0.98);
            } else if (swimHopReadyForGrim) {
                // Подтверждённый SwimHop (GrimPlayer.java:400): y=0.30 + lastDummy -> запускает бесконечный Climb
                dy = 0.44;
                nextTrackedVelY = (dy - 0.08) * 0.98;
            } else if (climbableAvailable) {
                // Лестницы/лианы/подмостки (MovementCheckRunner:268): y=0.20 + lastDummy -> запускает Climb
                dy = 0.29;
                nextTrackedVelY = (dy - 0.08) * 0.98;
            } else {
                dy = 0.0;
                nextTrackedVelY = 0.0;
            }
        } else if (pitchDescend) {
            // Бесфлаговый плавный разгон вниз по нижней границе Grim (PredictionEngine.java:569)
            double v0 = Math.min(0.0, trackedVelY) * 0.98;
            double minAllowedDy = Math.min(v0, v0 + (v0 - 0.08) * 0.91);
            dy = Math.max(-0.42, minAllowedDy + 0.008);
            if (hasWater && serverPos.y + dy < waterSurfaceY) {
                dy = Math.max(dy, waterSurfaceY - serverPos.y);
                nextTrackedVelY = 0.0;
            } else {
                nextTrackedVelY = (dy - 0.08) * 0.98;
            }
            if (commitState) {
                airborneTicks = 0;
            }
        } else {
            // Hover: lastVehicleSwitch(0) включает (0,0,0), гасим vy в 0 без флагов
            dy = 0.0;
            nextTrackedVelY = 0.0;
        }

        // Анти-кик от ванильного allow-flight: false (не опускаем ниже поверхности воды!)
        if (ModConfig.striderFlyAntiKick && isAirborne && airborneTicks >= 35 && dy >= -0.03125 && dy <= 0.0) {
            double safeDrop = -0.04;
            if (!hasWater || serverPos.y + safeDrop >= waterSurfaceY) {
                dy = safeDrop;
                nextTrackedVelY = (dy - 0.08) * 0.98;
                if (commitState) {
                    airborneTicks = 0;
                }
            }
        }

        // Вертикальные коллизии + захват отскока от блока слизи для мгновенного Climb
        if (dy != 0.0 && !level.noCollision(vehicle, serverBox.move(0.0, dy, 0.0))) {
            if (dy < -0.20 && isStandingOnSlime(level, serverPos.add(0.0, dy, 0.0))) {
                nextTrackedVelY = Math.min(0.65, Math.abs(dy) * 0.92);
            } else {
                nextTrackedVelY = 0.0;
            }
            dy = 0.0;
        }

        // Горизонтальные коллизии + Vanilla Step Handover (без нелегального телепорта dy=+1.0)
        boolean hitWallX = false;
        boolean hitWallZ = false;
        if ((dx != 0.0 || dz != 0.0) && !level.noCollision(vehicle, serverBox.move(dx, dy, dz))) {
            if (commitState
                    && ModConfig.striderFlyAutoStep
                    && dy <= 0.05
                    && (!isAirborne || lastMoveWasOnGround)
                    && canVanillaStepUp(level, vehicle, serverBox, dx, dz)) {
                // Передаём 2 тика ванильному STEP_HEIGHT=1.0 -> чистый заезд на блок с 0 флагами
                stepHandoverTicks = 2;
                trackedVelX = 0.0;
                trackedVelZ = 0.0;
                trackedVelY = 0.0;
                return Vec3.ZERO;
            }
            boolean xOk = dx != 0.0 && level.noCollision(vehicle, serverBox.move(dx, dy, 0.0));
            boolean zOk = dz != 0.0 && level.noCollision(vehicle, serverBox.move(0.0, dy, dz));
            if (xOk && !zOk) {
                dz = 0.0;
                hitWallZ = true;
            } else if (zOk && !xOk) {
                dx = 0.0;
                hitWallX = true;
            } else {
                dx = 0.0;
                dz = 0.0;
                hitWallX = true;
                hitWallZ = true;
            }
        }

        if (commitState) {
            AABB nextBox = serverBox.move(dx, dy, dz);
            boolean nextOnGround = !level.noCollision(vehicle, nextBox.move(0.0, -0.05, 0.0));
            lastMoveWasOnGround = nextOnGround;
            trackedVelY = nextTrackedVelY;
            grimCanSwimHop = isSwimHopReady(level, vehicle, nextBox);

            lastDirX = unitDirX;
            lastDirZ = unitDirZ;

            // Точно воспроизводим Grim cutBoxToVector + endOfTick friction для trackedVelX/Z
            double grimActualX = dx - clampAxis(dx, trueHalfW);
            double grimActualZ = dz - clampAxis(dz, trueHalfW);
            double endFric = nextOnGround ? 0.546 : 0.91;
            trackedVelX = (hitWallX || !allowMomentum) ? 0.0 : (grimActualX * endFric);
            trackedVelZ = (hitWallZ || !allowMomentum) ? 0.0 : (grimActualZ * endFric);
        }

        return new Vec3(dx, dy, dz);
    }

    private static AABB boxAt(Entity vehicle, Vec3 pos) {
        return vehicle.getBoundingBox().move(
                pos.x - vehicle.getX(),
                pos.y - vehicle.getY(),
                pos.z - vehicle.getZ()
        );
    }

    /**
     * Ищет реальную поверхность воды (y + FluidState.getOwnHeight() + 0.04) под/вокруг моба.
     * Для полного блока воды это y + 0.929 (глаза сухие, SwimHop доступен),
     * для мелкой лужи — реальная высота слоя без ложного подпрыгивания.
     */
    private static double findWaterSurfaceY(Level level, AABB box) {
        int minX = (int) Math.floor(box.minX);
        int maxX = (int) Math.floor(box.maxX);
        int minY = (int) Math.floor(box.minY - 0.20);
        int maxY = (int) Math.floor(box.maxY + 0.45);
        int minZ = (int) Math.floor(box.minZ);
        int maxZ = (int) Math.floor(box.maxZ);

        double highest = Double.NaN;
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = maxY; y >= minY; y--) {
                    mp.set(x, y, z);
                    FluidState fs = level.getFluidState(mp);
                    if (fs.is(FluidTags.WATER)) {
                        double ownH = fs.getOwnHeight();
                        if (ownH <= 0.01) {
                            continue;
                        }
                        double surface = y + ownH + 0.04;
                        if (Double.isNaN(highest) || surface > highest) {
                            highest = surface;
                        }
                        break;
                    }
                }
            }
        }
        return highest;
    }

    /**
     * Точная проверка Grim PredictionEngine.canSwimHop (строки 702-716):
     * жидкость (вода/лава) в пределах 0.1 бл. + любой твёрдый блок в пределах 0.5 бл. сбоку / 0.03 снизу.
     */
    private static boolean isSwimHopReady(Level level, Entity vehicle, AABB box) {
        if (!level.containsAnyLiquid(box.inflate(0.1))) {
            return false;
        }
        return !level.noCollision(vehicle, box.inflate(0.5, 0.03, 0.5));
    }

    private static boolean isClimbableAvailable(Entity vehicle) {
        return vehicle instanceof LivingEntity le && le.onClimbable();
    }

    private static boolean isStandingOnSlime(Level level, Vec3 pos) {
        BlockPos below = BlockPos.containing(pos.x, pos.y - 0.15, pos.z);
        return level.getBlockState(below).getBlock() instanceof SlimeBlock;
    }

    private static boolean canVanillaStepUp(Level level, Entity vehicle, AABB box, double dx, double dz) {
        return level.noCollision(vehicle, box.move(dx, 1.02, dz));
    }

    private static double clampAxis(double val, double limit) {
        if (val > limit) return limit;
        if (val < -limit) return -limit;
        return val;
    }

    private static double clamp(double val, double min, double max) {
        if (val < min) return min;
        if (val > max) return max;
        return val;
    }
}
