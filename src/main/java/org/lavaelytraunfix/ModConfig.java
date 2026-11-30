package org.lavaelytraunfix;

import net.fabricmc.loader.api.FabricLoader;
import org.lavaelytraunfix.core.BindManager;
import org.lavaelytraunfix.core.PostRotationExecutor;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;
import org.lavaelytraunfix.core.SlotManager;
import org.lavaelytraunfix.core.SprintController;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

public final class ModConfig {
    private static final Path CONFIG_PATH =
            FabricLoader.getInstance().getConfigDir().resolve("vvvarioustweaks.properties");

    public static final int MIN_FIREWORK_BPS = 5;
    public static final int MAX_FIREWORK_BPS = 100;
    public static final int SAFE_MAX_FIREWORK_BPS = 33;

    public static final String[] GLOW_COLOR_NAMES = {
            "§fБелый", "§bГолубой", "§cКрасный", "§aЗелёный", "§eЖёлтый",
            "§dРозовый", "§9Синий", "§6Оранжевый", "§5Фиолетовый", "§7Команда"
    };

    public static final int[] GLOW_COLOR_VALUES = {
            0xFFFFFF, 0x55FFFF, 0xFF5555, 0x55FF55, 0xFFFF55,
            0xFF55FF, 0x5555FF, 0xFFAA00, 0xAA55FF, -1
    };

    public static final String[] TRACER_COLOR_NAMES = {
            "§eДистанция", "§fБелый", "§bГолубой", "§cКрасный", "§aЗелёный",
            "§eЖёлтый", "§dРозовый", "§7Как подсветка"
    };

    public static final int[] TRACER_COLOR_VALUES = {
            -2, 0xFFFFFF, 0x55FFFF, 0xFF5555, 0x55FF55,
            0xFFFF55, 0xFF55FF, -1
    };

    public static final String[] MCE_MODE_NAMES = {
            "Авто (Рак./Пёрл)",
            "Фейерверк",
            "Эндер-жемчуг",
            "Пузырёк опыта",
            "Взрыв. зелье",
            "Заряд ветра",
            "Снежок / Яйцо",
            "Тотем в левую",
            "Фаза жемчугом"
    };

    // === Цветовые акценты ClickGUI (по умолчанию: Пастельный розовый #F4A6C1) ===
    public static final String[] GUI_ACCENT_NAMES = {
            "Пастельный розовый",
            "Лавандовый",
            "Мятно-бирюзовый",
            "Небесный голубой",
            "Персиковый"
    };

    public static final int[] GUI_ACCENT_COLORS = {
            0xFFF4A6C1, // Пастельный розовый
            0xFFC4A7E7, // Лавандовый
            0xFF94E2D5, // Мятно-бирюзовый
            0xFF89B4FA, // Небесный голубой
            0xFFFAB387  // Персиковый
    };

    public static int guiAccentIndex = 0;
    public static final int GUI_COL_COUNT = 7;
    public static final int[] guiColX = new int[GUI_COL_COUNT];
    public static final int[] guiColY = new int[GUI_COL_COUNT];
    public static final boolean[] guiColCollapsed = new boolean[GUI_COL_COUNT];
    public static boolean guiLayoutSaved = false;

    public static boolean antiMovedWronglyEnabled = false;
    public static boolean grimAcModeEnabled = false;
    public static boolean moveFixEnabled = true;

    // === Список друзей ===
    private static final Set<String> FRIENDS = new LinkedHashSet<>();
    public static boolean friendProtectEnabled = false;

    // === Элитры ===
    public static boolean lavaSpoofEnabled = false;
    public static boolean surfaceTakeoffEnabled = false;
    public static int holdTicks = 3;
    public static boolean groundTakeoffEnabled = false;
    public static boolean autoDeployEnabled = false;
    public static boolean airBrakeEnabled = false;
    public static boolean elytraControlEnabled = false;
    public static int elytraControlSpeedBps = 25;
    public static boolean elytraBounceEnabled = false;
    public static boolean elytraRecastEnabled = false;
    public static boolean autoBoostEnabled = false;
    public static boolean pitchLockEnabled = false;
    public static int pitchLockAngle = 0;
    public static boolean elytraPitchEnabled = false;
    public static boolean noKineticDamageEnabled = false;
    public static boolean autoElytraSwapEnabled = false;
    public static boolean uncapFireworkSpeed = false;
    public static int maxFireworkSpeedBps = 50;

    // === Движение ===
    public static boolean alwaysSprintEnabled = false;
    public static boolean noJumpDelayEnabled = false;
    public static boolean safeWalkEnabled = false;
    public static boolean stepEnabled = false;
    public static int stepHeightTenths = 10;
    public static boolean fastClimbEnabled = false;
    public static boolean airStrafeEnabled = false;
    public static boolean fastSneakEnabled = false;
    public static boolean spiderEnabled = false;
    public static boolean reverseStepEnabled = false;
    public static boolean highJumpEnabled = false;
    public static int highJumpPercent = 140;
    public static boolean parkourEnabled = false;
    public static boolean guiMoveEnabled = false;
    public static boolean airFreezeEnabled = false;
    public static boolean grimScaffoldEnabled = false;
    public static boolean grimAirPlaceEnabled = false;
    public static boolean grimCollideSpeedEnabled = false;
    public static int grimCollideBoostHundredths = 8; // 0.01..0.08
    public static int grimCollideBoxTenths = 5; // 0.2..1.5
    public static boolean snapTapEnabled = false;

    // === Вода и лава ===
    public static boolean autoFastSwimEnabled = false;
    public static boolean fastSinkEnabled = false;
    public static boolean fluidSpeedEnabled = false;
    public static int fluidSpeedPercent = 180;
    public static boolean jesusEnabled = false;
    public static boolean noFluidPushEnabled = false;
    public static boolean waterDipRiptideEnabled = false;

    // === Защита и Выживание ===
    public static boolean noHungerEnabled = false;
    public static boolean noCollisionEnabled = false;
    public static boolean noFallEnabled = false;
    public static boolean antiVelocityEnabled = false;
    public static int velocityPercent = 0;
    public static int grimVelocityMode = 0; // 0=Grim 2.3.71, 1=GRIM_SKIP
    public static boolean noSlowEnabled = false;
    public static int grimNoSlowMode = 0; // 0=Grim 2.3.71, 1=DutyCycle
    public static boolean noSlipEnabled = false;
    public static boolean antiAfkEnabled = false;
    public static boolean autoTotemEnabled = false;
    public static int autoTotemHealth = 12;
    public static boolean autoLogEnabled = false;
    public static int autoLogHealth = 8;
    public static boolean noRotateEnabled = false;
    public static boolean autoEatEnabled = false;
    public static int autoEatHunger = 14;
    public static int autoEatHealth = 12;

