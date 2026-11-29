package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;

public final class MovementFeatures {
    public static final float BOUNCE_OPTIMAL_PITCH = 78.0F;

    private static int autoBoostCooldown = 0;
    private static int swapCooldown = 0;
    private static int groundedTicks = 0;
    private static int groundJumpWindowTicks = 0;
    private static boolean wasOnGroundLastTick = false;
    private static double smoothStepTargetY = Double.NaN;
    private static int lastArmorSlot = -1;
    private static int hoverAntiKickTicks = 0;
    private static int boatAntiKickTicks = 0;
    private static int hudTicks = 0;

    private static int afkIdleTicks = 0;
    private static float lastAfkYaw = Float.NaN;
    private static float lastAfkPitch = Float.NaN;
    private static int afkSign = 1;

    private static boolean clickLookupDone = false;
    private static Method cachedClickMethod = null;
    private static Object cachedPickupEnum = null;

    private MovementFeatures() {}

    public static void resetCounters() {
        autoBoostCooldown = 0;
        swapCooldown = 0;
        groundedTicks = 0;
        groundJumpWindowTicks = 0;
        wasOnGroundLastTick = false;
        smoothStepTargetY = Double.NaN;
        hoverAntiKickTicks = 0;
        boatAntiKickTicks = 0;
        hudTicks = 0;
        afkIdleTicks = 0;
        FreeCameraState.reset();
    }

    public static boolean isElytraBouncing(LocalPlayer player) {
        if (!ModConfig.elytraBounceEnabled
                || LavaSpoofState.isActive()
                || player == null
                || !player.isAlive()
                || player.isPassenger()
                || player.getAbilities().flying
                || player.isInWater()
                || player.isInLava()
                || player.input == null
                || !player.input.keyPresses.jump()
                || Minecraft.getInstance().gui.screen() != null) {
            return false;
        }
        return LavaSpoofState.hasUsableElytra(player);
    }

    public static void onAiStepTail(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();

        if (LavaSpoofState.openConfigNextTick) {
            LavaSpoofState.openConfigNextTick = false;
            mc.gui.setScreen(new ConfigScreen(null));
        } else if (MovementVClient.OPEN_MENU_KEY != null) {
            while (MovementVClient.OPEN_MENU_KEY.consumeClick()) {
                if (mc.gui.screen() == null) {
                    mc.gui.setScreen(new ConfigScreen(null));
                }
            }
        }

        boolean jumpDown = player.input != null && player.input.keyPresses.jump();
        boolean jumpPressed = jumpDown && !LavaSpoofState.wasJumping;
        LavaSpoofState.wasJumping = jumpDown;
        LavaSpoofState.jumpDownThisTick = jumpDown;
        LavaSpoofState.jumpPressedThisTick = jumpPressed;

        if (autoBoostCooldown > 0) autoBoostCooldown--;
        if (swapCooldown > 0) swapCooldown--;
        if (groundJumpWindowTicks > 0) groundJumpWindowTicks--;

        if (!player.isAlive()) {
            groundedTicks = 0;
            groundJumpWindowTicks = 0;
            wasOnGroundLastTick = false;
            smoothStepTargetY = Double.NaN;
            return;
        }

        // Отличаем первый прыжок с земли от второго нажатия пробела в воздухе
        boolean firstJumpFromGround = jumpPressed && wasOnGroundLastTick;
        boolean midAirJumpPressed = jumpPressed && !wasOnGroundLastTick && !player.onGround();

        if (firstJumpFromGround) {
            groundJumpWindowTicks = 12;
        } else if (player.onGround() && !jumpDown) {
            groundJumpWindowTicks = 0;
        }

        if (player.onGround() && !player.isFallFlying() && !jumpDown) {
            groundedTicks = Math.min(groundedTicks + 1, 20);
        } else {
            groundedTicks = 0;
        }

        boolean screenOpen = mc.gui.screen() != null;

        // Обновляем свободную камеру от 3-го лица
        FreeCameraState.tick(player);

        if (!LavaSpoofState.isActive()) {
            handleAlwaysSprint(player);
            handleFluidFeatures(player, jumpDown);
            handleMovementHelpers(player, jumpDown, screenOpen);
            handleElytraFeatures(player, jumpDown, midAirJumpPressed, screenOpen);
            handleVehicleFeatures(player, jumpDown);
            handleAntiAfk(player, screenOpen);
        } else {
            smoothStepTargetY = Double.NaN;
        }

        handleMiniHud(player);
        wasOnGroundLastTick = player.onGround();
    }

