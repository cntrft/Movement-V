package org.lavaelytraunfix;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.function.Predicate;

public final class MovementFeatures {
    public static final float BOUNCE_OPTIMAL_PITCH = 78.0F;

    private static int autoBoostCooldown = 0;
    private static int swapCooldown = 0;
    private static int mceCooldown = 0;
    private static boolean wasMiddleDown = false;
    private static boolean guiMoveHoldingKeys = false;

    private static int groundedTicks = 0;
    private static int groundJumpWindowTicks = 0;
    private static boolean wasOnGroundLastTick = false;
    private static double smoothStepTargetY = Double.NaN;
    private static int lastArmorSlot = -1;
    private static int hoverAntiKickTicks = 0;
    private static int boatAntiKickTicks = 0;
    private static int hudTicks = 0;

    private static boolean pitch40Climbing = false;
    private static double pitch40PeakY = Double.NaN;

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
        mceCooldown = 0;
        wasMiddleDown = false;
        guiMoveHoldingKeys = false;
        groundedTicks = 0;
        groundJumpWindowTicks = 0;
        wasOnGroundLastTick = false;
        smoothStepTargetY = Double.NaN;
        pitch40Climbing = false;
        pitch40PeakY = Double.NaN;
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

    public static void onAiStepHead(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        Screen screen = mc.gui != null ? mc.gui.screen() : null;

        if (!ModConfig.guiMoveEnabled || screen == null || !player.isAlive() || isTypingScreen(screen)) {
            if (guiMoveHoldingKeys && screen != null) {
                releaseGuiMoveKeys(mc);
            }
            guiMoveHoldingKeys = false;
            return;
        }

        if (mc.options == null) {
            return;
        }

        guiMoveHoldingKeys = true;
        syncKeyMapping(mc.options.keyUp);
        syncKeyMapping(mc.options.keyDown);
        syncKeyMapping(mc.options.keyLeft);
        syncKeyMapping(mc.options.keyRight);
        syncKeyMapping(mc.options.keyJump);
        syncKeyMapping(mc.options.keySprint);

        float turnSpeed = 4.0F;
        if (isPhysicalKeyCodeDown(InputConstants.KEY_LEFT)) {
            player.setYRot(player.getYRot() - turnSpeed);
        }
        if (isPhysicalKeyCodeDown(InputConstants.KEY_RIGHT)) {
            player.setYRot(player.getYRot() + turnSpeed);
        }
        if (isPhysicalKeyCodeDown(InputConstants.KEY_UP)) {
            player.setXRot(Mth.clamp(player.getXRot() - turnSpeed, -90.0F, 90.0F));
        }
        if (isPhysicalKeyCodeDown(InputConstants.KEY_DOWN)) {
            player.setXRot(Mth.clamp(player.getXRot() + turnSpeed, -90.0F, 90.0F));
        }
    }