    // === Бой ===
    public static boolean packetCriticalsEnabled = false;
    public static boolean superKnockbackEnabled = false;
    public static boolean maceSmashEnabled = false;
    public static int maceSmashHeight = 16;
    public static boolean tpHitEnabled = false;
    public static int tpHitRange = 12;
    public static boolean bowPearlBombEnabled = false;
    public static int bowPearlBombPower = 5;
    public static boolean shieldBreakerEnabled = false;
    public static boolean breachSwapEnabled = false;
    public static boolean autoLootingEnabled = false;
    public static boolean blinkEnabled = false;

    // === KillAura (4.0 Synergy) ===
    public static boolean auraEnabled = false;
    public static int auraRangeTenths = 30;
    public static int auraDelayPercent = 92;
    public static int auraTargetMode = 0;
    public static int auraSortMode = 0;
    public static int auraRotateMode = 0;
    public static int auraSwapMode = 1;
    public static int auraSprintMode = 0;
    public static boolean auraStanceAbuse = false;
    public static boolean auraMultitask = true;
    public static boolean auraSwing = true;
    public static boolean auraThroughWalls = false;

    // === CrystalAura (Hybrid Nami + Shoreline + BepHax) ===
    public static boolean crystalAuraEnabled = false;
    public static boolean crystalDoPlace = true;
    public static boolean crystalDoBreak = true;
    public static int crystalPlaceRangeTenths = 44;
    public static int crystalBreakRangeTenths = 30;
    public static int crystalMinDmg = 5;
    public static int crystalMaxSelfDmg = 10;
    public static boolean crystalNoSelfPop = true;
    public static boolean crystalFacePlace = true;
    public static int crystalFacePlaceHp = 8;
    public static int crystalPlaceDelay = 0;
    public static int crystalBreakDelay = 0;
    public static int crystalInhibitTicks = 4;
    public static boolean crystalRotate = true;
    public static boolean crystalStrictDirection = true;
    public static boolean crystalAutoSwap = true;
    public static boolean crystalAntiWeak = true;
    public static boolean crystalMultitask = false;
    public static boolean crystalSwing = true;

    // === Surround / FeetTrap ===
    public static boolean surroundEnabled = false;
    public static boolean surroundAutoCenter = true;
    public static boolean surroundAutoDisableJump = true;
    public static boolean surroundRotate = true;

    // === Backtrack (LiquidBounce) ===
    public static boolean backtrackEnabled = false;
    public static int backtrackDelayMs = 120;
    public static int backtrackRangeTenths = 35;
    public static boolean backtrackAttackOnly = true;

    // === Визуал и HUD ===
    public static boolean freeThirdPersonEnabled = false;
    public static int freeCamFollowAngle = 75;
    public static boolean skipFrontThirdPersonEnabled = false;

    public static boolean playerNamesEnabled = false;
    public static int playerNameScalePercent = 100;
    public static boolean playerNamesHealthEnabled = true;
    public static boolean playerNamesDistEnabled = true;

    public static boolean playerGlowEnabled = false;
    public static int playerGlowColorIndex = 0;
    public static boolean playerTracersEnabled = false;
    public static int playerTracerColorIndex = 0;

    public static boolean hudEnabled = false;
    public static boolean hudSpeedEnabled = true;
    public static boolean hudCoordsEnabled = true;
    public static boolean hudArmorEnabled = true;
    public static boolean hudFpsPingEnabled = true;
    public static boolean hudPotionsEnabled = true;

    // === Транспорт и Прочее ===
    public static boolean entitySpeedEnabled = false;
    public static int entitySpeedPercent = 200;
    public static boolean entityStepEnabled = false;
    public static boolean maxHorseJumpEnabled = false;
    public static boolean boatFlyEnabled = false;
    public static boolean middleClickExtraEnabled = false;
    public static int middleClickMode = 0;
    public static boolean portalGuiEnabled = false;
    public static boolean pearlPhaseEnabled = false;
    public static boolean globalEventsEnabled = false;
    public static boolean visualRangeNotifierEnabled = false;
    public static boolean xCarryEnabled = false;
    public static boolean bedrockBreakerEnabled = false;
    public static boolean speedMineEnabled = false;
    public static int speedMinePercent = 85;
    public static boolean fastPlaceEnabled = false;
    public static boolean noBreakDelayEnabled = false;
    public static boolean ghostBlockFixerEnabled = false;
    public static int ghostFixDelayMs = 50;

    static {
        load();
    }

    private ModConfig() {}

    public static int getGuiAccentArgb() {
        return GUI_ACCENT_COLORS[clamp(guiAccentIndex, 0, GUI_ACCENT_COLORS.length - 1)];
    }

    public static String getGuiAccentName() {
        return GUI_ACCENT_NAMES[clamp(guiAccentIndex, 0, GUI_ACCENT_NAMES.length - 1)];
    }

    public static void cycleGuiAccent() {
        guiAccentIndex = (guiAccentIndex + 1) % GUI_ACCENT_COLORS.length;
    }

    public static boolean isFriend(String name) {
        if (name == null || name.isEmpty() || FRIENDS.isEmpty()) return false;
        return FRIENDS.contains(name.toLowerCase(Locale.ROOT));
    }

    public static boolean addFriend(String name) {
        if (name == null || name.isBlank()) return false;
        return FRIENDS.add(name.trim().toLowerCase(Locale.ROOT));
    }

    public static boolean removeFriend(String name) {
        if (name == null || name.isBlank()) return false;
        return FRIENDS.remove(name.trim().toLowerCase(Locale.ROOT));
    }

    public static void clearFriends() {
        FRIENDS.clear();
    }

    public static List<String> getFriends() {
        return Collections.unmodifiableList(new ArrayList<>(FRIENDS));
    }

    public static void cycleHoldTicks() {
        holdTicks = switch (holdTicks) {
            case 2 -> 3;
            case 3 -> 4;
            case 4 -> 5;
            default -> 2;
        };
    }

    public static void cycleGlowColor() {
        playerGlowColorIndex = (playerGlowColorIndex + 1) % GLOW_COLOR_VALUES.length;
    }

    public static int getGlowColorRgb() {
        return GLOW_COLOR_VALUES[clamp(playerGlowColorIndex, 0, GLOW_COLOR_VALUES.length - 1)];
    }

    public static String getGlowColorName() {
        return GLOW_COLOR_NAMES[clamp(playerGlowColorIndex, 0, GLOW_COLOR_NAMES.length - 1)];
    }