    private static void handleAlwaysSprint(LocalPlayer player) {
        if (!ModConfig.alwaysSprintEnabled
                || player.isSprinting()
                || player.input == null
                || !player.input.keyPresses.forward()
                || player.input.keyPresses.backward()
                || player.isShiftKeyDown()
                || (player.isUsingItem() && !ModConfig.noSlowEnabled)
                || player.horizontalCollision
                || player.isFallFlying()
                || player.isPassenger()
                || player.hasEffect(MobEffects.BLINDNESS)) {
            return;
        }

        if (player.getFoodData().getFoodLevel() > 6 || player.getAbilities().mayfly) {
            player.setSprinting(true);
        }
    }

    private static void handleFluidFeatures(LocalPlayer player, boolean jumpDown) {
        if (player.isFallFlying() || player.isPassenger() || player.getAbilities().flying) {
            return;
        }

        boolean inWater = player.isInWater();
        boolean inLava = player.isInLava();
        boolean shiftDown = player.input != null && player.input.keyPresses.shift();
        boolean forward = player.input != null && player.input.keyPresses.forward();

        if (ModConfig.jesusEnabled && !shiftDown && (inWater || inLava)) {
            Vec3 dm = player.getDeltaMovement();
            player.setDeltaMovement(dm.x, Math.max(dm.y, 0.16), dm.z);
            return;
        }

        if (ModConfig.autoFastSwimEnabled && inWater && forward && !shiftDown) {
            if (!player.isSprinting()) {
                player.setSprinting(true);
            }
            if (player.isUnderWater() && !player.isSwimming()) {
                player.setSwimming(true);
            }
        }

        if (ModConfig.fastSinkEnabled && (inWater || inLava) && shiftDown && !player.onGround()) {
            Vec3 dm = player.getDeltaMovement();
            player.setDeltaMovement(dm.x, Math.min(dm.y, -0.35), dm.z);
        }

        if (ModConfig.fluidSpeedEnabled && (inWater || inLava)) {
            Vec3 moveDir = getHorizontalMoveDir(player);
            if (moveDir != null) {
                double mult = ModConfig.fluidSpeedPercent / 100.0;
                double targetSpeed = Math.min(0.65, (inLava ? 0.16 : 0.22) * mult);
                Vec3 dm = player.getDeltaMovement();
                double newY = dm.y;
                if (player.isSwimming() && !shiftDown && !jumpDown) {
                    double lookY = player.getLookAngle().y;
                    newY = Math.max(-0.45, Math.min(0.45, lookY * targetSpeed));
                }
                player.setDeltaMovement(moveDir.x * targetSpeed, newY, moveDir.z * targetSpeed);
            }
        }
    }

