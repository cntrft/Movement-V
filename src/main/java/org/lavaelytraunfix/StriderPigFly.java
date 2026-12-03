package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.SetbackTracker;

/**
 * Strider/Pig Fly (EXP-02 для GrimAC 2.3.75 / Minecraft 26.3):
 * Использует пропуск PacketEntityRideable / PacketEntityStrider в PacketPlayerSteer.tickPlayerWorld():
 * - Пропуск 1..N пакетов VEHICLE_MOVE при штатной отправке PLAYER_ROTATION выставляет lastDummy = true
 *   без затухания clientVelocity и с 0 флагами TickTimer / PacketOrderO / BadPacketsR / VehicleTimer / AimDuplicateLook.
 * - На следующем VEHICLE_MOVE MovementCheckRunner сбрасывает lastVehicleSwitch и выворачивает expand(-width)
 *   обратно в ±0.45 X/Z ребейз-бокс (полноценный hover dy=0 и всенаправленное WASD-перемещение с offset=0).
 * - При наличии стартового импульса вверх (слизь / выныривание из воды / откид, vy > 0.185) разгоняет
 *   вертикальный подъём по рекуррентной формуле Grim PredictionEngine (~1.83x за цикл).
 */
public final class StriderPigFly {
    private static int activeVehicleId = -1;
    private static Vec3 anchorPos = null;
    private static int dummyTicksSent = 0;
    private static volatile boolean suppressNextVehicleMove = false;
    private static boolean controllingVehicle = false;
    private static boolean missingRequiredStick = false;
    private static boolean ridingStrider = false;
    private static double trackedVelY = 0.0;
    private static int airborneTicks = 0;
    private static int setbackPauseTicks = 0;

    private StriderPigFly() {}

    public static void reset() {
        activeVehicleId = -1;
        anchorPos = null;
        dummyTicksSent = 0;
        suppressNextVehicleMove = false;
        controllingVehicle = false;
        missingRequiredStick = false;
        ridingStrider = false;
        trackedVelY = 0.0;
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
        return ModConfig.striderPigFlyEnabled && (controllingVehicle || missingRequiredStick);
    }

    public static String getHudStatusLine() {
        String mob = ridingStrider ? "STRIDER" : "PIG";
        if (missingRequiredStick) {
            String need = ridingStrider ? "удочку с искаж. грибом" : "удочку с морковью";
            return "§e§l[" + mob + "-FLY] §fВозьмите " + need + "!";
        }
        if (trackedVelY > 0.185 && ModConfig.striderFlyClimb) {
            return String.format(java.util.Locale.US, "§d§l[%s-FLY] §aClimb §7(vy=%.2f)", mob, trackedVelY);
        }
        return "§d§l[" + mob + "-FLY] §fHover §7(±" + ModConfig.clamp(ModConfig.striderFlyStepHundredths, 15, 44) + "см)";
    }

    public static void onServerVehicleTeleport() {
        anchorPos = null;
        dummyTicksSent = 0;
        suppressNextVehicleMove = false;
        trackedVelY = 0.0;
        setbackPauseTicks = 3;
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
        suppressNextVehicleMove = false;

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

        String path = BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()).getPath();
        ridingStrider = "strider".equals(path);
        Item requiredStick = ridingStrider ? Items.WARPED_FUNGUS_ON_A_STICK : Items.CARROT_ON_A_STICK;
        boolean holdingStick = player.getMainHandItem().is(requiredStick)
                || player.getOffhandItem().is(requiredStick);

        // GrimAC VehicleC + ванильный сервер требуют удочку в руке, иначе сервер применяет свою гравитацию и флаг VehicleC
        if (!holdingStick || vehicle.getControllingPassenger() != player) {
            missingRequiredStick = true;
            anchorPos = null;
            dummyTicksSent = 0;
            trackedVelY = 0.0;
            airborneTicks = 0;
            return;
        }

        if (setbackPauseTicks > 0) {
            setbackPauseTicks--;
            anchorPos = vehicle.position();
            return;
        }
        if (!SetbackTracker.hasPassed(250L)) {
            anchorPos = vehicle.position();
            dummyTicksSent = 0;
            return;
        }

        controllingVehicle = true;
        Vec3 livePos = vehicle.position();
        double liveVy = vehicle.getDeltaMovement().y;
        if (liveVy > 0.185) {
            trackedVelY = Math.max(trackedVelY, liveVy);
        }

        if (vehicle.getId() != activeVehicleId || anchorPos == null || livePos.distanceToSqr(anchorPos) > 4.0) {
            activeVehicleId = vehicle.getId();
            anchorPos = livePos;
            dummyTicksSent = 0;
            airborneTicks = 0;
        }