    public static void onAiStepTail(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        Screen currentScreen = mc.gui.screen();

        // Открытие меню по .vt или клавише (при включённом Portal GUI работает и в кровати)
        if (LavaSpoofState.openConfigNextTick) {
            LavaSpoofState.openConfigNextTick = false;
            mc.gui.setScreen(new ConfigScreen(null));
        } else if (MovementVClient.OPEN_MENU_KEY != null) {
            while (MovementVClient.OPEN_MENU_KEY.consumeClick()) {
                boolean canOpen = currentScreen == null
                        || (ModConfig.portalGuiEnabled && currentScreen.getClass().getSimpleName().toLowerCase(Locale.ROOT).contains("bed"));
                if (canOpen) {
                    mc.gui.setScreen(new ConfigScreen(currentScreen));
                }
            }
        }

        // Клавиша Blink
        if (MovementVClient.BLINK_KEY != null) {
            while (MovementVClient.BLINK_KEY.consumeClick()) {
                if (currentScreen == null && player.isAlive()) {
                    BlinkState.toggle(player);
                }
            }
        }

        // Клавиша Авто-фазы жемчугом
        if (MovementVClient.PEARL_PHASE_KEY != null) {
            while (MovementVClient.PEARL_PHASE_KEY.consumeClick()) {
                if (currentScreen == null && player.isAlive() && ModConfig.pearlPhaseEnabled) {
                    if (!performPearlPhase(player)) {
                        ChatCommands.sendChat("§b[VVVariousTweaks] §cНет эндер-жемчуга в инвентаре.");
                    }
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
        if (mceCooldown > 0) mceCooldown--;
        if (groundJumpWindowTicks > 0) groundJumpWindowTicks--;

        if (!player.isAlive()) {
            BlinkState.abort();
            groundedTicks = 0;
            groundJumpWindowTicks = 0;
            wasOnGroundLastTick = false;
            smoothStepTargetY = Double.NaN;
            pitch40Climbing = false;
            pitch40PeakY = Double.NaN;
            return;
        }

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

        handleMiddleClickExtra(player, mc, screenOpen);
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

    /**
     * Автоматически выравнивает взгляд в ближайшую стену под углом 81.5° и бросает эндер-жемчуг
     * для прохода сквозь стену толщиной 1 блок.
     */
    public static boolean performPearlPhase(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        if (player == null || mc.gameMode == null || !player.isAlive()) {
            return false;
        }

        float prevYaw = player.getYRot();
        float prevPitch = player.getXRot();
        float targetYaw = detectWallYaw(player, prevYaw);
        float targetPitch = 81.5F;

        player.setYRot(targetYaw);
        player.setXRot(targetPitch);

        boolean thrown;
        try {
            LavaSpoofState.sendingInternalPacket = true;
            try {
                player.connection.send(new ServerboundMovePlayerPacket.Rot(
                        targetYaw, targetPitch, player.onGround(), player.horizontalCollision
                ));
            } finally {
                LavaSpoofState.sendingInternalPacket = false;
            }
            thrown = useItemFromAnywhere(player, mc, st -> st.is(Items.ENDER_PEARL));
        } finally {
            player.setYRot(prevYaw);
            player.setXRot(prevPitch);
        }
        return thrown;
    }

    private static float detectWallYaw(LocalPlayer player, float fallbackYaw) {
        Level level = player.level();
        AABB box = player.getBoundingBox();
        double rad = Math.toRadians(fallbackYaw);
        double lookX = -Math.sin(rad);
        double lookZ = Math.cos(rad);

        double[][] dirs = {
                {1.0, 0.0, -90.0},
                {-1.0, 0.0, 90.0},
                {0.0, 1.0, 0.0},
                {0.0, -1.0, 180.0}
        };

        double bestDot = 0.25;
        float bestYaw = fallbackYaw;
        for (double[] d : dirs) {
            double dot = lookX * d[0] + lookZ * d[1];
            if (dot > bestDot) {
                if (!level.noCollision(player, box.move(d[0] * 0.35, 0.0, d[1] * 0.35))) {
                    bestDot = dot;
                    bestYaw = (float) d[2];
                }
            }
        }
        return bestYaw;
    }

    private static void handleMiddleClickExtra(LocalPlayer player, Minecraft mc, boolean screenOpen) {
        if (mc.options == null) {
            wasMiddleDown = false;
            return;
        }

        boolean middleDown = mc.options.keyPickItem.isDown();
        boolean middlePressed = middleDown && !wasMiddleDown;
        wasMiddleDown = middleDown;

        if (ModConfig.middleClickExtraEnabled && !screenOpen) {
            while (mc.options.keyPickItem.consumeClick()) {
            }
        }

        if (!ModConfig.middleClickExtraEnabled || !middlePressed || screenOpen || mceCooldown > 0) {
            return;
        }

        int mode = ModConfig.middleClickMode;
        if (mode == 7) {
            if (equipOffhandItem(player, st -> st.is(Items.TOTEM_OF_UNDYING))) {
                mceCooldown = 8;
            }
            return;
        }
        if (mode == 8) {
            if (performPearlPhase(player)) {
                mceCooldown = 12;
            }
            return;
        }

        Predicate<ItemStack> matcher = switch (mode) {
            case 0 -> player.isFallFlying()
                    ? st -> st.is(Items.FIREWORK_ROCKET)
                    : st -> st.is(Items.ENDER_PEARL);
            case 1 -> st -> st.is(Items.FIREWORK_ROCKET);
            case 2 -> st -> st.is(Items.ENDER_PEARL);
            case 3 -> st -> st.is(Items.EXPERIENCE_BOTTLE);
            case 4 -> st -> st.is(Items.SPLASH_POTION);
            case 5 -> st -> st.is(Items.WIND_CHARGE);
            case 6 -> st -> st.is(Items.SNOWBALL) || st.is(Items.EGG);
            default -> st -> false;
        };

        if (useItemFromAnywhere(player, mc, matcher)) {
            mceCooldown = 8;
            autoBoostCooldown = Math.max(autoBoostCooldown, 20);
        }
    }

    private static boolean useItemFromAnywhere(LocalPlayer player, Minecraft mc, Predicate<ItemStack> matcher) {
        MultiPlayerGameMode gm = mc.gameMode;
        if (gm == null) {
            return false;
        }

        if (matcher.test(player.getMainHandItem())) {
            callUseItemInternal(gm, player, InteractionHand.MAIN_HAND);
            return true;
        }
        if (matcher.test(player.getOffhandItem())) {
            callUseItemInternal(gm, player, InteractionHand.OFF_HAND);
            return true;
        }

        for (int slot = 0; slot < 9; slot++) {
            if (matcher.test(player.getInventory().getItem(slot))) {
                int prevSlot = player.getInventory().getSelectedSlot();
                player.getInventory().setSelectedSlot(slot);
                callUseItemInternal(gm, player, InteractionHand.MAIN_HAND);
                player.getInventory().setSelectedSlot(prevSlot);
                player.connection.send(new ServerboundSetCarriedItemPacket(prevSlot));
                return true;
            }
        }

        if (player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()) {
            return false;
        }
        for (int slot = 9; slot < 36; slot++) {
            if (matcher.test(player.getInventory().getItem(slot))) {
                int hotbarContainerSlot = 36 + player.getInventory().getSelectedSlot();
                if (swapContainerSlots(player, slot, hotbarContainerSlot)) {
                    callUseItemInternal(gm, player, InteractionHand.MAIN_HAND);
                    swapContainerSlots(player, slot, hotbarContainerSlot);
                    return true;
                }
            }
        }
        return false;
    }

    private static void callUseItemInternal(MultiPlayerGameMode gm, LocalPlayer player, InteractionHand hand) {
        LavaSpoofState.sendingInternalUseItem = true;
        try {
            gm.useItem(player, hand);
        } finally {
            LavaSpoofState.sendingInternalUseItem = false;
        }
    }

    private static boolean equipOffhandItem(LocalPlayer player, Predicate<ItemStack> matcher) {
        if (matcher.test(player.getOffhandItem())) {
            return false;
        }
        if (player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()) {
            return false;
        }
        for (int i = 0; i < 36; i++) {
            if (matcher.test(player.getInventory().getItem(i))) {
                int containerSlot = i < 9 ? 36 + i : i;
                return swapContainerSlots(player, containerSlot, 45);
            }
        }
        return false;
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

        handleSmoothStep(player, moveDir, jumpDown, shiftDown, inFluid);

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

        if (ModConfig.spiderEnabled && !inFluid && !player.onClimbable()
                && Double.isNaN(smoothStepTargetY)
                && player.horizontalCollision && moveDir != null && !shiftDown) {
            Vec3 dm = player.getDeltaMovement();
            player.setDeltaMovement(dm.x, Math.max(dm.y, 0.22), dm.z);
        }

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

        double probe = 0.22;
        if (level.noCollision(player, box.move(moveDir.x * probe, 0.02, moveDir.z * probe))) {
            return;
        }

        for (double dy = 0.625; dy <= maxStep + 0.001; dy += 0.0625) {
            if (!level.noCollision(player, box.move(0.0, dy, 0.0))) {
                break;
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
            pitch40Climbing = false;
            pitch40PeakY = Double.NaN;
            return;
        }

        boolean inFluid = player.isInWater() || player.isInLava();

        if (ModConfig.autoElytraSwapEnabled && !screenOpen) {
            handleAutoElytraSwap(player, midAirJumpPressed, inFluid);
        }

        boolean hasElytra = LavaSpoofState.hasUsableElytra(player);

        if (ModConfig.autoDeployEnabled && !player.isFallFlying() && !player.onGround()
                && !inFluid && player.fallDistance >= 3.5F && player.getDeltaMovement().y < -0.35) {
            handleLastMomentAutoDeploy(player);
            hasElytra = LavaSpoofState.hasUsableElytra(player);
        }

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
            pitch40Climbing = false;
            pitch40PeakY = Double.NaN;
            return;
        }

        boolean shiftDown = player.input != null && player.input.keyPresses.shift();

        if (ModConfig.elytraPitchEnabled && !ModConfig.elytraControlEnabled
                && !shiftDown && !isElytraBouncing(player)) {
            handleElytraPitch40(player);
        } else {
            pitch40Climbing = false;
            pitch40PeakY = Double.NaN;
            if (ModConfig.pitchLockEnabled && !isElytraBouncing(player)) {
                player.setXRot(ModConfig.pitchLockAngle);
            }
        }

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
            Vec3 dm = player.getDeltaMovement();
            double nx = Math.abs(dm.x) < 0.04 ? 0.0 : dm.x * 0.42;
            double nz = Math.abs(dm.z) < 0.04 ? 0.0 : dm.z * 0.42;
            hoverAntiKickTicks++;
            double ny = (hoverAntiKickTicks % 40 == 0) ? -0.04 : (Math.abs(dm.y) < 0.04 ? 0.0 : dm.y * 0.42);
            player.setDeltaMovement(nx, ny, nz);
        } else {
            hoverAntiKickTicks = 0;
        }

        if (ModConfig.autoBoostEnabled && !ModConfig.elytraControlEnabled
                && !ModConfig.elytraPitchEnabled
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
                    callUseItemInternal(mc.gameMode, player, hand);
                    autoBoostCooldown = 25;
                }
            }
        }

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

    private static void handleElytraPitch40(LocalPlayer player) {
        Vec3 dm = player.getDeltaMovement();
        double speed = dm.length();
        double curY = player.getY();

        if (Double.isNaN(pitch40PeakY)) {
            pitch40PeakY = curY;
            pitch40Climbing = speed >= 1.75;
        }

        if (!pitch40Climbing) {
            player.setXRot(approachAngle(player.getXRot(), 38.0F, 6.0F));
            boolean nearGround = measureDistanceToGround(player, 9.0) <= 8.5;
            if (speed >= 1.82
                    || (curY <= pitch40PeakY - 19.0 && speed >= 1.48)
                    || (nearGround && speed >= 1.05)) {
                pitch40Climbing = true;
            }
        } else {
            player.setXRot(approachAngle(player.getXRot(), -42.0F, 8.0F));
            if (player.getXRot() <= -34.0F && (dm.y <= 0.04 || speed <= 0.72)) {
                pitch40PeakY = curY;
                pitch40Climbing = false;
            }
        }
    }

    private static float approachAngle(float current, float target, float maxStep) {
        float diff = target - current;
        if (Math.abs(diff) <= maxStep) {
            return target;
        }
        return current + Math.signum(diff) * maxStep;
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
        if (slot != -1 && swapContainerSlots(player, slot, 6)) {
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
        return slot != -1 && swapContainerSlots(player, slot, 6);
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

    private static boolean swapContainerSlots(LocalPlayer player, int slotA, int slotB) {
        MultiPlayerGameMode gm = Minecraft.getInstance().gameMode;
        if (gm == null || slotA == slotB) {
            return false;
        }
        ensureClickMethod();
        if (cachedClickMethod == null || cachedPickupEnum == null) {
            return false;
        }
        try {
            int id = player.inventoryMenu.containerId;
            cachedClickMethod.invoke(gm, id, slotA, 0, cachedPickupEnum, player);
            cachedClickMethod.invoke(gm, id, slotB, 0, cachedPickupEnum, player);
            if (!player.inventoryMenu.getCarried().isEmpty()) {
                cachedClickMethod.invoke(gm, id, slotA, 0, cachedPickupEnum, player);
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

    private static boolean isTypingScreen(Screen screen) {
        if (screen instanceof ChatScreen) {
            return true;
        }
        if (screen.getFocused() instanceof EditBox) {
            return true;
        }
        String name = screen.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        return name.contains("sign")
                || name.contains("book")
                || name.contains("commandblock")
                || name.contains("structureblock")
                || name.contains("jigsaw");
    }

    private static void releaseGuiMoveKeys(Minecraft mc) {
        if (mc.options == null) return;
        mc.options.keyUp.setDown(false);
        mc.options.keyDown.setDown(false);
        mc.options.keyLeft.setDown(false);
        mc.options.keyRight.setDown(false);
        mc.options.keyJump.setDown(false);
        mc.options.keySprint.setDown(false);
    }

    private static void syncKeyMapping(KeyMapping mapping) {
        if (mapping == null) return;
        InputConstants.Key key = InputConstants.getKey(mapping.saveString());
        if (key.getType() == InputConstants.Type.KEYBOARD) {
            mapping.setDown(isPhysicalKeyCodeDown(key.getValue()));
        } else {
            mapping.setDown(false);
        }
    }

    private static boolean isPhysicalKeyCodeDown(int keyCode) {
        if (keyCode <= 0 || keyCode == InputConstants.UNKNOWN.getValue()) {
            return false;
        }
        try {
            return InputConstants.isKeyDown(keyCode);
        } catch (Throwable ignored) {
            return false;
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
        if ((!ModConfig.hudEnabled && !BlinkState.active) || HudRenderer.isNativeHudWorking()) {
            return;
        }
        hudTicks++;
        if (hudTicks < 2) {
            return;
        }
        hudTicks = 0;
        if (BlinkState.active && !ModConfig.hudEnabled) {
            ChatCommands.sendOverlay("§e[BLINK] §fПакетов: " + BlinkState.QUEUE.size());
        } else {
            ChatCommands.sendOverlay(HudRenderer.buildCompactOverlayLine(player));
        }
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