    private static void handleMovementHelpers(LocalPlayer player, boolean jumpDown, boolean screenOpen) {
        if (player.isPassenger() || player.isFallFlying() || player.getAbilities().flying) {
            smoothStepTargetY = Double.NaN;
            return;
        }

        boolean inFluid = player.isInWater() || player.isInLava();
        boolean shiftDown = player.input != null && player.input.keyPresses.shift();
        Vec3 moveDir = getHorizontalMoveDir(player);

        // 1. Плавный Авто-шаг (Step) — поднимает за 2–3 тика вместо резкого телепорта
        handleSmoothStep(player, moveDir, jumpDown, shiftDown, inFluid);

        // 2. Быстрые лестницы и зависание без Shift
        if (ModConfig.fastClimbEnabled && player.onClimbable()) {
            Vec3 dm = player.getDeltaMovement();
            if (!shiftDown) {
                if (jumpDown || (player.input != null && player.input.keyPresses.forward() && player.horizontalCollision)) {
                    player.setDeltaMovement(dm.x, 0.28, dm.z);
                } else if (moveDir == null && dm.y < 0.0) {
                    player.setDeltaMovement(dm.x, 0.0, dm.z);
                }
            }
        }

        // 3. Лазание по стенам (Spider)
        if (ModConfig.spiderEnabled && !inFluid && !player.onClimbable()
                && Double.isNaN(smoothStepTargetY)
                && player.horizontalCollision && moveDir != null && !shiftDown) {
            Vec3 dm = player.getDeltaMovement();
            player.setDeltaMovement(dm.x, Math.max(dm.y, 0.22), dm.z);
        }

        // 4. Контроль в воздухе (Air Strafe)
        if (ModConfig.airStrafeEnabled && !player.onGround() && !inFluid && !player.onClimbable()
                && Double.isNaN(smoothStepTargetY) && !isElytraBouncing(player)) {
            Vec3 dm = player.getDeltaMovement();
            double horizSpeed = Math.hypot(dm.x, dm.z);
            if (moveDir != null) {
                double desired = Math.max(horizSpeed, player.isSprinting() ? 0.28 : 0.21);
                player.setDeltaMovement(moveDir.x * desired, dm.y, moveDir.z * desired);
            } else if (horizSpeed > 0.02) {
                player.setDeltaMovement(dm.x * 0.55, dm.y, dm.z * 0.55);
            }
        }

        // 5. Ещё более плавный быстрый спуск (Reverse Step)
        if (ModConfig.reverseStepEnabled && !player.onGround()
                && Double.isNaN(smoothStepTargetY)
                && !jumpDown && !inFluid && !player.onClimbable() && !shiftDown
                && player.fallDistance < 2.0F) {
            Vec3 dm = player.getDeltaMovement();
            if ((wasOnGroundLastTick || dm.y < -0.04) && dm.y <= 0.0 && dm.y > -0.34) {
                AABB box = player.getBoundingBox();
                boolean hasFloorBelow = !player.level().noCollision(player, box.move(0.0, -1.5, 0.0))
                        && player.level().noCollision(player, box.move(0.0, -0.04, 0.0));
                if (hasFloorBelow) {
                    player.setDeltaMovement(dm.x, Math.max(-0.34, dm.y - 0.14), dm.z);
                }
            }
        }

        // 6. Автопрыжок с края (Parkour)
        if (ModConfig.parkourEnabled && !screenOpen && player.onGround() && !jumpDown
                && !shiftDown && !inFluid && moveDir != null && Double.isNaN(smoothStepTargetY)) {
            AABB footCheck = player.getBoundingBox().move(0.0, -0.5, 0.0).inflate(-0.02, 0.0, -0.02);
            if (player.level().noCollision(player, footCheck)) {
                triggerJump(player, true);
            }
        }
    }