    public static void cycleTracerColor() {
        playerTracerColorIndex = (playerTracerColorIndex + 1) % TRACER_COLOR_VALUES.length;
    }

    public static String getTracerColorName() {
        return TRACER_COLOR_NAMES[clamp(playerTracerColorIndex, 0, TRACER_COLOR_NAMES.length - 1)];
    }

    public static int resolveTracerColorRgb(double distance, int teamColor) {
        int val = TRACER_COLOR_VALUES[clamp(playerTracerColorIndex, 0, TRACER_COLOR_VALUES.length - 1)];
        if (val == -2) {
            if (distance < 20.0) return 0xFF4444;
            if (distance < 50.0) return 0xFFFF55;
            return 0x55FF55;
        }
        if (val == -1) {
            int glow = getGlowColorRgb();
            return glow >= 0 ? glow : (teamColor >= 0 ? teamColor : 0xFFFFFF);
        }
        return val;
    }

    public static void cycleMiddleClickMode() {
        middleClickMode = (middleClickMode + 1) % MCE_MODE_NAMES.length;
    }

    public static String getMiddleClickModeName() {
        return MCE_MODE_NAMES[clamp(middleClickMode, 0, MCE_MODE_NAMES.length - 1)];
    }

    public static void enforceAntiMovedWrongly() {
        lavaSpoofEnabled = false;
        surfaceTakeoffEnabled = false;
        groundTakeoffEnabled = false;
        airBrakeEnabled = false;
        elytraControlEnabled = false;

        stepEnabled = false;
        fastClimbEnabled = false;
        airStrafeEnabled = false;
        fastSneakEnabled = false;
        spiderEnabled = false;
        reverseStepEnabled = false;
        highJumpEnabled = false;
        airFreezeEnabled = false;

        fastSinkEnabled = false;
        fluidSpeedEnabled = false;
        jesusEnabled = false;
        noFluidPushEnabled = false;
        waterDipRiptideEnabled = false;

        if (!grimAcModeEnabled) {
            noSlowEnabled = false;
        }

        maceSmashEnabled = false;
        tpHitEnabled = false;
        bowPearlBombEnabled = false;
        blinkEnabled = false;

        entitySpeedEnabled = false;
        entityStepEnabled = false;
        boatFlyEnabled = false;

        if (maxFireworkSpeedBps <= 0 || maxFireworkSpeedBps > SAFE_MAX_FIREWORK_BPS) {
            maxFireworkSpeedBps = SAFE_MAX_FIREWORK_BPS;
        }
    }

    public static void enforceGrimAc() {
        enforceAntiMovedWrongly();
        // ElytraRecast, GrimScaffold, GrimAirPlace, Grim NoSlow, Grim Velocity, KillAura, CrystalAura, Surround ОСТАЮТСЯ РАЗРЕШЕНЫ!
        elytraBounceEnabled = false;
        noKineticDamageEnabled = false;
        uncapFireworkSpeed = false;

        noHungerEnabled = false;
        noCollisionEnabled = false;
        noSlipEnabled = false;
        packetCriticalsEnabled = false;
    }

    public static void disableAll() {
        lavaSpoofEnabled = false;
        surfaceTakeoffEnabled = false;
        groundTakeoffEnabled = false;
        autoDeployEnabled = false;
        airBrakeEnabled = false;
        elytraControlEnabled = false;
        elytraBounceEnabled = false;
        elytraRecastEnabled = false;
        autoBoostEnabled = false;
        pitchLockEnabled = false;
        elytraPitchEnabled = false;
        noKineticDamageEnabled = false;
        autoElytraSwapEnabled = false;
        uncapFireworkSpeed = false;

        alwaysSprintEnabled = false;
        noJumpDelayEnabled = false;
        safeWalkEnabled = false;
        stepEnabled = false;
        fastClimbEnabled = false;
        airStrafeEnabled = false;
        fastSneakEnabled = false;
        spiderEnabled = false;
        reverseStepEnabled = false;
        highJumpEnabled = false;
        parkourEnabled = false;
        guiMoveEnabled = false;
        airFreezeEnabled = false;
        grimScaffoldEnabled = false;
        grimAirPlaceEnabled = false;
        grimCollideSpeedEnabled = false;
        snapTapEnabled = false;

        autoFastSwimEnabled = false;
        fastSinkEnabled = false;
        fluidSpeedEnabled = false;
        jesusEnabled = false;
        noFluidPushEnabled = false;
        waterDipRiptideEnabled = false;

        noHungerEnabled = false;
        noCollisionEnabled = false;
        noFallEnabled = false;
        antiVelocityEnabled = false;
        noSlowEnabled = false;
        noSlipEnabled = false;
        antiAfkEnabled = false;
        autoTotemEnabled = false;
        autoLogEnabled = false;
        noRotateEnabled = false;
        autoEatEnabled = false;
        friendProtectEnabled = false;

        packetCriticalsEnabled = false;
        superKnockbackEnabled = false;
        maceSmashEnabled = false;
        tpHitEnabled = false;
        bowPearlBombEnabled = false;
        shieldBreakerEnabled = false;
        breachSwapEnabled = false;
        autoLootingEnabled = false;
        blinkEnabled = false;
        auraEnabled = false;
        crystalAuraEnabled = false;
        surroundEnabled = false;
        backtrackEnabled = false;

        hudEnabled = false;
        freeThirdPersonEnabled = false;
        skipFrontThirdPersonEnabled = false;
        playerNamesEnabled = false;
        playerGlowEnabled = false;
        playerTracersEnabled = false;

        entitySpeedEnabled = false;
        entityStepEnabled = false;
        maxHorseJumpEnabled = false;
        boatFlyEnabled = false;
        middleClickExtraEnabled = false;
        portalGuiEnabled = false;
        pearlPhaseEnabled = false;
        globalEventsEnabled = false;
        visualRangeNotifierEnabled = false;
        xCarryEnabled = false;
        bedrockBreakerEnabled = false;
        speedMineEnabled = false;
        fastPlaceEnabled = false;
        noBreakDelayEnabled = false;
        ghostBlockFixerEnabled = false;

        FreeCameraState.reset();
        KillAura.reset();
        CrystalAura.reset();
        Surround.reset();
        AutoEat.reset();
        GhostBlockFixer.reset();
        GrimModules.reset();
        RotationManager.reset();
        SprintController.reset();
        SlotManager.reset();
        Backtrack.reset(true);
        SnapTap.reset();
        PostRotationExecutor.reset();
        SetbackTracker.reset();
    }

