package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;

public final class MovementFeatures {
    private static int autoBoostCooldown = 0;
    private static int swapCooldown = 0;
    private static int hoverAntiKickTicks = 0;
    private static int boatAntiKickTicks = 0;
    private static int hudTicks = 0;

    private static int afkIdleTicks = 0;
    private static float lastAfkYaw = Float.NaN;
    private static float lastAfkPitch = Float.NaN;
    private static int afkSign = 1;

    private static boolean prevOnGroundForReverse = false;
    private static boolean clickLookupDone = false;
    private static Method cachedClickMethod = null;
    private static Object cachedPickupEnum = null;

    private MovementFeatures() {}

    public static void resetCounters() {
        autoBoostCooldown = 0;
        swapCooldown = 0;
        hoverAntiKickTicks = 0;
        boatAntiKickTicks = 0;
        hudTicks = 0;
        afkIdleTicks = 0;
        prevOnGroundForReverse = false;
    }

    public static void onAiStepTail(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();

       // Отложенное открытие меню по команде .mv или по назначенной клавише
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

        // Обновляем состояние нажатия прыжка ровно 1 раз за тик
        boolean jumpDown = player.input != null && player.input.keyPresses.jump();
        boolean jumpPressed = jumpDown && !LavaSpoofState.wasJumping;
        LavaSpoofState.wasJumping = jumpDown;
        LavaSpoofState.jumpDownThisTick = jumpDown;
        LavaSpoofState.jumpPressedThisTick = jumpPressed;

        if (autoBoostCooldown > 0) autoBoostCooldown--;
        if (swapCooldown > 0) swapCooldown--;

        if (!player.isAlive()) {
            prevOnGroundForReverse = false;
            return;
        }

        boolean screenOpen = mc.gui.screen() != null;

        // Во время активной пакетной подмены не вмешиваемся в физику
        if (!LavaSpoofState.isActive()) {
            handleAlwaysSprint(player);
            handleFluidFeatures(player, jumpDown);
            handleMovementHelpers(player, jumpDown, screenOpen);
            handleElytraFeatures(player, jumpDown, jumpPressed, screenOpen);
            handleVehicleFeatures(player, jumpDown);
            handleAntiAfk(player, screenOpen);
        }

        handleMiniHud(player);
        prevOnGroundForReverse = player.onGround();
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

        // 1. Ходьба по воде и лаве (Jesus)
        if (ModConfig.jesusEnabled && !shiftDown) {
            Level level = player.level();
            if (inWater || inLava) {
                BlockPos feet = player.blockPosition();
                FluidState aboveFluid = level.getFluidState(feet.above());
                if (!aboveFluid.isEmpty()) {
                    Vec3 dm = player.getDeltaMovement();
                    player.setDeltaMovement(dm.x, Math.max(dm.y, 0.14), dm.z);
                } else {
                    FluidState feetFluid = level.getFluidState(feet);
                    if (!feetFluid.isEmpty()) {
                        double surfaceY = feet.getY() + feetFluid.getHeight(level, feet);
                        if (player.getY() < surfaceY + 0.05) {
                            player.setPos(player.getX(), surfaceY, player.getZ());
                        }
                        Vec3 dm = player.getDeltaMovement();
                        if (jumpDown) {
                            triggerJump(player);
                        } else {
                            player.setDeltaMovement(dm.x, 0.0, dm.z);
                            player.setOnGround(true);
                            player.resetFallDistance();
                        }
                    }
                }
                return;
            } else {
                BlockPos below = BlockPos.containing(player.getX(), player.getY() - 0.12, player.getZ());
                FluidState belowFluid = level.getFluidState(below);
                FluidState curFluid = level.getFluidState(player.blockPosition());
                Vec3 dm = player.getDeltaMovement();
                if (!belowFluid.isEmpty() && curFluid.isEmpty() && dm.y <= 0.0) {
                    double surfaceY = below.getY() + belowFluid.getHeight(level, below);
                    if (player.getY() <= surfaceY + 0.15) {
                        player.setPos(player.getX(), surfaceY, player.getZ());
                        if (jumpDown) {
                            triggerJump(player);
                        } else {
                            player.setDeltaMovement(dm.x, 0.0, dm.z);
                            player.setOnGround(true);
                            player.resetFallDistance();
                        }
                        return;
                    }
                }
            }
        }

        // 2. Авто-быстрое плавание в воде (поза дельфина)
        if (ModConfig.autoFastSwimEnabled && inWater && forward && !shiftDown) {
            if (!player.isSprinting()) {
                player.setSprinting(true);
            }
            if (player.isUnderWater() && !player.isSwimming()) {
                player.setSwimming(true);
            }
        }

        // 3. Быстрое погружение при зажатом Shift
        if (ModConfig.fastSinkEnabled && (inWater || inLava) && shiftDown && !player.onGround()) {
            Vec3 dm = player.getDeltaMovement();
            player.setDeltaMovement(dm.x, Math.min(dm.y, -0.35), dm.z);
        }

        // 4. Ускорение в воде и лаве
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
            return;
        }