    private static void handleSmoothStep(
            LocalPlayer player, Vec3 moveDir, boolean jumpDown, boolean shiftDown, boolean inFluid
    ) {
        if (!ModConfig.stepEnabled || shiftDown || jumpDown || inFluid || player.onClimbable() || moveDir == null) {
            smoothStepTargetY = Double.NaN;
            return;
        }

        Level level = player.level();
        AABB box = player.getBoundingBox();

        // Если уже в процессе плавного шага — продолжаем мягкий подъём
        if (!Double.isNaN(smoothStepTargetY)) {
            double rem = smoothStepTargetY - player.getY();
            if (rem <= 0.01) {
                smoothStepTargetY = Double.NaN;
                return;
            }
            double lift = Math.min(0.35, rem);
            if (!level.noCollision(player, box.move(0.0, lift, 0.0))) {
                smoothStepTargetY = Double.NaN;
                return;
            }
            double nx = player.getX();
            double nz = player.getZ();
            double ny = player.getY() + lift;

            // На последнем тике мягко переносим на уступ, чтобы не терять спринт
            if (rem <= 0.35) {
                double nudge = 0.08;
                if (level.noCollision(player, box.move(moveDir.x * nudge, lift, moveDir.z * nudge))) {
                    nx += moveDir.x * nudge;
                    nz += moveDir.z * nudge;
                }
                smoothStepTargetY = Double.NaN;
            }

            player.setPos(nx, ny, nz);
            Vec3 dm = player.getDeltaMovement();
            double horiz = Math.max(Math.hypot(dm.x, dm.z), player.isSprinting() ? 0.24 : 0.18);
            player.setDeltaMovement(moveDir.x * horiz, 0.0, moveDir.z * horiz);
            player.resetFallDistance();
            return;
        }

        if (!player.onGround()) {
            return;
        }

        double maxStep = ModConfig.stepHeightTenths / 10.0;
        if (maxStep <= 0.6) {
            return;
        }

        // Проверяем препятствие прямо перед игроком (в пределах 0.22 блока)
        double probe = 0.22;
        if (level.noCollision(player, box.move(moveDir.x * probe, 0.02, moveDir.z * probe))) {
            return;
        }

        // Ищем минимальную высоту уступа > 0.6 (ступеньки и полублоки обрабатывает ваниль)
        for (double dy = 0.625; dy <= maxStep + 0.001; dy += 0.0625) {
            if (!level.noCollision(player, box.move(0.0, dy, 0.0))) {
                break; // Упёрлись в потолок
            }
            if (level.noCollision(player, box.move(moveDir.x * probe, dy, moveDir.z * probe))) {
                smoothStepTargetY = player.getY() + dy;
                double firstLift = Math.min(0.35, dy);
                player.setPos(player.getX(), player.getY() + firstLift, player.getZ());
                Vec3 dm = player.getDeltaMovement();
                double horiz = Math.max(Math.hypot(dm.x, dm.z), player.isSprinting() ? 0.24 : 0.18);
                player.setDeltaMovement(moveDir.x * horiz, 0.0, moveDir.z * horiz);
                player.resetFallDistance();
                if (dy <= 0.35) {
                    smoothStepTargetY = Double.NaN;
                }
                return;
            }
        }
    }