    public static void applyBuildPreset() {
        disableAll();
        safeWalkEnabled = true;
        fastSneakEnabled = true;
        airBrakeEnabled = true;
        noFallEnabled = true;
        noCollisionEnabled = true;
        noJumpDelayEnabled = true;
        fastClimbEnabled = true;
        guiMoveEnabled = true;
        fastPlaceEnabled = true;
        noBreakDelayEnabled = true;
        ghostBlockFixerEnabled = true;
        uncapFireworkSpeed = true;
        maxFireworkSpeedBps = 15;
        if (antiMovedWronglyEnabled) enforceAntiMovedWrongly();
        if (grimAcModeEnabled) enforceGrimAc();
    }

    public static void applyNetherPreset() {
        disableAll();
        lavaSpoofEnabled = true;
        surfaceTakeoffEnabled = true;
        noFluidPushEnabled = true;
        noCollisionEnabled = true;
        antiVelocityEnabled = true;
        velocityPercent = 0;
        noKineticDamageEnabled = true;
        alwaysSprintEnabled = true;
        noJumpDelayEnabled = true;
        portalGuiEnabled = true;
        autoTotemEnabled = true;
        visualRangeNotifierEnabled = true;
        uncapFireworkSpeed = true;
        maxFireworkSpeedBps = 50;
        if (antiMovedWronglyEnabled) enforceAntiMovedWrongly();
        if (grimAcModeEnabled) enforceGrimAc();
    }

    public static void applyTravelPreset() {
        disableAll();
        surfaceTakeoffEnabled = true;
        groundTakeoffEnabled = true;
        autoDeployEnabled = true;
        elytraRecastEnabled = true;
        noKineticDamageEnabled = true;
        noHungerEnabled = true;
        alwaysSprintEnabled = true;
        autoFastSwimEnabled = true;
        autoEatEnabled = true;
        uncapFireworkSpeed = true;
        maxFireworkSpeedBps = 50;
        hudEnabled = true;
        if (antiMovedWronglyEnabled) enforceAntiMovedWrongly();
        if (grimAcModeEnabled) enforceGrimAc();
    }

    public static int countActiveFeatures() {
        int c = 0;
        if (lavaSpoofEnabled) c++;
        if (surfaceTakeoffEnabled) c++;
        if (groundTakeoffEnabled) c++;
        if (autoDeployEnabled) c++;
        if (airBrakeEnabled) c++;
        if (elytraControlEnabled) c++;
        if (elytraBounceEnabled) c++;
        if (elytraRecastEnabled) c++;
        if (autoBoostEnabled) c++;
        if (pitchLockEnabled) c++;
        if (elytraPitchEnabled) c++;
        if (noKineticDamageEnabled) c++;
        if (autoElytraSwapEnabled) c++;
        if (uncapFireworkSpeed) c++;
        if (alwaysSprintEnabled) c++;
        if (noJumpDelayEnabled) c++;
        if (safeWalkEnabled) c++;
        if (stepEnabled) c++;
        if (fastClimbEnabled) c++;
        if (airStrafeEnabled) c++;
        if (fastSneakEnabled) c++;
        if (spiderEnabled) c++;
        if (reverseStepEnabled) c++;
        if (highJumpEnabled) c++;
        if (parkourEnabled) c++;
        if (guiMoveEnabled) c++;
        if (airFreezeEnabled) c++;
        if (grimScaffoldEnabled) c++;
        if (grimAirPlaceEnabled) c++;
        if (grimCollideSpeedEnabled) c++;
        if (snapTapEnabled) c++;
        if (autoFastSwimEnabled) c++;
        if (fastSinkEnabled) c++;
        if (fluidSpeedEnabled) c++;
        if (jesusEnabled) c++;
        if (noFluidPushEnabled) c++;
        if (waterDipRiptideEnabled) c++;
        if (noHungerEnabled) c++;
        if (noCollisionEnabled) c++;
        if (noFallEnabled) c++;
        if (antiVelocityEnabled) c++;
        if (noSlowEnabled) c++;
        if (noSlipEnabled) c++;
        if (antiAfkEnabled) c++;
        if (autoTotemEnabled) c++;
        if (autoLogEnabled) c++;
        if (noRotateEnabled) c++;
        if (autoEatEnabled) c++;
        if (friendProtectEnabled) c++;
        if (packetCriticalsEnabled) c++;
        if (superKnockbackEnabled) c++;
        if (maceSmashEnabled) c++;
        if (tpHitEnabled) c++;
        if (bowPearlBombEnabled) c++;
        if (shieldBreakerEnabled) c++;
        if (breachSwapEnabled) c++;
        if (autoLootingEnabled) c++;
        if (blinkEnabled) c++;
        if (auraEnabled) c++;
        if (crystalAuraEnabled) c++;
        if (surroundEnabled) c++;
        if (backtrackEnabled) c++;
        if (hudEnabled) c++;
        if (freeThirdPersonEnabled) c++;
        if (skipFrontThirdPersonEnabled) c++;
        if (playerNamesEnabled) c++;
        if (playerGlowEnabled) c++;
        if (playerTracersEnabled) c++;
        if (entitySpeedEnabled) c++;
        if (entityStepEnabled) c++;
        if (maxHorseJumpEnabled) c++;
        if (boatFlyEnabled) c++;
        if (middleClickExtraEnabled) c++;
        if (portalGuiEnabled) c++;
        if (pearlPhaseEnabled) c++;
        if (globalEventsEnabled) c++;
        if (visualRangeNotifierEnabled) c++;
        if (xCarryEnabled) c++;
        if (bedrockBreakerEnabled) c++;
        if (speedMineEnabled) c++;
        if (fastPlaceEnabled) c++;
        if (noBreakDelayEnabled) c++;
        if (ghostBlockFixerEnabled) c++;
        return c;
    }