        boolean inFluid = player.isInWater() || player.isInLava();
        boolean shiftDown = player.input != null && player.input.keyPresses.shift();
        Vec3 moveDir = getHorizontalMoveDir(player);

        // 1. Быстрые лестницы и зависание на лестнице без Shift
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

        // 2. Лазание по стенам (Spider)
        if (ModConfig.spiderEnabled && !inFluid && !player.onClimbable()
                && player.horizontalCollision && moveDir != null && !shiftDown) {
            Vec3 dm = player.getDeltaMovement();
            player.setDeltaMovement(dm.x, Math.max(dm.y, 0.22), dm.z);
        }

        // 3. Контроль в воздухе (Air Strafe)
        if (ModConfig.airStrafeEnabled && !player.onGround() && !inFluid && !player.onClimbable()) {
            Vec3 dm = player.getDeltaMovement();
            double horizSpeed = Math.hypot(dm.x, dm.z);
            if (moveDir != null) {
                double desired = Math.max(horizSpeed, player.isSprinting() ? 0.28 : 0.21);
                player.setDeltaMovement(moveDir.x * desired, dm.y, moveDir.z * desired);
            } else if (horizSpeed > 0.02) {
                // Точная остановка в воздухе без пролёта мимо блока
                player.setDeltaMovement(dm.x * 0.55, dm.y, dm.z * 0.55);
            }
        }

        // 4. Мгновенный спуск (Reverse Step)
        if (ModConfig.reverseStepEnabled && prevOnGroundForReverse && !player.onGround()
                && !jumpDown && !inFluid && !player.onClimbable() && !shiftDown) {
            Vec3 dm = player.getDeltaMovement();
            if (dm.y <= 0.0 && dm.y > -0.6) {
                AABB box = player.getBoundingBox();
                boolean hasFloorBelow = !player.level().noCollision(player, box.move(0.0, -1.2, 0.0))
                        && player.level().noCollision(player, box.move(0.0, -0.05, 0.0));
                if (hasFloorBelow) {
                    player.setDeltaMovement(dm.x, -1.0, dm.z);
                }
            }
        }