    private static void handleElytraFeatures(
            LocalPlayer player, boolean jumpDown, boolean midAirJumpPressed, boolean screenOpen
    ) {
        if (player.isPassenger() || player.getAbilities().flying) {
            return;
        }

        boolean inFluid = player.isInWater() || player.isInLava();

        // 1. Авто-броня: срабатывает только при повторном нажатии пробела в воздухе
        if (ModConfig.autoElytraSwapEnabled && !screenOpen) {
            handleAutoElytraSwap(player, midAirJumpPressed, inFluid);
        }

        boolean hasElytra = LavaSpoofState.hasUsableElytra(player);

        // 2. Автораскрытие в последний момент (при необходимости само меняет нагрудник на элитры)
        if (ModConfig.autoDeployEnabled && !player.isFallFlying() && !player.onGround()
                && !inFluid && player.fallDistance >= 3.5F && player.getDeltaMovement().y < -0.35) {
            handleLastMomentAutoDeploy(player);
            hasElytra = LavaSpoofState.hasUsableElytra(player);
        }

        // 3. С земли (2x Прыжок): запускается ТОЛЬКО при втором нажатии пробела подряд (в пределах 12 тиков)
        if (ModConfig.groundTakeoffEnabled && !ModConfig.antiMovedWronglyEnabled
                && !screenOpen && hasElytra && midAirJumpPressed
                && groundJumpWindowTicks > 0
                && !player.isFallFlying() && !inFluid
                && !ModConfig.elytraBounceEnabled) {
            groundJumpWindowTicks = 0;
            InteractionHand fwHand = LavaSpoofState.findFireworkHand(player);
            LavaSpoofState.startGroundTakeoff(player.level(), fwHand);
            return;
        }

        // 4. Элитры-прыжки (оптимальный скрытый угол 78°)
        if (ModConfig.elytraBounceEnabled && !screenOpen && jumpDown && !inFluid) {
            if (!hasElytra && ModConfig.autoElytraSwapEnabled) {
                equipElytraNow(player);
                hasElytra = LavaSpoofState.hasUsableElytra(player);
            }
            if (hasElytra) {
                if (player.input != null && player.input.keyPresses.forward()) {
                    player.setSprinting(true);
                }
                if (player.onGround()) {
                    triggerJump(player, false);
                } else if (!player.isFallFlying()) {
                    sendStartGlide(player);
                }
            }
        }

        if (!player.isFallFlying()) {
            hoverAntiKickTicks = 0;
            return;
        }

        // 5. Круиз-контроль угла (Pitch Lock)
        if (ModConfig.pitchLockEnabled && !isElytraBouncing(player)) {
            player.setXRot(ModConfig.pitchLockAngle);
        }

        boolean shiftDown = player.input != null && player.input.keyPresses.shift();

        // 6. Полный контроль элитр (Elytra Control)
        if (ModConfig.elytraControlEnabled) {
            double speed = ModConfig.elytraControlSpeedBps / 20.0;
            Vec3 moveDir = getHorizontalMoveDir(player);
            double vx = moveDir != null ? moveDir.x * speed : 0.0;
            double vz = moveDir != null ? moveDir.z * speed : 0.0;
            double vy;
            if (jumpDown && !shiftDown) {
                vy = speed * 0.65;
                hoverAntiKickTicks = 0;
            } else if (shiftDown && !jumpDown) {
                vy = -speed * 0.65;
                hoverAntiKickTicks = 0;
            } else {
                hoverAntiKickTicks++;
                if (hoverAntiKickTicks >= 40) {
                    hoverAntiKickTicks = 0;
                    vy = -0.04;
                } else {
                    vy = 0.0;
                }
            }
            player.setDeltaMovement(vx, vy, vz);
        } else if (ModConfig.airBrakeEnabled && shiftDown) {
            // 7. Плавный, но уверенный тормоз и зависание (0.42 за тик)
            Vec3 dm = player.getDeltaMovement();
            double nx = Math.abs(dm.x) < 0.04 ? 0.0 : dm.x * 0.42;
            double nz = Math.abs(dm.z) < 0.04 ? 0.0 : dm.z * 0.42;
            hoverAntiKickTicks++;
            double ny = (hoverAntiKickTicks % 40 == 0) ? -0.04 : (Math.abs(dm.y) < 0.04 ? 0.0 : dm.y * 0.42);
            player.setDeltaMovement(nx, ny, nz);
        } else {
            hoverAntiKickTicks = 0;
        }

        // 8. Авто-фейерверк (Auto Boost)
        if (ModConfig.autoBoostEnabled && !ModConfig.elytraControlEnabled
                && !(ModConfig.airBrakeEnabled && shiftDown)
                && !isElytraBouncing(player)
                && autoBoostCooldown <= 0 && !screenOpen) {
            double speedBps = player.getDeltaMovement().length() * 20.0;
            double threshold = ModConfig.uncapFireworkSpeed && ModConfig.maxFireworkSpeedBps > 0
                    ? Math.max(8.0, ModConfig.maxFireworkSpeedBps * 0.65)
                    : 22.0;
            if (speedBps < threshold) {
                InteractionHand hand = LavaSpoofState.findFireworkHand(player);
                Minecraft mc = Minecraft.getInstance();
                if (hand != null && mc.gameMode != null) {
                    LavaSpoofState.sendingInternalUseItem = true;
                    try {
                        mc.gameMode.useItem(player, hand);
                    } finally {
                        LavaSpoofState.sendingInternalUseItem = false;
                    }
                    autoBoostCooldown = 25;
                }
            }
        }

        // 9. Защита от удара о стену (No Kinetic Damage)
        if (ModConfig.noKineticDamageEnabled) {
            Vec3 dm = player.getDeltaMovement();
            double speedSq = dm.lengthSqr();
            if (speedSq > 0.36) {
                AABB predicted = player.getBoundingBox().move(dm.scale(1.5));
                if (!player.level().noCollision(player, predicted)) {
                    double scale = 0.25 / Math.sqrt(speedSq);
                    player.setDeltaMovement(dm.scale(scale));
                }
            }
        }
    }