    public static void load() {
        if (!Files.exists(CONFIG_PATH)) {
            return;
        }
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(CONFIG_PATH)) {
            p.load(in);
            guiAccentIndex = clamp(getInt(p, "guiAccentIndex", 0), 0, GUI_ACCENT_COLORS.length - 1);
            guiLayoutSaved = getBool(p, "guiLayoutSaved", false);
            for (int i = 0; i < GUI_COL_COUNT; i++) {
                guiColX[i] = getInt(p, "guiColX_" + i, 0);
                guiColY[i] = getInt(p, "guiColY_" + i, 34);
                guiColCollapsed[i] = getBool(p, "guiColCol_" + i, false);
            }

            antiMovedWronglyEnabled = getBool(p, "antiMovedWronglyEnabled", false);
            grimAcModeEnabled = getBool(p, "grimAcModeEnabled", false);
            moveFixEnabled = getBool(p, "moveFixEnabled", true);
            friendProtectEnabled = getBool(p, "friendProtectEnabled", false);

            FRIENDS.clear();
            String friendsRaw = p.getProperty("friends", "");
            if (!friendsRaw.isBlank()) {
                for (String entry : friendsRaw.split(",")) {
                    addFriend(entry);
                }
            }

            lavaSpoofEnabled = getBool(p, "lavaSpoofEnabled", false);
            surfaceTakeoffEnabled = getBool(p, "surfaceTakeoffEnabled", false);
            holdTicks = clamp(getInt(p, "holdTicks", 3), 2, 5);
            groundTakeoffEnabled = getBool(p, "groundTakeoffEnabled", false);
            autoDeployEnabled = getBool(p, "autoDeployEnabled", false);
            airBrakeEnabled = getBool(p, "airBrakeEnabled", false);
            elytraControlEnabled = getBool(p, "elytraControlEnabled", false);
            elytraControlSpeedBps = clamp(getInt(p, "elytraControlSpeedBps", 25), 10, 60);
            elytraBounceEnabled = getBool(p, "elytraBounceEnabled", false);
            elytraRecastEnabled = getBool(p, "elytraRecastEnabled", false);
            autoBoostEnabled = getBool(p, "autoBoostEnabled", false);
            pitchLockEnabled = getBool(p, "pitchLockEnabled", false);
            pitchLockAngle = clamp(getInt(p, "pitchLockAngle", 0), -45, 45);
            elytraPitchEnabled = getBool(p, "elytraPitchEnabled", false);
            noKineticDamageEnabled = getBool(p, "noKineticDamageEnabled", false);
            autoElytraSwapEnabled = getBool(p, "autoElytraSwapEnabled", false);
            uncapFireworkSpeed = getBool(p, "uncapFireworkSpeed", false);
            int fw = getInt(p, "maxFireworkSpeedBps", 50);
            maxFireworkSpeedBps = fw <= 0 ? 0 : clamp(fw, MIN_FIREWORK_BPS, MAX_FIREWORK_BPS);

            alwaysSprintEnabled = getBool(p, "alwaysSprintEnabled", false);
            noJumpDelayEnabled = getBool(p, "noJumpDelayEnabled", false);
            safeWalkEnabled = getBool(p, "safeWalkEnabled", false);
            stepEnabled = getBool(p, "stepEnabled", false);
            stepHeightTenths = clamp(getInt(p, "stepHeightTenths", 10), 10, 20);
            fastClimbEnabled = getBool(p, "fastClimbEnabled", false);
            airStrafeEnabled = getBool(p, "airStrafeEnabled", false);
            fastSneakEnabled = getBool(p, "fastSneakEnabled", false);
            spiderEnabled = getBool(p, "spiderEnabled", false);
            reverseStepEnabled = getBool(p, "reverseStepEnabled", false);
            highJumpEnabled = getBool(p, "highJumpEnabled", false);
            highJumpPercent = clamp(getInt(p, "highJumpPercent", 140), 100, 250);
            parkourEnabled = getBool(p, "parkourEnabled", false);
            guiMoveEnabled = getBool(p, "guiMoveEnabled", false);
            airFreezeEnabled = false;
            grimScaffoldEnabled = getBool(p, "grimScaffoldEnabled", false);
            grimAirPlaceEnabled = getBool(p, "grimAirPlaceEnabled", false);
            grimCollideSpeedEnabled = getBool(p, "grimCollideSpeedEnabled", false);
            grimCollideBoostHundredths = clamp(getInt(p, "grimCollideBoostHundredths", 8), 1, 8);
            grimCollideBoxTenths = clamp(getInt(p, "grimCollideBoxTenths", 5), 2, 15);
            snapTapEnabled = getBool(p, "snapTapEnabled", false);

            autoFastSwimEnabled = getBool(p, "autoFastSwimEnabled", false);
            fastSinkEnabled = getBool(p, "fastSinkEnabled", false);
            fluidSpeedEnabled = getBool(p, "fluidSpeedEnabled", false);
            fluidSpeedPercent = clamp(getInt(p, "fluidSpeedPercent", 180), 100, 300);
            jesusEnabled = getBool(p, "jesusEnabled", false);
            noFluidPushEnabled = getBool(p, "noFluidPushEnabled", false);
            waterDipRiptideEnabled = getBool(p, "waterDipRiptideEnabled", false);

            noHungerEnabled = getBool(p, "noHungerEnabled", false);
            noCollisionEnabled = getBool(p, "noCollisionEnabled", false);
            noFallEnabled = getBool(p, "noFallEnabled", false);
            antiVelocityEnabled = getBool(p, "antiVelocityEnabled", false);
            velocityPercent = clamp(getInt(p, "velocityPercent", 0), 0, 100);
            grimVelocityMode = clamp(getInt(p, "grimVelocityMode", 0), 0, 1);
            noSlowEnabled = getBool(p, "noSlowEnabled", false);
            grimNoSlowMode = clamp(getInt(p, "grimNoSlowMode", 0), 0, 1);
            noSlipEnabled = getBool(p, "noSlipEnabled", false);
            antiAfkEnabled = getBool(p, "antiAfkEnabled", false);
            autoTotemEnabled = getBool(p, "autoTotemEnabled", false);
            autoTotemHealth = clamp(getInt(p, "autoTotemHealth", 12), 4, 20);
            autoLogEnabled = getBool(p, "autoLogEnabled", false);
            autoLogHealth = clamp(getInt(p, "autoLogHealth", 8), 2, 18);
            noRotateEnabled = getBool(p, "noRotateEnabled", false);
            autoEatEnabled = getBool(p, "autoEatEnabled", false);
            autoEatHunger = clamp(getInt(p, "autoEatHunger", 14), 2, 19);
            autoEatHealth = clamp(getInt(p, "autoEatHealth", 12), 2, 19);

            packetCriticalsEnabled = getBool(p, "packetCriticalsEnabled", false);
            superKnockbackEnabled = getBool(p, "superKnockbackEnabled", false);
            maceSmashEnabled = getBool(p, "maceSmashEnabled", false);
            maceSmashHeight = clamp(getInt(p, "maceSmashHeight", 16), 5, 19);
            tpHitEnabled = getBool(p, "tpHitEnabled", false);
            tpHitRange = clamp(getInt(p, "tpHitRange", 12), 5, 16);
            bowPearlBombEnabled = getBool(p, "bowPearlBombEnabled", false);
            bowPearlBombPower = clamp(getInt(p, "bowPearlBombPower", 5), 1, 10);
            shieldBreakerEnabled = getBool(p, "shieldBreakerEnabled", false);
            breachSwapEnabled = getBool(p, "breachSwapEnabled", false);
            autoLootingEnabled = getBool(p, "autoLootingEnabled", false);
            blinkEnabled = false;

            auraEnabled = getBool(p, "auraEnabled", false);
            auraRangeTenths = clamp(getInt(p, "auraRangeTenths", 30), 10, 60);
            auraDelayPercent = clamp(getInt(p, "auraDelayPercent", 92), 0, 100);
            auraTargetMode = clamp(getInt(p, "auraTargetMode", 0), 0, 3);
            auraSortMode = clamp(getInt(p, "auraSortMode", 0), 0, 2);
            auraRotateMode = clamp(getInt(p, "auraRotateMode", 0), 0, 2);
            auraSwapMode = clamp(getInt(p, "auraSwapMode", 1), 0, 3);
            auraSprintMode = clamp(getInt(p, "auraSprintMode", 0), 0, 1);
            auraStanceAbuse = getBool(p, "auraStanceAbuse", false);
            auraMultitask = getBool(p, "auraMultitask", true);
            auraSwing = getBool(p, "auraSwing", true);
            auraThroughWalls = getBool(p, "auraThroughWalls", false);

            crystalAuraEnabled = getBool(p, "crystalAuraEnabled", false);
            crystalDoPlace = getBool(p, "crystalDoPlace", true);
            crystalDoBreak = getBool(p, "crystalDoBreak", true);
            crystalPlaceRangeTenths = clamp(getInt(p, "crystalPlaceRangeTenths", 44), 20, 60);
            crystalBreakRangeTenths = clamp(getInt(p, "crystalBreakRangeTenths", 30), 20, 60);
            crystalMinDmg = clamp(getInt(p, "crystalMinDmg", 5), 1, 36);
            crystalMaxSelfDmg = clamp(getInt(p, "crystalMaxSelfDmg", 10), 1, 36);
            crystalNoSelfPop = getBool(p, "crystalNoSelfPop", true);
            crystalFacePlace = getBool(p, "crystalFacePlace", true);
            crystalFacePlaceHp = clamp(getInt(p, "crystalFacePlaceHp", 8), 2, 20);
            crystalPlaceDelay = clamp(getInt(p, "crystalPlaceDelay", 0), 0, 10);
            crystalBreakDelay = clamp(getInt(p, "crystalBreakDelay", 0), 0, 10);
            crystalInhibitTicks = clamp(getInt(p, "crystalInhibitTicks", 4), 1, 15);
            crystalRotate = getBool(p, "crystalRotate", true);
            crystalStrictDirection = getBool(p, "crystalStrictDirection", true);
            crystalAutoSwap = getBool(p, "crystalAutoSwap", true);
            crystalAntiWeak = getBool(p, "crystalAntiWeak", true);
            crystalMultitask = getBool(p, "crystalMultitask", false);
            crystalSwing = getBool(p, "crystalSwing", true);

            surroundEnabled = getBool(p, "surroundEnabled", false);
            surroundAutoCenter = getBool(p, "surroundAutoCenter", true);
            surroundAutoDisableJump = getBool(p, "surroundAutoDisableJump", true);
            surroundRotate = getBool(p, "surroundRotate", true);
            backtrackEnabled = getBool(p, "backtrackEnabled", false);
            backtrackDelayMs = clamp(getInt(p, "backtrackDelayMs", 120), 20, 350);
            backtrackRangeTenths = clamp(getInt(p, "backtrackRangeTenths", 35), 20, 60);
            backtrackAttackOnly = getBool(p, "backtrackAttackOnly", true);

            freeThirdPersonEnabled = getBool(p, "freeThirdPersonEnabled", false);
            freeCamFollowAngle = clamp(getInt(p, "freeCamFollowAngle", 75), 15, 180);
            skipFrontThirdPersonEnabled = getBool(p, "skipFrontThirdPersonEnabled", false);

            playerNamesEnabled = getBool(p, "playerNamesEnabled", false);
            playerNameScalePercent = clamp(getInt(p, "playerNameScalePercent", 100), 50, 200);
            playerNamesHealthEnabled = getBool(p, "playerNamesHealthEnabled", true);
            playerNamesDistEnabled = getBool(p, "playerNamesDistEnabled", true);

            playerGlowEnabled = getBool(p, "playerGlowEnabled", false);
            playerGlowColorIndex = clamp(getInt(p, "playerGlowColorIndex", 0), 0, GLOW_COLOR_VALUES.length - 1);
            playerTracersEnabled = getBool(p, "playerTracersEnabled", false);
            playerTracerColorIndex = clamp(getInt(p, "playerTracerColorIndex", 0), 0, TRACER_COLOR_VALUES.length - 1);

            hudEnabled = getBool(p, "hudEnabled", false);
            hudSpeedEnabled = getBool(p, "hudSpeedEnabled", true);
            hudCoordsEnabled = getBool(p, "hudCoordsEnabled", true);
            hudArmorEnabled = getBool(p, "hudArmorEnabled", true);
            hudFpsPingEnabled = getBool(p, "hudFpsPingEnabled", true);
            hudPotionsEnabled = getBool(p, "hudPotionsEnabled", true);

            entitySpeedEnabled = getBool(p, "entitySpeedEnabled", false);
            entitySpeedPercent = clamp(getInt(p, "entitySpeedPercent", 200), 100, 400);
            entityStepEnabled = getBool(p, "entityStepEnabled", false);
            maxHorseJumpEnabled = getBool(p, "maxHorseJumpEnabled", false);
            boatFlyEnabled = getBool(p, "boatFlyEnabled", false);
            middleClickExtraEnabled = getBool(p, "middleClickExtraEnabled", false);
            middleClickMode = clamp(getInt(p, "middleClickMode", 0), 0, MCE_MODE_NAMES.length - 1);
            portalGuiEnabled = getBool(p, "portalGuiEnabled", false);
            pearlPhaseEnabled = getBool(p, "pearlPhaseEnabled", false);
            globalEventsEnabled = getBool(p, "globalEventsEnabled", false);
            visualRangeNotifierEnabled = getBool(p, "visualRangeNotifierEnabled", false);
            xCarryEnabled = getBool(p, "xCarryEnabled", false);
            bedrockBreakerEnabled = getBool(p, "bedrockBreakerEnabled", false);
            speedMineEnabled = getBool(p, "speedMineEnabled", false);
            speedMinePercent = clamp(getInt(p, "speedMinePercent", 85), 70, 100);
            fastPlaceEnabled = getBool(p, "fastPlaceEnabled", false);
            noBreakDelayEnabled = getBool(p, "noBreakDelayEnabled", false);
            ghostBlockFixerEnabled = getBool(p, "ghostBlockFixerEnabled", false);
            ghostFixDelayMs = clamp(getInt(p, "ghostFixDelayMs", 50), 20, 250);

            for (String propName : p.stringPropertyNames()) {
                if (propName.startsWith("bind.")) {
                    String modId = propName.substring(5);
                    int code = getInt(p, propName, BindManager.UNBOUND);
                    if (code != BindManager.UNBOUND) {
                        BindManager.setBindRaw(modId, code);
                    }
                }
            }

            if (antiMovedWronglyEnabled) enforceAntiMovedWrongly();
            if (grimAcModeEnabled) enforceGrimAc();
        } catch (IOException ignored) {
        }
    }

    public static void save() {
        Properties p = new Properties();
        setInt(p, "guiAccentIndex", guiAccentIndex);
        setBool(p, "guiLayoutSaved", guiLayoutSaved);
        for (int i = 0; i < GUI_COL_COUNT; i++) {
            setInt(p, "guiColX_" + i, guiColX[i]);
            setInt(p, "guiColY_" + i, guiColY[i]);
            setBool(p, "guiColCol_" + i, guiColCollapsed[i]);
        }

        setBool(p, "antiMovedWronglyEnabled", antiMovedWronglyEnabled);
        setBool(p, "grimAcModeEnabled", grimAcModeEnabled);
        setBool(p, "moveFixEnabled", moveFixEnabled);
        setBool(p, "friendProtectEnabled", friendProtectEnabled);
        p.setProperty("friends", String.join(",", FRIENDS));

        setBool(p, "lavaSpoofEnabled", lavaSpoofEnabled);
        setBool(p, "surfaceTakeoffEnabled", surfaceTakeoffEnabled);
        setInt(p, "holdTicks", holdTicks);
        setBool(p, "groundTakeoffEnabled", groundTakeoffEnabled);
        setBool(p, "autoDeployEnabled", autoDeployEnabled);
        setBool(p, "airBrakeEnabled", airBrakeEnabled);
        setBool(p, "elytraControlEnabled", elytraControlEnabled);
        setInt(p, "elytraControlSpeedBps", elytraControlSpeedBps);
        setBool(p, "elytraBounceEnabled", elytraBounceEnabled);
        setBool(p, "elytraRecastEnabled", elytraRecastEnabled);
        setBool(p, "autoBoostEnabled", autoBoostEnabled);
        setBool(p, "pitchLockEnabled", pitchLockEnabled);
        setInt(p, "pitchLockAngle", pitchLockAngle);
        setBool(p, "elytraPitchEnabled", elytraPitchEnabled);
        setBool(p, "noKineticDamageEnabled", noKineticDamageEnabled);
        setBool(p, "autoElytraSwapEnabled", autoElytraSwapEnabled);
        setBool(p, "uncapFireworkSpeed", uncapFireworkSpeed);
        setInt(p, "maxFireworkSpeedBps", maxFireworkSpeedBps);

        setBool(p, "alwaysSprintEnabled", alwaysSprintEnabled);
        setBool(p, "noJumpDelayEnabled", noJumpDelayEnabled);
        setBool(p, "safeWalkEnabled", safeWalkEnabled);
        setBool(p, "stepEnabled", stepEnabled);
        setInt(p, "stepHeightTenths", stepHeightTenths);
        setBool(p, "fastClimbEnabled", fastClimbEnabled);
        setBool(p, "airStrafeEnabled", airStrafeEnabled);
        setBool(p, "fastSneakEnabled", fastSneakEnabled);
        setBool(p, "spiderEnabled", spiderEnabled);
        setBool(p, "reverseStepEnabled", reverseStepEnabled);
        setBool(p, "highJumpEnabled", highJumpEnabled);
        setInt(p, "highJumpPercent", highJumpPercent);
        setBool(p, "parkourEnabled", parkourEnabled);
        setBool(p, "guiMoveEnabled", guiMoveEnabled);
        setBool(p, "grimScaffoldEnabled", grimScaffoldEnabled);
        setBool(p, "grimAirPlaceEnabled", grimAirPlaceEnabled);
        setBool(p, "grimCollideSpeedEnabled", grimCollideSpeedEnabled);
        setInt(p, "grimCollideBoostHundredths", grimCollideBoostHundredths);
        setInt(p, "grimCollideBoxTenths", grimCollideBoxTenths);
        setBool(p, "snapTapEnabled", snapTapEnabled);

        setBool(p, "autoFastSwimEnabled", autoFastSwimEnabled);
        setBool(p, "fastSinkEnabled", fastSinkEnabled);
        setBool(p, "fluidSpeedEnabled", fluidSpeedEnabled);
        setInt(p, "fluidSpeedPercent", fluidSpeedPercent);
        setBool(p, "jesusEnabled", jesusEnabled);
        setBool(p, "noFluidPushEnabled", noFluidPushEnabled);
        setBool(p, "waterDipRiptideEnabled", waterDipRiptideEnabled);

        setBool(p, "noHungerEnabled", noHungerEnabled);
        setBool(p, "noCollisionEnabled", noCollisionEnabled);
        setBool(p, "noFallEnabled", noFallEnabled);
        setBool(p, "antiVelocityEnabled", antiVelocityEnabled);
        setInt(p, "velocityPercent", velocityPercent);
        setInt(p, "grimVelocityMode", grimVelocityMode);
        setBool(p, "noSlowEnabled", noSlowEnabled);
        setInt(p, "grimNoSlowMode", grimNoSlowMode);
        setBool(p, "noSlipEnabled", noSlipEnabled);
        setBool(p, "antiAfkEnabled", antiAfkEnabled);
        setBool(p, "autoTotemEnabled", autoTotemEnabled);
        setInt(p, "autoTotemHealth", autoTotemHealth);
        setBool(p, "autoLogEnabled", autoLogEnabled);
        setInt(p, "autoLogHealth", autoLogHealth);
        setBool(p, "noRotateEnabled", noRotateEnabled);
        setBool(p, "autoEatEnabled", autoEatEnabled);
        setInt(p, "autoEatHunger", autoEatHunger);
        setInt(p, "autoEatHealth", autoEatHealth);

        setBool(p, "packetCriticalsEnabled", packetCriticalsEnabled);
        setBool(p, "superKnockbackEnabled", superKnockbackEnabled);
        setBool(p, "maceSmashEnabled", maceSmashEnabled);
        setInt(p, "maceSmashHeight", maceSmashHeight);
        setBool(p, "tpHitEnabled", tpHitEnabled);
        setInt(p, "tpHitRange", tpHitRange);
        setBool(p, "bowPearlBombEnabled", bowPearlBombEnabled);
        setInt(p, "bowPearlBombPower", bowPearlBombPower);
        setBool(p, "shieldBreakerEnabled", shieldBreakerEnabled);
        setBool(p, "breachSwapEnabled", breachSwapEnabled);
        setBool(p, "autoLootingEnabled", autoLootingEnabled);

        setBool(p, "auraEnabled", auraEnabled);
        setInt(p, "auraRangeTenths", auraRangeTenths);
        setInt(p, "auraDelayPercent", auraDelayPercent);
        setInt(p, "auraTargetMode", auraTargetMode);
        setInt(p, "auraSortMode", auraSortMode);
        setInt(p, "auraRotateMode", auraRotateMode);
        setInt(p, "auraSwapMode", auraSwapMode);
        setInt(p, "auraSprintMode", auraSprintMode);
        setBool(p, "auraStanceAbuse", auraStanceAbuse);
        setBool(p, "auraMultitask", auraMultitask);
        setBool(p, "auraSwing", auraSwing);
        setBool(p, "auraThroughWalls", auraThroughWalls);

        setBool(p, "crystalAuraEnabled", crystalAuraEnabled);
        setBool(p, "crystalDoPlace", crystalDoPlace);
        setBool(p, "crystalDoBreak", crystalDoBreak);
        setInt(p, "crystalPlaceRangeTenths", crystalPlaceRangeTenths);
        setInt(p, "crystalBreakRangeTenths", crystalBreakRangeTenths);
        setInt(p, "crystalMinDmg", crystalMinDmg);
        setInt(p, "crystalMaxSelfDmg", crystalMaxSelfDmg);
        setBool(p, "crystalNoSelfPop", crystalNoSelfPop);
        setBool(p, "crystalFacePlace", crystalFacePlace);
        setInt(p, "crystalFacePlaceHp", crystalFacePlaceHp);
        setInt(p, "crystalPlaceDelay", crystalPlaceDelay);
        setInt(p, "crystalBreakDelay", crystalBreakDelay);
        setInt(p, "crystalInhibitTicks", crystalInhibitTicks);
        setBool(p, "crystalRotate", crystalRotate);
        setBool(p, "crystalStrictDirection", crystalStrictDirection);
        setBool(p, "crystalAutoSwap", crystalAutoSwap);
        setBool(p, "crystalAntiWeak", crystalAntiWeak);
        setBool(p, "crystalMultitask", crystalMultitask);
        setBool(p, "crystalSwing", crystalSwing);

        setBool(p, "surroundEnabled", surroundEnabled);
        setBool(p, "surroundAutoCenter", surroundAutoCenter);
        setBool(p, "surroundAutoDisableJump", surroundAutoDisableJump);
        setBool(p, "surroundRotate", surroundRotate);
        setBool(p, "backtrackEnabled", backtrackEnabled);
        setInt(p, "backtrackDelayMs", backtrackDelayMs);
        setInt(p, "backtrackRangeTenths", backtrackRangeTenths);
        setBool(p, "backtrackAttackOnly", backtrackAttackOnly);

        setBool(p, "freeThirdPersonEnabled", freeThirdPersonEnabled);
        setInt(p, "freeCamFollowAngle", freeCamFollowAngle);
        setBool(p, "skipFrontThirdPersonEnabled", skipFrontThirdPersonEnabled);

        setBool(p, "playerNamesEnabled", playerNamesEnabled);
        setInt(p, "playerNameScalePercent", playerNameScalePercent);
        setBool(p, "playerNamesHealthEnabled", playerNamesHealthEnabled);
        setBool(p, "playerNamesDistEnabled", playerNamesDistEnabled);

        setBool(p, "playerGlowEnabled", playerGlowEnabled);
        setInt(p, "playerGlowColorIndex", playerGlowColorIndex);
        setBool(p, "playerTracersEnabled", playerTracersEnabled);
        setInt(p, "playerTracerColorIndex", playerTracerColorIndex);

        setBool(p, "hudEnabled", hudEnabled);
        setBool(p, "hudSpeedEnabled", hudSpeedEnabled);
        setBool(p, "hudCoordsEnabled", hudCoordsEnabled);
        setBool(p, "hudArmorEnabled", hudArmorEnabled);
        setBool(p, "hudFpsPingEnabled", hudFpsPingEnabled);
        setBool(p, "hudPotionsEnabled", hudPotionsEnabled);

        setBool(p, "entitySpeedEnabled", entitySpeedEnabled);
        setInt(p, "entitySpeedPercent", entitySpeedPercent);
        setBool(p, "entityStepEnabled", entityStepEnabled);
        setBool(p, "maxHorseJumpEnabled", maxHorseJumpEnabled);
        setBool(p, "boatFlyEnabled", boatFlyEnabled);
        setBool(p, "middleClickExtraEnabled", middleClickExtraEnabled);
        setInt(p, "middleClickMode", middleClickMode);
        setBool(p, "portalGuiEnabled", portalGuiEnabled);
        setBool(p, "pearlPhaseEnabled", pearlPhaseEnabled);
        setBool(p, "globalEventsEnabled", globalEventsEnabled);
        setBool(p, "visualRangeNotifierEnabled", visualRangeNotifierEnabled);
        setBool(p, "xCarryEnabled", xCarryEnabled);
        setBool(p, "bedrockBreakerEnabled", bedrockBreakerEnabled);
        setBool(p, "speedMineEnabled", speedMineEnabled);
        setInt(p, "speedMinePercent", speedMinePercent);
        setBool(p, "fastPlaceEnabled", fastPlaceEnabled);
        setBool(p, "noBreakDelayEnabled", noBreakDelayEnabled);
        setBool(p, "ghostBlockFixerEnabled", ghostBlockFixerEnabled);
        setInt(p, "ghostFixDelayMs", ghostFixDelayMs);

        for (var bindEntry : BindManager.getAllBinds().entrySet()) {
            if (bindEntry.getValue() != null && bindEntry.getValue() != BindManager.UNBOUND) {
                setInt(p, "bind." + bindEntry.getKey(), bindEntry.getValue());
            }
        }

        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            try (OutputStream out = Files.newOutputStream(CONFIG_PATH)) {
                p.store(out, "VVVariousTweaks 4.1.0 Config");
            }
        } catch (IOException ignored) {
        }
    }

    private static boolean getBool(Properties p, String key, boolean def) {
        return Boolean.parseBoolean(p.getProperty(key, Boolean.toString(def)));
    }

    private static int getInt(Properties p, String key, int def) {
        try {
            return Integer.parseInt(p.getProperty(key, Integer.toString(def)));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static void setBool(Properties p, String key, boolean val) {
        p.setProperty(key, Boolean.toString(val));
    }

    private static void setInt(Properties p, String key, int val) {
        p.setProperty(key, Integer.toString(val));
    }

    public static int clamp(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }
}