        // 5. Автопрыжок с края (Parkour)
        if (ModConfig.parkourEnabled && !screenOpen && player.onGround() && !jumpDown
                && !shiftDown && !inFluid && moveDir != null) {
            AABB footCheck = player.getBoundingBox().move(0.0, -0.5, 0.0).inflate(-0.02, 0.0, -0.02);
            if (player.level().noCollision(player, footCheck)) {
                triggerJump(player);
            }
        }
    }

    private static void handleElytraFeatures(
            LocalPlayer player, boolean jumpDown, boolean jumpPressed, boolean screenOpen
    ) {
        if (player.isPassenger() || player.getAbilities().flying) {
            return;
        }

        boolean inFluid = player.isInWater() || player.isInLava();

        // 1. Авто-замена элитр на нагрудник (Auto Elytra Swap)
        if (ModConfig.autoElytraSwapEnabled && swapCooldown <= 0 && !screenOpen) {
            handleAutoElytraSwap(player, jumpDown, jumpPressed, inFluid);
        }

        boolean hasElytra = LavaSpoofState.hasUsableElytra(player);

        // 2. Автораскрытие при падении (Auto Deploy)
        if (ModConfig.autoDeployEnabled && hasElytra && !player.isFallFlying()
                && !player.onGround() && !inFluid
                && player.fallDistance >= 3.0F && player.getDeltaMovement().y < -0.35) {
            sendStartGlide(player);
        }

        // 3. Лёгкий взлёт с ровного места (Ground Takeoff: второе нажатие Space в воздухе)
        if (ModConfig.groundTakeoffEnabled && !screenOpen && hasElytra
                && jumpPressed && !player.onGround() && !player.isFallFlying() && !inFluid) {
            sendStartGlide(player);
            Vec3 look = player.getLookAngle();
            double launchY = Math.max(0.45, look.y * 0.5 + 0.3);
            player.setDeltaMovement(look.x * 0.6, launchY, look.z * 0.6);
            if (LavaSpoofState.findFireworkHand(player) != null) {
                LavaSpoofState.startFireworkWait(player.level());
            }
        }

        // 4. Авто-прыжки на элитрах в тоннеле (Elytra Bounce)
        if (ModConfig.elytraBounceEnabled && !screenOpen && hasElytra && jumpDown && !inFluid) {
            if (player.onGround()) {
                player.setSprinting(true);
                triggerJump(player);
            } else if (!player.isFallFlying() && player.getDeltaMovement().y < 0.25) {
                sendStartGlide(player);
            }
        }

        if (!player.isFallFlying()) {
            hoverAntiKickTicks = 0;
            return;
        }

        // === Функции во время активного полёта на элитрах ===

        // 5. Круиз-контроль угла (Pitch Lock)
        if (ModConfig.pitchLockEnabled) {
            player.setXRot(ModConfig.pitchLockAngle);
        }

        boolean shiftDown = player.input != null && player.input.keyPresses.shift();

        // 6. Полный контроль элитр (Elytra Control / Креатив-полёт)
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
                // Микро-снижение раз в 40 тиков, чтобы ванильный сервер не кикал за "flying"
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
            // 7. Тормоз и зависание в воздухе (Air Brake / Hover)
            Vec3 dm = player.getDeltaMovement();
            hoverAntiKickTicks++;
            double vy = (hoverAntiKickTicks % 40 == 0) ? -0.04 : Math.max(-0.02, dm.y * 0.4);
            player.setDeltaMovement(dm.x * 0.55, vy, dm.z * 0.55);
        } else {
            hoverAntiKickTicks = 0;
        }

        // 8. Авто-фейерверк (Auto Boost)
        if (ModConfig.autoBoostEnabled && !ModConfig.elytraControlEnabled
                && !(ModConfig.airBrakeEnabled && shiftDown)
                && autoBoostCooldown <= 0 && !screenOpen) {
            double speedBps = player.getDeltaMovement().length() * 20.0;
            double threshold = ModConfig.uncapFireworkSpeed && ModConfig.maxFireworkSpeedBps > 0
                    ? Math.max(8.0, ModConfig.maxFireworkSpeedBps * 0.65)
                    : 22.0;
            if (speedBps < threshold) {
                InteractionHand hand = LavaSpoofState.findFireworkHand(player);
                Minecraft mc = Minecraft.getInstance();
                if (hand != null && mc.gameMode != null) {
                    mc.gameMode.useItem(player, hand);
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

        // 1. Ускорение транспорта (Entity Speed)
        if (ModConfig.entitySpeedEnabled && moveDir != null) {
            double speed = 0.35 * (ModConfig.entitySpeedPercent / 100.0);
            Vec3 vdm = vehicle.getDeltaMovement();
            vehicle.setDeltaMovement(moveDir.x * speed, vdm.y, moveDir.z * speed);
        }

        // 2. Полёт на лодке / транспорте (Boat Fly)
        if (ModConfig.boatFlyEnabled) {
            Vec3 vdm = vehicle.getDeltaMovement();
            double vx = moveDir != null
                    ? moveDir.x * (ModConfig.entitySpeedEnabled ? 0.35 * (ModConfig.entitySpeedPercent / 100.0) : 0.45)
                    : vdm.x * 0.6;
            double vz = moveDir != null
                    ? moveDir.z * (ModConfig.entitySpeedEnabled ? 0.35 * (ModConfig.entitySpeedPercent / 100.0) : 0.45)
                    : vdm.z * 0.6;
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
                    triggerJump(player);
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

    private static void handleAutoElytraSwap(
            LocalPlayer player, boolean jumpDown, boolean jumpPressed, boolean inFluid
    ) {
        if (player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()) {
            return;
        }

        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        boolean wearingElytra = chest.has(DataComponents.GLIDER);

        // В воздухе при прыжке или падении надеваем элитры
        boolean wantElytra = !player.onGround() && !inFluid && !player.isFallFlying()
                && (jumpPressed || (ModConfig.autoDeployEnabled && player.fallDistance >= 3.0F));
        if (wantElytra && !wearingElytra) {
            int slot = findUsableElytraSlot(player);
            if (slot != -1 && swapChestWithSlot(player, slot)) {
                swapCooldown = 15;
            }
            return;
        }

        // На земле (не в полёте) возвращаем нагрудник
        if (player.onGround() && !player.isFallFlying() && !jumpDown && wearingElytra) {
            int slot = findChestplateSlot(player);
            if (slot != -1 && swapChestWithSlot(player, slot)) {
                swapCooldown = 15;
            }
        }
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
        for (int i = 0; i < 36; i++) {
            ItemStack st = player.getInventory().getItem(i);
            if (st.isEmpty() || st.has(DataComponents.GLIDER)) {
                continue;
            }
            Equippable eq = st.get(DataComponents.EQUIPPABLE);
            if (eq != null && eq.slot() == EquipmentSlot.CHEST) {
                return i < 9 ? 36 + i : i;
            }
        }
        return -1;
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
            cachedClickMethod.invoke(gm, id, containerSlot, 0, cachedPickupEnum, player);
            cachedClickMethod.invoke(gm, id, 6, 0, cachedPickupEnum, player);
            cachedClickMethod.invoke(gm, id, containerSlot, 0, cachedPickupEnum, player);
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

    private static void sendStartGlide(LocalPlayer player) {
        player.connection.send(new ServerboundPlayerCommandPacket(
                player,
                ServerboundPlayerCommandPacket.Action.START_FALL_FLYING
        ));
        player.setOnGround(false);
        player.startFallFlying();
    }

    public static void triggerJump(LocalPlayer player) {
        double jumpY = 0.42;
        if (ModConfig.highJumpEnabled) {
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

        double rad = Math.toRadians(player.getYRot());
        double sin = Math.sin(rad);
        double cos = Math.cos(rad);

        double x = strafe * cos - forward * sin;
        double z = forward * cos + strafe * sin;
        double len = Math.hypot(x, z);
        return len > 1.0e-6 ? new Vec3(x / len, 0.0, z / len) : null;
    }
}