    private static void handleLastMomentAutoDeploy(LocalPlayer player) {
        Vec3 dm = player.getDeltaMovement();
        double fallSpeed = -dm.y;
        double distToGround = measureDistanceToGround(player, 20.0);
        double triggerDist = Math.max(2.6, fallSpeed * 3.8 + 1.4);
        if (distToGround > triggerDist) {
            return;
        }

        if (!LavaSpoofState.hasUsableElytra(player)) {
            equipElytraNow(player);
        }
        if (!LavaSpoofState.hasUsableElytra(player)) {
            return;
        }

        sendStartGlide(player);
        if (distToGround < 3.2) {
            player.setDeltaMovement(dm.x, Math.max(dm.y, -0.22), dm.z);
        }
    }

    private static double measureDistanceToGround(LocalPlayer player, double maxScan) {
        AABB box = player.getBoundingBox();
        for (double d = 0.25; d <= maxScan; d += 0.25) {
            if (!player.level().noCollision(player, box.move(0.0, -d, 0.0))) {
                return d;
            }
        }
        return maxScan + 1.0;
    }

    private static void handleAutoElytraSwap(
            LocalPlayer player, boolean midAirJumpPressed, boolean inFluid
    ) {
        if (swapCooldown > 0
                || player.containerMenu != player.inventoryMenu
                || !player.containerMenu.getCarried().isEmpty()) {
            return;
        }

        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        boolean wearingElytra = chest.has(DataComponents.GLIDER);

        if (!wearingElytra && !inFluid && !player.isFallFlying() && midAirJumpPressed) {
            if (equipElytraNow(player)) {
                swapCooldown = 4;
                if (!ModConfig.groundTakeoffEnabled) {
                    sendStartGlide(player);
                }
            }
            return;
        }

        if (wearingElytra && !player.isFallFlying() && groundedTicks >= 3) {
            if (equipChestplateNow(player)) {
                swapCooldown = 4;
            }
        }
    }

    public static boolean equipElytraNow(LocalPlayer player) {
        if (LavaSpoofState.hasUsableElytra(player)) {
            return true;
        }
        if (player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()) {
            return false;
        }
        int slot = findUsableElytraSlot(player);
        if (slot != -1 && swapChestWithSlot(player, slot)) {
            lastArmorSlot = slot;
            return true;
        }
        return false;
    }

    public static boolean equipChestplateNow(LocalPlayer player) {
        if (player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()) {
            return false;
        }
        int slot = findChestplateSlot(player);
        return slot != -1 && swapChestWithSlot(player, slot);
    }

    private static int findUsableElytraSlot(LocalPlayer player) {
        for (int i = 0; i < 36; i++) {
            ItemStack st = player.getInventory().getItem(i);
            if (st.has(DataComponents.GLIDER)
                    && (!st.isDamageableItem() || st.getDamageValue() < st.getMaxDamage() - 1)) {
                return i < 9 ? 36 + i : i;
            }
        }
        return -1;
    }