        Level level = player.level();
        boolean climbActive = jumpDown && ModConfig.striderFlyClimb && trackedVelY > 0.185;
        int baseDummy = ModConfig.clamp(ModConfig.striderFlyDummyTicks, 1, 5);
        int requiredDummy = climbActive ? Math.max(baseDummy, 2) : baseDummy;

        AABB anchorBox = vehicle.getBoundingBox().move(
                anchorPos.x - vehicle.getX(),
                anchorPos.y - vehicle.getY(),
                anchorPos.z - vehicle.getZ()
        );
        boolean isAirborne = level.noCollision(vehicle, anchorBox.move(0.0, -0.05, 0.0))
                && !vehicle.isInWater()
                && !vehicle.isInLava();
        if (isAirborne) {
            airborneTicks++;
        } else {
            airborneTicks = 0;
        }

        // Фаза 1: Dummy-тики — шлём штатный PLAYER_ROTATION, отменяем VEHICLE_MOVE, удерживаем моба в anchorPos
        if (dummyTicksSent < requiredDummy) {
            vehicle.setPos(anchorPos.x, anchorPos.y, anchorPos.z);
            vehicle.setDeltaMovement(Vec3.ZERO);
            vehicle.resetFallDistance();
            suppressNextVehicleMove = true;
            dummyTicksSent++;
            return;
        }

        // Фаза 2: Move-тик — GrimAC обработает этот VEHICLE_MOVE с lastDummy=true (rebase ±0.45 + hover dy=0 + climb)
        double maxSafeRebase = Math.max(0.10, vehicle.getBbWidth() * 0.5 - 0.02);
        double desiredStep = ModConfig.clamp(ModConfig.striderFlyStepHundredths, 15, 44) / 100.0;
        double horizStep = Math.min(desiredStep, maxSafeRebase);

        Vec3 moveDir = MovementFeatures.getHorizontalMoveDir(player);
        double dx = 0.0;
        double dz = 0.0;
        if (moveDir != null) {
            dx = clampAxis(moveDir.x * horizStep, maxSafeRebase);
            dz = clampAxis(moveDir.z * horizStep, maxSafeRebase);
        }

        double dy = 0.0;
        boolean pitchDescend = ModConfig.striderFlyPitchDescend
                && moveDir != null
                && !jumpDown
                && player.getXRot() > 35.0F;

        if (pitchDescend) {
            dy = -0.16;
            trackedVelY = 0.0;
            airborneTicks = 0;
        } else if (jumpDown && ModConfig.striderFlyClimb) {
            if (!ModConfig.moveFixEnabled) {
                dy = 0.32;
            } else if (trackedVelY > 0.185) {
                // Точная рекуррентная формула GrimAC 2.3.75 (PredictionEngine.java:568)
                double v0 = trackedVelY * 0.98;
                double maxAllowedDy = v0 + (v0 - 0.08) * 0.91;
                dy = Math.min(0.52, Math.max(0.0, maxAllowedDy - 0.008));
                trackedVelY = Math.max(0.0, (dy - 0.08) * 0.98);
            } else if (vehicle.isInWater() || vehicle.isInLava()) {
                dy = 0.05;
            } else {
                dy = 0.0;
            }
        } else {
            trackedVelY = 0.0;
        }

        // Анти-кик от ванильного allow-flight: false (aboveGroundVehicleTickCount >= 80)
        if (ModConfig.striderFlyAntiKick && isAirborne && airborneTicks >= 35 && dy >= -0.03125 && dy <= 0.0) {
            dy = -0.04;
            airborneTicks = 0;
        }

        // Проверка коллизий с плавным скольжением вдоль стен
        if (dy != 0.0 && !level.noCollision(vehicle, anchorBox.move(0.0, dy, 0.0))) {
            if (dy > 0.0) {
                trackedVelY = 0.0;
            }
            dy = 0.0;
        }
        if ((dx != 0.0 || dz != 0.0) && !level.noCollision(vehicle, anchorBox.move(dx, dy, dz))) {
            boolean xOk = dx != 0.0 && level.noCollision(vehicle, anchorBox.move(dx, dy, 0.0));
            boolean zOk = dz != 0.0 && level.noCollision(vehicle, anchorBox.move(0.0, dy, dz));
            if (xOk && !zOk) {
                dz = 0.0;
            } else if (zOk && !xOk) {
                dx = 0.0;
            } else {
                dx = 0.0;
                dz = 0.0;
            }
        }

        Vec3 nextPos = anchorPos.add(dx, dy, dz);
        anchorPos = nextPos;
        vehicle.setPos(nextPos.x, nextPos.y, nextPos.z);
        vehicle.setDeltaMovement(Vec3.ZERO);
        vehicle.resetFallDistance();
        suppressNextVehicleMove = false;
        dummyTicksSent = 0;
    }

    private static double clampAxis(double val, double limit) {
        if (val > limit) return limit;
        if (val < -limit) return -limit;
        return val;
    }
}