    private static int findChestplateSlot(LocalPlayer player) {
        if (lastArmorSlot >= 9 && lastArmorSlot <= 44) {
            int invIdx = lastArmorSlot >= 36 ? lastArmorSlot - 36 : lastArmorSlot;
            ItemStack st = player.getInventory().getItem(invIdx);
            if (isChestplateItem(st)) {
                return lastArmorSlot;
            }
        }
        for (int i = 0; i < 36; i++) {
            if (isChestplateItem(player.getInventory().getItem(i))) {
                return i < 9 ? 36 + i : i;
            }
        }
        return -1;
    }

    private static boolean isChestplateItem(ItemStack st) {
        if (st.isEmpty() || st.has(DataComponents.GLIDER)) {
            return false;
        }
        Equippable eq = st.get(DataComponents.EQUIPPABLE);
        return eq != null && eq.slot() == EquipmentSlot.CHEST;
    }

    private static boolean swapChestWithSlot(LocalPlayer player, int containerSlot) {
        MultiPlayerGameMode gm = Minecraft.getInstance().gameMode;
        if (gm == null) {
            return false;
        }
        ensureClickMethod();
        if (cachedClickMethod == null || cachedPickupEnum == null) {
            return false;
        }
        try {
            int id = player.inventoryMenu.containerId;
            boolean chestWasEmpty = player.getItemBySlot(EquipmentSlot.CHEST).isEmpty();
            cachedClickMethod.invoke(gm, id, containerSlot, 0, cachedPickupEnum, player);
            cachedClickMethod.invoke(gm, id, 6, 0, cachedPickupEnum, player);
            if (!chestWasEmpty) {
                cachedClickMethod.invoke(gm, id, containerSlot, 0, cachedPickupEnum, player);
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void ensureClickMethod() {
        if (clickLookupDone) {
            return;
        }
        clickLookupDone = true;
        for (Method m : MultiPlayerGameMode.class.getMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 5
                    && p[0] == int.class && p[1] == int.class && p[2] == int.class
                    && p[3].isEnum()
                    && Player.class.isAssignableFrom(p[4])) {
                Object[] constants = p[3].getEnumConstants();
                if (constants == null) continue;
                for (Object c : constants) {
                    if ("PICKUP".equals(((Enum<?>) c).name())) {
                        cachedClickMethod = m;
                        cachedPickupEnum = c;
                        return;
                    }
                }
            }
        }
    }

    private static void handleVehicleFeatures(LocalPlayer player, boolean jumpDown) {
        if (!player.isPassenger()) {
            boatAntiKickTicks = 0;
            return;
        }
        Entity vehicle = player.getVehicle();
        if (vehicle == null || vehicle.getControllingPassenger() != player) {
            return;
        }

        boolean shiftDown = player.input != null && player.input.keyPresses.shift();
        Vec3 moveDir = getHorizontalMoveDir(player);

        if (ModConfig.entitySpeedEnabled && moveDir != null) {
            double speed = 0.35 * (ModConfig.entitySpeedPercent / 100.0);
            Vec3 vdm = vehicle.getDeltaMovement();
            vehicle.setDeltaMovement(moveDir.x * speed, vdm.y, moveDir.z * speed);
        }

        if (ModConfig.boatFlyEnabled) {
            Vec3 vdm = vehicle.getDeltaMovement();
            double horizSpeed = ModConfig.entitySpeedEnabled ? 0.35 * (ModConfig.entitySpeedPercent / 100.0) : 0.45;
            double vx = moveDir != null ? moveDir.x * horizSpeed : vdm.x * 0.6;
            double vz = moveDir != null ? moveDir.z * horizSpeed : vdm.z * 0.6;
            double vy;
            if (jumpDown && !shiftDown) {
                vy = 0.35;
                boatAntiKickTicks = 0;
            } else if (shiftDown && !jumpDown) {
                vy = -0.35;
                boatAntiKickTicks = 0;
            } else {
                boatAntiKickTicks++;
                if (boatAntiKickTicks >= 35) {
                    boatAntiKickTicks = 0;
                    vy = -0.04;
                } else {
                    vy = 0.0;
                }
            }
            vehicle.setDeltaMovement(vx, vy, vz);
            vehicle.resetFallDistance();
        }
    }

    private static void handleAntiAfk(LocalPlayer player, boolean screenOpen) {
        if (!ModConfig.antiAfkEnabled || screenOpen) {
            afkIdleTicks = 0;
            return;
        }

        boolean moved = getHorizontalMoveDir(player) != null
                || (player.input != null && (player.input.keyPresses.jump() || player.input.keyPresses.shift()));
        boolean rotated = !Float.isNaN(lastAfkYaw)
                && (Math.abs(player.getYRot() - lastAfkYaw) > 0.2F || Math.abs(player.getXRot() - lastAfkPitch) > 0.2F);

        if (moved || rotated) {
            afkIdleTicks = 0;
        } else {
            afkIdleTicks++;
            if (afkIdleTicks >= 1200) {
                afkIdleTicks = 0;
                player.setYRot(player.getYRot() + 0.8F * afkSign);
                afkSign = -afkSign;
                if (player.onGround() && !player.isShiftKeyDown()) {
                    triggerJump(player, false);
                }
            }
        }

        lastAfkYaw = player.getYRot();
        lastAfkPitch = player.getXRot();
    }

    private static void handleMiniHud(LocalPlayer player) {
        if (!ModConfig.hudEnabled) {
            return;
        }
        hudTicks++;
        if (hudTicks < 2) {
            return;
        }
        hudTicks = 0;

        double bps = player.getDeltaMovement().length() * 20.0;
        String text = String.format(
                "§bMovement V §7| §f%.1f бл/с §7| §fУгол: %.0f° §7| §aВкл: %d",
                bps, player.getXRot(), ModConfig.countActiveFeatures()
        );
        ChatCommands.sendOverlay(text);
    }

    public static void sendStartGlide(LocalPlayer player) {
        player.connection.send(new ServerboundMovePlayerPacket.Pos(
                player.getX(), player.getY(), player.getZ(), false, false
        ));
        player.connection.send(new ServerboundPlayerCommandPacket(
                player,
                ServerboundPlayerCommandPacket.Action.START_FALL_FLYING
        ));
        player.setOnGround(false);
        player.startFallFlying();
    }

    public static void triggerJump(LocalPlayer player, boolean allowHighJump) {
        double jumpY = 0.42;
        if (allowHighJump && ModConfig.highJumpEnabled) {
            jumpY *= (ModConfig.highJumpPercent / 100.0);
        }
        Vec3 dm = player.getDeltaMovement();
        double dx = dm.x;
        double dz = dm.z;
        if (player.isSprinting()) {
            double rad = Math.toRadians(player.getYRot());
            dx -= Math.sin(rad) * 0.2;
            dz += Math.cos(rad) * 0.2;
        }
        player.setDeltaMovement(dx, jumpY, dz);
        player.setOnGround(false);
    }

    public static Vec3 getHorizontalMoveDir(LocalPlayer player) {
        if (player.input == null) {
            return null;
        }
        double forward = (player.input.keyPresses.forward() ? 1.0 : 0.0)
                - (player.input.keyPresses.backward() ? 1.0 : 0.0);
        double strafe = (player.input.keyPresses.left() ? 1.0 : 0.0)
                - (player.input.keyPresses.right() ? 1.0 : 0.0);
        if (forward == 0.0 && strafe == 0.0) {
            return null;
        }

        float yaw = FreeCameraState.isCameraRelativeMove(player)
                ? FreeCameraState.camYaw
                : player.getYRot();
        double rad = Math.toRadians(yaw);
        double sin = Math.sin(rad);
        double cos = Math.cos(rad);

        double x = strafe * cos - forward * sin;
        double z = forward * cos + strafe * sin;
        double len = Math.hypot(x, z);
        return len > 1.0e-6 ? new Vec3(x / len, 0.0, z / len) : null;
    }
}
