package org.lavaelytraunfix.core;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.lavaelytraunfix.AirFreezeState;
import org.lavaelytraunfix.AutoEat;
import org.lavaelytraunfix.Backtrack;
import org.lavaelytraunfix.SnapTap;
import org.lavaelytraunfix.BedrockBreaker;
import org.lavaelytraunfix.BlinkState;
import org.lavaelytraunfix.ChatCommands;
import org.lavaelytraunfix.CrystalAura;
import org.lavaelytraunfix.FreeCameraState;
import org.lavaelytraunfix.GhostBlockFixer;
import org.lavaelytraunfix.KillAura;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.MovementFeatures;
import org.lavaelytraunfix.NamiModules;
import org.lavaelytraunfix.Surround;
import org.lavaelytraunfix.gui.GuiDraw;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Универсальный менеджер биндов для всех модулей VVVariousTweaks.
 * Кодировка клавиш:
 *   0       = нет бинда
 *   > 0     = GLFW keyboard key code (например, GLFW.GLFW_KEY_R = 82)
 *   < 0     = кнопка мыши: -(button + 1), где button >= 2 (MB3 = -3, MB4 = -4, MB5 = -5...)
 */
public final class BindManager {
    public static final int UNBOUND = 0;
    public static final int POLL_NONE = 0;
    public static final int POLL_CLEAR = Integer.MIN_VALUE;
    public static final int POLL_CANCEL = Integer.MIN_VALUE + 1;

    private static final Map<String, Integer> BINDS = new LinkedHashMap<>();
    private static final Map<String, ModuleBind> REGISTRY = new LinkedHashMap<>();
    private static final Map<Integer, Boolean> INGAME_WAS_DOWN = new HashMap<>();
    private static final Map<Integer, Boolean> LISTEN_WAS_DOWN = new HashMap<>();
    private static boolean registryInitialized = false;

    private static final int[] TRACKED_KEYS = {
            GLFW.GLFW_KEY_A, GLFW.GLFW_KEY_B, GLFW.GLFW_KEY_C, GLFW.GLFW_KEY_D,
            GLFW.GLFW_KEY_E, GLFW.GLFW_KEY_F, GLFW.GLFW_KEY_G, GLFW.GLFW_KEY_H,
            GLFW.GLFW_KEY_I, GLFW.GLFW_KEY_J, GLFW.GLFW_KEY_K, GLFW.GLFW_KEY_L,
            GLFW.GLFW_KEY_M, GLFW.GLFW_KEY_N, GLFW.GLFW_KEY_O, GLFW.GLFW_KEY_P,
            GLFW.GLFW_KEY_Q, GLFW.GLFW_KEY_R, GLFW.GLFW_KEY_S, GLFW.GLFW_KEY_T,
            GLFW.GLFW_KEY_U, GLFW.GLFW_KEY_V, GLFW.GLFW_KEY_W, GLFW.GLFW_KEY_X,
            GLFW.GLFW_KEY_Y, GLFW.GLFW_KEY_Z,
            GLFW.GLFW_KEY_0, GLFW.GLFW_KEY_1, GLFW.GLFW_KEY_2, GLFW.GLFW_KEY_3,
            GLFW.GLFW_KEY_4, GLFW.GLFW_KEY_5, GLFW.GLFW_KEY_6, GLFW.GLFW_KEY_7,
            GLFW.GLFW_KEY_8, GLFW.GLFW_KEY_9,
            GLFW.GLFW_KEY_F1, GLFW.GLFW_KEY_F2, GLFW.GLFW_KEY_F3, GLFW.GLFW_KEY_F4,
            GLFW.GLFW_KEY_F5, GLFW.GLFW_KEY_F6, GLFW.GLFW_KEY_F7, GLFW.GLFW_KEY_F8,
            GLFW.GLFW_KEY_F9, GLFW.GLFW_KEY_F10, GLFW.GLFW_KEY_F11, GLFW.GLFW_KEY_F12,
            GLFW.GLFW_KEY_GRAVE_ACCENT, GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_EQUAL,
            GLFW.GLFW_KEY_LEFT_BRACKET, GLFW.GLFW_KEY_RIGHT_BRACKET, GLFW.GLFW_KEY_BACKSLASH,
            GLFW.GLFW_KEY_SEMICOLON, GLFW.GLFW_KEY_APOSTROPHE, GLFW.GLFW_KEY_COMMA,
            GLFW.GLFW_KEY_PERIOD, GLFW.GLFW_KEY_SLASH,
            GLFW.GLFW_KEY_TAB, GLFW.GLFW_KEY_CAPS_LOCK, GLFW.GLFW_KEY_SPACE,
            GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT,
            GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_KEY_RIGHT_CONTROL,
            GLFW.GLFW_KEY_LEFT_ALT, GLFW.GLFW_KEY_RIGHT_ALT,
            GLFW.GLFW_KEY_INSERT, GLFW.GLFW_KEY_HOME, GLFW.GLFW_KEY_END,
            GLFW.GLFW_KEY_PAGE_UP, GLFW.GLFW_KEY_PAGE_DOWN,
            GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_RIGHT,
            GLFW.GLFW_KEY_KP_0, GLFW.GLFW_KEY_KP_1, GLFW.GLFW_KEY_KP_2, GLFW.GLFW_KEY_KP_3,
            GLFW.GLFW_KEY_KP_4, GLFW.GLFW_KEY_KP_5, GLFW.GLFW_KEY_KP_6, GLFW.GLFW_KEY_KP_7,
            GLFW.GLFW_KEY_KP_8, GLFW.GLFW_KEY_KP_9,
            GLFW.GLFW_KEY_KP_ADD, GLFW.GLFW_KEY_KP_SUBTRACT,
            GLFW.GLFW_KEY_KP_MULTIPLY, GLFW.GLFW_KEY_KP_DIVIDE
    };

    private static final int[] TRACKED_MOUSE = {
            GLFW.GLFW_MOUSE_BUTTON_MIDDLE,
            GLFW.GLFW_MOUSE_BUTTON_4,
            GLFW.GLFW_MOUSE_BUTTON_5,
            GLFW.GLFW_MOUSE_BUTTON_6,
            GLFW.GLFW_MOUSE_BUTTON_7,
            GLFW.GLFW_MOUSE_BUTTON_8
    };

    private static final Map<Integer, String> KEY_NAMES = new HashMap<>();
    private static final Map<String, Integer> NAME_TO_CODE = new HashMap<>();

    static {
        for (int c = 'A'; c <= 'Z'; c++) registerKeyName(c, String.valueOf((char) c));
        for (int c = '0'; c <= '9'; c++) registerKeyName(c, String.valueOf((char) c));
        for (int i = 1; i <= 12; i++) registerKeyName(GLFW.GLFW_KEY_F1 + (i - 1), "F" + i);
        for (int i = 0; i <= 9; i++) registerKeyName(GLFW.GLFW_KEY_KP_0 + i, "NUM" + i);

        registerKeyName(GLFW.GLFW_KEY_GRAVE_ACCENT, "~");
        registerKeyName(GLFW.GLFW_KEY_MINUS, "-");
        registerKeyName(GLFW.GLFW_KEY_EQUAL, "=");
        registerKeyName(GLFW.GLFW_KEY_LEFT_BRACKET, "[");
        registerKeyName(GLFW.GLFW_KEY_RIGHT_BRACKET, "]");
        registerKeyName(GLFW.GLFW_KEY_BACKSLASH, "\\");
        registerKeyName(GLFW.GLFW_KEY_SEMICOLON, ";");
        registerKeyName(GLFW.GLFW_KEY_APOSTROPHE, "'");
        registerKeyName(GLFW.GLFW_KEY_COMMA, ",");
        registerKeyName(GLFW.GLFW_KEY_PERIOD, ".");
        registerKeyName(GLFW.GLFW_KEY_SLASH, "/");
        registerKeyName(GLFW.GLFW_KEY_TAB, "TAB");
        registerKeyName(GLFW.GLFW_KEY_CAPS_LOCK, "CAPS");
        registerKeyName(GLFW.GLFW_KEY_SPACE, "SPACE");
        registerKeyName(GLFW.GLFW_KEY_LEFT_SHIFT, "LSHIFT");
        registerKeyName(GLFW.GLFW_KEY_RIGHT_SHIFT, "RSHIFT");
        registerKeyName(GLFW.GLFW_KEY_LEFT_CONTROL, "LCTRL");
        registerKeyName(GLFW.GLFW_KEY_RIGHT_CONTROL, "RCTRL");
        registerKeyName(GLFW.GLFW_KEY_LEFT_ALT, "LALT");
        registerKeyName(GLFW.GLFW_KEY_RIGHT_ALT, "RALT");
        registerKeyName(GLFW.GLFW_KEY_INSERT, "INS");
        registerKeyName(GLFW.GLFW_KEY_HOME, "HOME");
        registerKeyName(GLFW.GLFW_KEY_END, "END");
        registerKeyName(GLFW.GLFW_KEY_PAGE_UP, "PGUP");
        registerKeyName(GLFW.GLFW_KEY_PAGE_DOWN, "PGDN");
        registerKeyName(GLFW.GLFW_KEY_UP, "UP");
        registerKeyName(GLFW.GLFW_KEY_DOWN, "DOWN");
        registerKeyName(GLFW.GLFW_KEY_LEFT, "LEFT");
        registerKeyName(GLFW.GLFW_KEY_RIGHT, "RIGHT");
        registerKeyName(GLFW.GLFW_KEY_KP_ADD, "NUM+");
        registerKeyName(GLFW.GLFW_KEY_KP_SUBTRACT, "NUM-");
        registerKeyName(GLFW.GLFW_KEY_KP_MULTIPLY, "NUM*");
        registerKeyName(GLFW.GLFW_KEY_KP_DIVIDE, "NUM/");

        registerKeyName(encodeMouse(GLFW.GLFW_MOUSE_BUTTON_MIDDLE), "MMB");
        registerKeyName(encodeMouse(GLFW.GLFW_MOUSE_BUTTON_4), "MB4");
        registerKeyName(encodeMouse(GLFW.GLFW_MOUSE_BUTTON_5), "MB5");
        registerKeyName(encodeMouse(GLFW.GLFW_MOUSE_BUTTON_6), "MB6");
        registerKeyName(encodeMouse(GLFW.GLFW_MOUSE_BUTTON_7), "MB7");
        registerKeyName(encodeMouse(GLFW.GLFW_MOUSE_BUTTON_8), "MB8");

        NAME_TO_CODE.put("mouse3", encodeMouse(GLFW.GLFW_MOUSE_BUTTON_MIDDLE));
        NAME_TO_CODE.put("mouse4", encodeMouse(GLFW.GLFW_MOUSE_BUTTON_4));
        NAME_TO_CODE.put("mouse5", encodeMouse(GLFW.GLFW_MOUSE_BUTTON_5));
        NAME_TO_CODE.put("m4", encodeMouse(GLFW.GLFW_MOUSE_BUTTON_4));
        NAME_TO_CODE.put("m5", encodeMouse(GLFW.GLFW_MOUSE_BUTTON_5));
        NAME_TO_CODE.put("ctrl", GLFW.GLFW_KEY_LEFT_CONTROL);
        NAME_TO_CODE.put("alt", GLFW.GLFW_KEY_LEFT_ALT);
        NAME_TO_CODE.put("shift", GLFW.GLFW_KEY_LEFT_SHIFT);
        NAME_TO_CODE.put("grave", GLFW.GLFW_KEY_GRAVE_ACCENT);
    }

    private BindManager() {}

    private static void registerKeyName(int code, String name) {
        KEY_NAMES.put(code, name);
        NAME_TO_CODE.put(name.toLowerCase(Locale.ROOT), code);
    }

    public static int encodeMouse(int glfwMouseButton) {
        return -(glfwMouseButton + 1);
    }

    public static boolean isCodeDown(int code) {
        if (code == UNBOUND) return false;
        if (code > 0) return GuiDraw.isKeyDown(code);
        int btn = -code - 1;
        return btn >= 2 && GuiDraw.isMouseDown(btn);
    }

    public static String formatKey(int code) {
        if (code == UNBOUND) return "Нет";
        String name = KEY_NAMES.get(code);
        if (name != null) return name;
        return code > 0 ? ("K" + code) : ("MB" + (-code));
    }

    public static int parseKey(String raw) {
        if (raw == null) return Integer.MIN_VALUE;
        String low = raw.trim().toLowerCase(Locale.ROOT);
        if (low.equals("none") || low.equals("clear") || low.equals("del")
                || low.equals("delete") || low.equals("off") || low.equals("нет")) {
            return UNBOUND;
        }
        Integer found = NAME_TO_CODE.get(low);
        return found != null ? found : Integer.MIN_VALUE;
    }

    public static void setBindRaw(String id, int code) {
        if (id == null || id.isBlank()) return;
        String key = id.trim().toLowerCase(Locale.ROOT);
        if (code == UNBOUND) {
            BINDS.remove(key);
        } else {
            BINDS.put(key, code);
        }
    }

    public static void setBind(String id, int code) {
        setBindRaw(id, code);
        ModConfig.save();
    }

    public static int getBind(String id) {
        if (id == null) return UNBOUND;
        return BINDS.getOrDefault(id.toLowerCase(Locale.ROOT), UNBOUND);
    }

    public static Map<String, Integer> getAllBinds() {
        return Collections.unmodifiableMap(BINDS);
    }

    public static void clearAllBinds() {
        BINDS.clear();
        ModConfig.save();
    }

    // === Слушатель клавиш для ClickGUI ===

    public static void beginListening() {
        LISTEN_WAS_DOWN.clear();
        for (int k : TRACKED_KEYS) {
            LISTEN_WAS_DOWN.put(k, GuiDraw.isKeyDown(k));
        }
        for (int mb : TRACKED_MOUSE) {
            int enc = encodeMouse(mb);
            LISTEN_WAS_DOWN.put(enc, GuiDraw.isMouseDown(mb));
        }
        LISTEN_WAS_DOWN.put(GLFW.GLFW_KEY_ESCAPE, GuiDraw.isKeyDown(GLFW.GLFW_KEY_ESCAPE));
        LISTEN_WAS_DOWN.put(GLFW.GLFW_KEY_DELETE, GuiDraw.isKeyDown(GLFW.GLFW_KEY_DELETE));
        LISTEN_WAS_DOWN.put(GLFW.GLFW_KEY_BACKSPACE, GuiDraw.isKeyDown(GLFW.GLFW_KEY_BACKSPACE));
    }

    public static int pollListeningKey() {
        boolean escNow = GuiDraw.isKeyDown(GLFW.GLFW_KEY_ESCAPE);
        boolean escWas = Boolean.TRUE.equals(LISTEN_WAS_DOWN.put(GLFW.GLFW_KEY_ESCAPE, escNow));
        if (escNow && !escWas) return POLL_CANCEL;

        boolean delNow = GuiDraw.isKeyDown(GLFW.GLFW_KEY_DELETE);
        boolean delWas = Boolean.TRUE.equals(LISTEN_WAS_DOWN.put(GLFW.GLFW_KEY_DELETE, delNow));
        if (delNow && !delWas) return POLL_CLEAR;

        boolean bsNow = GuiDraw.isKeyDown(GLFW.GLFW_KEY_BACKSPACE);
        boolean bsWas = Boolean.TRUE.equals(LISTEN_WAS_DOWN.put(GLFW.GLFW_KEY_BACKSPACE, bsNow));
        if (bsNow && !bsWas) return POLL_CLEAR;

        for (int k : TRACKED_KEYS) {
            boolean now = GuiDraw.isKeyDown(k);
            boolean was = Boolean.TRUE.equals(LISTEN_WAS_DOWN.put(k, now));
            if (now && !was) return k;
        }
        for (int mb : TRACKED_MOUSE) {
            int enc = encodeMouse(mb);
            boolean now = GuiDraw.isMouseDown(mb);
            boolean was = Boolean.TRUE.equals(LISTEN_WAS_DOWN.put(enc, now));
            if (now && !was) return enc;
        }
        return POLL_NONE;
    }

    // === Реестр всех модулей и обработка нажатий в игре ===

    private static boolean isRiskyBlocked() {
        return ModConfig.antiMovedWronglyEnabled || ModConfig.grimAcModeEnabled;
    }

    public static void ensureRegistry() {
        if (registryInitialized) return;
        registryInitialized = true;

        // Бой
        reg("killaura", "KillAura", () -> false, () -> ModConfig.auraEnabled, KillAura::toggle, true, false);
        reg("crystalaura", "CrystalAura", () -> false, () -> ModConfig.crystalAuraEnabled, CrystalAura::toggle, true, false);
        reg("surround", "Surround", () -> false, () -> ModConfig.surroundEnabled, Surround::toggle, true, false);
        reg("backtrack", "Backtrack", () -> false, () -> ModConfig.backtrackEnabled, () -> {
            ModConfig.backtrackEnabled = !ModConfig.backtrackEnabled;
            if (!ModConfig.backtrackEnabled) Backtrack.reset(true);
        }, false, false);
        reg("criticals", "Пакет-криты", () -> ModConfig.grimAcModeEnabled, () -> ModConfig.packetCriticalsEnabled,
                () -> ModConfig.packetCriticalsEnabled = !ModConfig.packetCriticalsEnabled, false, false);
        reg("superkb", "Супер-откид", () -> false, () -> ModConfig.superKnockbackEnabled,
                () -> ModConfig.superKnockbackEnabled = !ModConfig.superKnockbackEnabled, false, false);
        reg("macesmash", "Удар булавой", BindManager::isRiskyBlocked, () -> ModConfig.maceSmashEnabled,
                () -> ModConfig.maceSmashEnabled = !ModConfig.maceSmashEnabled, false, false);
        reg("tphit", "TP-Hit", BindManager::isRiskyBlocked, () -> ModConfig.tpHitEnabled,
                () -> ModConfig.tpHitEnabled = !ModConfig.tpHitEnabled, false, false);
        reg("bowbomb", "Bow/Pearl Bomb", BindManager::isRiskyBlocked, () -> ModConfig.bowPearlBombEnabled,
                () -> ModConfig.bowPearlBombEnabled = !ModConfig.bowPearlBombEnabled, false, false);
        reg("shieldbreaker", "Ломатель щитов", () -> false, () -> ModConfig.shieldBreakerEnabled,
                () -> ModConfig.shieldBreakerEnabled = !ModConfig.shieldBreakerEnabled, false, false);
        reg("breachswap", "Свап на удар", () -> false, () -> ModConfig.breachSwapEnabled,
                () -> ModConfig.breachSwapEnabled = !ModConfig.breachSwapEnabled, false, false);
        reg("autolooting", "Авто-добыча", () -> false, () -> ModConfig.autoLootingEnabled,
                () -> ModConfig.autoLootingEnabled = !ModConfig.autoLootingEnabled, false, false);
        reg("blink", "Блинк (Blink)", BindManager::isRiskyBlocked, () -> BlinkState.active,
                () -> BlinkState.toggle(Minecraft.getInstance().player), true, false);
        reg("hitboxdesync", "HitboxDesync", () -> false, () -> false,
                () -> NamiModules.performHitboxDesync(Minecraft.getInstance().player), true, true);

        // Элитры
        reg("elytrarecast", "ElytraRecast", () -> false, () -> ModConfig.elytraRecastEnabled,
                () -> ModConfig.elytraRecastEnabled = !ModConfig.elytraRecastEnabled, false, false);
        reg("autodeploy", "Автораскрытие", () -> false, () -> ModConfig.autoDeployEnabled,
                () -> ModConfig.autoDeployEnabled = !ModConfig.autoDeployEnabled, false, false);
        reg("autoelytraswap", "Авто-броня", () -> false, () -> ModConfig.autoElytraSwapEnabled,
                () -> ModConfig.autoElytraSwapEnabled = !ModConfig.autoElytraSwapEnabled, false, false);
        reg("autoboost", "Авто-ракета", () -> false, () -> ModConfig.autoBoostEnabled,
                () -> ModConfig.autoBoostEnabled = !ModConfig.autoBoostEnabled, false, false);
        reg("pitch40", "Pitch40", () -> false, () -> ModConfig.elytraPitchEnabled,
                () -> ModConfig.elytraPitchEnabled = !ModConfig.elytraPitchEnabled, false, false);
        reg("pitchlock", "Фикс угла", () -> false, () -> ModConfig.pitchLockEnabled,
                () -> ModConfig.pitchLockEnabled = !ModConfig.pitchLockEnabled, false, false);
        reg("fireworkspeed", "Ракеты", () -> ModConfig.grimAcModeEnabled, () -> ModConfig.uncapFireworkSpeed,
                () -> ModConfig.uncapFireworkSpeed = !ModConfig.uncapFireworkSpeed, false, false);
        reg("nokinetic", "Анти-удар стен", () -> ModConfig.grimAcModeEnabled, () -> ModConfig.noKineticDamageEnabled,
                () -> ModConfig.noKineticDamageEnabled = !ModConfig.noKineticDamageEnabled, false, false);
        reg("elytrabounce", "Элитры-прыжки", () -> ModConfig.grimAcModeEnabled, () -> ModConfig.elytraBounceEnabled,
                () -> ModConfig.elytraBounceEnabled = !ModConfig.elytraBounceEnabled, false, false);
        reg("lavaspoof", "Взлёт в лаве", BindManager::isRiskyBlocked, () -> ModConfig.lavaSpoofEnabled,
                () -> ModConfig.lavaSpoofEnabled = !ModConfig.lavaSpoofEnabled, false, false);
        reg("surfacetakeoff", "С воды/лавы", BindManager::isRiskyBlocked, () -> ModConfig.surfaceTakeoffEnabled,
                () -> ModConfig.surfaceTakeoffEnabled = !ModConfig.surfaceTakeoffEnabled, false, false);
        reg("groundtakeoff", "С земли", BindManager::isRiskyBlocked, () -> ModConfig.groundTakeoffEnabled,
                () -> ModConfig.groundTakeoffEnabled = !ModConfig.groundTakeoffEnabled, false, false);
        reg("airbrake", "Тормоз (Shift)", BindManager::isRiskyBlocked, () -> ModConfig.airBrakeEnabled,
                () -> ModConfig.airBrakeEnabled = !ModConfig.airBrakeEnabled, false, false);
        reg("elytracontrol", "Контроль полёта", BindManager::isRiskyBlocked, () -> ModConfig.elytraControlEnabled,
                () -> ModConfig.elytraControlEnabled = !ModConfig.elytraControlEnabled, false, false);

        // Движение
        reg("alwayssprint", "Всегда спринт", () -> false, () -> ModConfig.alwaysSprintEnabled,
                () -> ModConfig.alwaysSprintEnabled = !ModConfig.alwaysSprintEnabled, false, false);
        reg("nojumpdelay", "Прыжок без кд", () -> false, () -> ModConfig.noJumpDelayEnabled,
                () -> ModConfig.noJumpDelayEnabled = !ModConfig.noJumpDelayEnabled, false, false);
        reg("safewalk", "SafeWalk", () -> false, () -> ModConfig.safeWalkEnabled,
                () -> ModConfig.safeWalkEnabled = !ModConfig.safeWalkEnabled, false, false);
        reg("grimscaffold", "GrimScaffold", () -> false, () -> ModConfig.grimScaffoldEnabled,
                () -> ModConfig.grimScaffoldEnabled = !ModConfig.grimScaffoldEnabled, false, false);
        reg("grimairplace", "GrimAirPlace", () -> false, () -> ModConfig.grimAirPlaceEnabled,
                () -> ModConfig.grimAirPlaceEnabled = !ModConfig.grimAirPlaceEnabled, false, false);
        reg("grimcollide", "GrimCollide", () -> false, () -> ModConfig.grimCollideSpeedEnabled,
                () -> ModConfig.grimCollideSpeedEnabled = !ModConfig.grimCollideSpeedEnabled, false, false);
        reg("snaptap", "SnapTap (SOCD)", () -> false, () -> ModConfig.snapTapEnabled, () -> {
            ModConfig.snapTapEnabled = !ModConfig.snapTapEnabled;
            if (!ModConfig.snapTapEnabled) SnapTap.reset();
        }, false, false);
        reg("parkour", "Паркур", () -> false, () -> ModConfig.parkourEnabled,
                () -> ModConfig.parkourEnabled = !ModConfig.parkourEnabled, false, false);
        reg("guimove", "Gui Move", () -> false, () -> ModConfig.guiMoveEnabled,
                () -> ModConfig.guiMoveEnabled = !ModConfig.guiMoveEnabled, false, false);
        reg("step", "Авто-шаг (Step)", BindManager::isRiskyBlocked, () -> ModConfig.stepEnabled,
                () -> ModConfig.stepEnabled = !ModConfig.stepEnabled, false, false);
        reg("highjump", "Высокий прыжок", BindManager::isRiskyBlocked, () -> ModConfig.highJumpEnabled,
                () -> ModConfig.highJumpEnabled = !ModConfig.highJumpEnabled, false, false);
        reg("fastsneak", "Быстр. присед", BindManager::isRiskyBlocked, () -> ModConfig.fastSneakEnabled,
                () -> ModConfig.fastSneakEnabled = !ModConfig.fastSneakEnabled, false, false);
        reg("fastclimb", "Быстр. лестницы", BindManager::isRiskyBlocked, () -> ModConfig.fastClimbEnabled,
                () -> ModConfig.fastClimbEnabled = !ModConfig.fastClimbEnabled, false, false);
        reg("airstrafe", "Контр. воздуха", BindManager::isRiskyBlocked, () -> ModConfig.airStrafeEnabled,
                () -> ModConfig.airStrafeEnabled = !ModConfig.airStrafeEnabled, false, false);
        reg("spider", "Паук (стены)", BindManager::isRiskyBlocked, () -> ModConfig.spiderEnabled,
                () -> ModConfig.spiderEnabled = !ModConfig.spiderEnabled, false, false);
        reg("reversestep", "Быстр. спуск", BindManager::isRiskyBlocked, () -> ModConfig.reverseStepEnabled,
                () -> ModConfig.reverseStepEnabled = !ModConfig.reverseStepEnabled, false, false);
        reg("airfreeze", "Air Freeze", BindManager::isRiskyBlocked, () -> AirFreezeState.active,
                () -> AirFreezeState.toggle(Minecraft.getInstance().player), true, false);

        // Вода
        reg("fastswim", "Быстр. плавание", () -> false, () -> ModConfig.autoFastSwimEnabled,
                () -> ModConfig.autoFastSwimEnabled = !ModConfig.autoFastSwimEnabled, false, false);
        reg("fastsink", "Быстр. погруж.", BindManager::isRiskyBlocked, () -> ModConfig.fastSinkEnabled,
                () -> ModConfig.fastSinkEnabled = !ModConfig.fastSinkEnabled, false, false);
        reg("jesus", "Ходьба по воде", BindManager::isRiskyBlocked, () -> ModConfig.jesusEnabled,
                () -> ModConfig.jesusEnabled = !ModConfig.jesusEnabled, false, false);
        reg("nofluidpush", "Нет течения", BindManager::isRiskyBlocked, () -> ModConfig.noFluidPushEnabled,
                () -> ModConfig.noFluidPushEnabled = !ModConfig.noFluidPushEnabled, false, false);
        reg("fluidspeed", "Скор. жидкостей", BindManager::isRiskyBlocked, () -> ModConfig.fluidSpeedEnabled,
                () -> ModConfig.fluidSpeedEnabled = !ModConfig.fluidSpeedEnabled, false, false);
        reg("waterdip", "Тягун на суше", BindManager::isRiskyBlocked, () -> ModConfig.waterDipRiptideEnabled,
                () -> ModConfig.waterDipRiptideEnabled = !ModConfig.waterDipRiptideEnabled, false, false);

        // Защита
        reg("autototem", "AutoTotem", () -> false, () -> ModConfig.autoTotemEnabled,
                () -> ModConfig.autoTotemEnabled = !ModConfig.autoTotemEnabled, false, false);
        reg("autoeat", "AutoEat", () -> false, () -> ModConfig.autoEatEnabled, () -> {
            ModConfig.autoEatEnabled = !ModConfig.autoEatEnabled;
            if (!ModConfig.autoEatEnabled) AutoEat.reset();
        }, false, false);
        reg("autolog", "AutoLog", () -> false, () -> ModConfig.autoLogEnabled,
                () -> ModConfig.autoLogEnabled = !ModConfig.autoLogEnabled, false, false);
        reg("velocity", "Анти-откид.", () -> false, () -> ModConfig.antiVelocityEnabled,
                () -> ModConfig.antiVelocityEnabled = !ModConfig.antiVelocityEnabled, false, false);
        reg("noslow", "NoSlow", () -> false, () -> ModConfig.noSlowEnabled,
                () -> ModConfig.noSlowEnabled = !ModConfig.noSlowEnabled, false, false);
        reg("norotate", "NoRotate", () -> false, () -> ModConfig.noRotateEnabled,
                () -> ModConfig.noRotateEnabled = !ModConfig.noRotateEnabled, false, false);
        reg("visualrange", "Радар игроков", () -> false, () -> ModConfig.visualRangeNotifierEnabled,
                () -> ModConfig.visualRangeNotifierEnabled = !ModConfig.visualRangeNotifierEnabled, false, false);
        reg("friendprotect", "Защита друзей", () -> false, () -> ModConfig.friendProtectEnabled,
                () -> ModConfig.friendProtectEnabled = !ModConfig.friendProtectEnabled, false, false);
        reg("antiafk", "Анти-АФК", () -> false, () -> ModConfig.antiAfkEnabled,
                () -> ModConfig.antiAfkEnabled = !ModConfig.antiAfkEnabled, false, false);
        reg("nohunger", "Нет голода", () -> ModConfig.grimAcModeEnabled, () -> ModConfig.noHungerEnabled,
                () -> ModConfig.noHungerEnabled = !ModConfig.noHungerEnabled, false, false);
        reg("nocollision", "Нет коллизии", () -> ModConfig.grimAcModeEnabled, () -> ModConfig.noCollisionEnabled,
                () -> ModConfig.noCollisionEnabled = !ModConfig.noCollisionEnabled, false, false);
        reg("nofall", "Без ур. падения", () -> false, () -> ModConfig.noFallEnabled,
                () -> ModConfig.noFallEnabled = !ModConfig.noFallEnabled, false, false);
        reg("noslip", "Нет скольжения", () -> ModConfig.grimAcModeEnabled, () -> ModConfig.noSlipEnabled,
                () -> ModConfig.noSlipEnabled = !ModConfig.noSlipEnabled, false, false);

        // Визуал
        reg("freecam3p", "3-е лицо (своб.)", () -> false, () -> ModConfig.freeThirdPersonEnabled, () -> {
            ModConfig.freeThirdPersonEnabled = !ModConfig.freeThirdPersonEnabled;
            if (!ModConfig.freeThirdPersonEnabled) FreeCameraState.reset();
        }, false, false);
        reg("skipfrontf5", "Без 2-го F5", () -> false, () -> ModConfig.skipFrontThirdPersonEnabled,
                () -> ModConfig.skipFrontThirdPersonEnabled = !ModConfig.skipFrontThirdPersonEnabled, false, false);
        reg("nametags", "Имена игроков", () -> false, () -> ModConfig.playerNamesEnabled,
                () -> ModConfig.playerNamesEnabled = !ModConfig.playerNamesEnabled, false, false);
        reg("playerglow", "Подсветка игр.", () -> false, () -> ModConfig.playerGlowEnabled,
                () -> ModConfig.playerGlowEnabled = !ModConfig.playerGlowEnabled, false, false);
        reg("tracers", "Трейсеры игр.", () -> false, () -> ModConfig.playerTracersEnabled,
                () -> ModConfig.playerTracersEnabled = !ModConfig.playerTracersEnabled, false, false);
        reg("hud", "Инфо-HUD", () -> false, () -> ModConfig.hudEnabled,
                () -> ModConfig.hudEnabled = !ModConfig.hudEnabled, false, false);

        // Прочее
        reg("speedmine", "SpeedMine", () -> false, () -> ModConfig.speedMineEnabled,
                () -> ModConfig.speedMineEnabled = !ModConfig.speedMineEnabled, false, false);
        reg("ghostblockfixer", "GhostBlockFixer", () -> false, () -> ModConfig.ghostBlockFixerEnabled, () -> {
            ModConfig.ghostBlockFixerEnabled = !ModConfig.ghostBlockFixerEnabled;
            if (!ModConfig.ghostBlockFixerEnabled) GhostBlockFixer.reset();
        }, false, false);
        reg("fastplace", "FastPlace", () -> false, () -> ModConfig.fastPlaceEnabled,
                () -> ModConfig.fastPlaceEnabled = !ModConfig.fastPlaceEnabled, false, false);
        reg("nobreakdelay", "NoBreakDelay", () -> false, () -> ModConfig.noBreakDelayEnabled,
                () -> ModConfig.noBreakDelayEnabled = !ModConfig.noBreakDelayEnabled, false, false);
        reg("middleclick", "Средн. клик", () -> false, () -> ModConfig.middleClickExtraEnabled,
                () -> ModConfig.middleClickExtraEnabled = !ModConfig.middleClickExtraEnabled, false, false);
        reg("xcarry", "XCarry", () -> false, () -> ModConfig.xCarryEnabled,
                () -> ModConfig.xCarryEnabled = !ModConfig.xCarryEnabled, false, false);
        reg("bedrockbreaker", "Ломатель бедрока", () -> false, () -> ModConfig.bedrockBreakerEnabled, () -> {
            LocalPlayer lp = Minecraft.getInstance().player;
            if (lp != null) BedrockBreaker.tryStart(lp);
        }, true, true);
        reg("pearlphase", "Авто-фаза", () -> false, () -> ModConfig.pearlPhaseEnabled, () -> {
            LocalPlayer lp = Minecraft.getInstance().player;
            if (lp != null && !MovementFeatures.performPearlPhase(lp)) {
                ChatCommands.sendChat("§b[VVVariousTweaks] §cНет эндер-жемчуга в инвентаре.");
            }
        }, true, true);
        reg("globalevents", "Радар событий", () -> false, () -> ModConfig.globalEventsEnabled,
                () -> ModConfig.globalEventsEnabled = !ModConfig.globalEventsEnabled, false, false);
        reg("portalgui", "GUI в портале", () -> false, () -> ModConfig.portalGuiEnabled,
                () -> ModConfig.portalGuiEnabled = !ModConfig.portalGuiEnabled, false, false);
        reg("horsejump", "Прыжок лошади", () -> false, () -> ModConfig.maxHorseJumpEnabled,
                () -> ModConfig.maxHorseJumpEnabled = !ModConfig.maxHorseJumpEnabled, false, false);
        reg("entityspeed", "Скор. транспорта", BindManager::isRiskyBlocked, () -> ModConfig.entitySpeedEnabled,
                () -> ModConfig.entitySpeedEnabled = !ModConfig.entitySpeedEnabled, false, false);
        reg("entitystep", "Шаг транспорта", BindManager::isRiskyBlocked, () -> ModConfig.entityStepEnabled,
                () -> ModConfig.entityStepEnabled = !ModConfig.entityStepEnabled, false, false);
        reg("boatfly", "Полёт на лодке", BindManager::isRiskyBlocked, () -> ModConfig.boatFlyEnabled,
                () -> ModConfig.boatFlyEnabled = !ModConfig.boatFlyEnabled, false, false);
    }

    private static void reg(
            String id, String displayName, BooleanSupplier blocked, BooleanSupplier state,
            Runnable toggle, boolean selfAnnounces, boolean oneShot
    ) {
        REGISTRY.put(id, new ModuleBind(id, displayName, blocked, state, toggle, selfAnnounces, oneShot));
    }

    public static ModuleBind findModule(String query) {
        ensureRegistry();
        if (query == null || query.isBlank()) return null;
        String q = query.trim().toLowerCase(Locale.ROOT);
        ModuleBind exact = REGISTRY.get(q);
        if (exact != null) return exact;
        for (ModuleBind mb : REGISTRY.values()) {
            if (mb.displayName.toLowerCase(Locale.ROOT).equals(q)) return mb;
        }
        ModuleBind partial = null;
        for (ModuleBind mb : REGISTRY.values()) {
            if (mb.id.contains(q) || mb.displayName.toLowerCase(Locale.ROOT).contains(q)) {
                if (partial != null) return null; // неоднозначное совпадение
                partial = mb;
            }
        }
        return partial;
    }

    public static List<ModuleBind> getBoundModules() {
        ensureRegistry();
        List<ModuleBind> res = new ArrayList<>();
        for (ModuleBind mb : REGISTRY.values()) {
            if (getBind(mb.id) != UNBOUND) {
                res.add(mb);
            }
        }
        return res;
    }

    public static void tick(LocalPlayer player, boolean screenOpen) {
        ensureRegistry();
        if (BINDS.isEmpty()) {
            return;
        }
        if (screenOpen || player == null || !player.isAlive()) {
            // Синхронизируем состояние, чтобы клавиши из чата/GUI не срабатывали при закрытии экрана
            for (int code : BINDS.values()) {
                INGAME_WAS_DOWN.put(code, isCodeDown(code));
            }
            return;
        }

        // Собираем уникальные коды, чтобы корректно обновлять фронт нажатия даже если 2 модуля на одной клавише
        Map<Integer, Boolean> pressedNow = new HashMap<>();
        for (int code : BINDS.values()) {
            if (code == UNBOUND || pressedNow.containsKey(code)) continue;
            boolean now = isCodeDown(code);
            boolean was = Boolean.TRUE.equals(INGAME_WAS_DOWN.put(code, now));
            pressedNow.put(code, now && !was);
        }

        for (Map.Entry<String, Integer> entry : BINDS.entrySet()) {
            int code = entry.getValue();
            if (!Boolean.TRUE.equals(pressedNow.get(code))) continue;
            ModuleBind mb = REGISTRY.get(entry.getKey());
            if (mb == null) continue;
            if (mb.blocked.getAsBoolean()) {
                ChatCommands.sendChat("§b[VVVariousTweaks] §c" + mb.displayName + " заблокирован режимом защиты.");
                continue;
            }
            mb.toggle.run();
            if (!mb.oneShot) {
                ModConfig.save();
            }
            if (!mb.selfAnnounces) {
                boolean active = mb.state.getAsBoolean();
                ChatCommands.sendChat("§b[VVVariousTweaks] §f" + mb.displayName + ": " + (active ? "§aВКЛ" : "§7ВЫКЛ"));
            }
        }
    }

    public static final class ModuleBind {
        public final String id;
        public final String displayName;
        public final BooleanSupplier blocked;
        public final BooleanSupplier state;
        public final Runnable toggle;
        public final boolean selfAnnounces;
        public final boolean oneShot;

        ModuleBind(String id, String displayName, BooleanSupplier blocked, BooleanSupplier state,
                   Runnable toggle, boolean selfAnnounces, boolean oneShot) {
            this.id = id;
            this.displayName = displayName;
            this.blocked = blocked;
            this.state = state;
            this.toggle = toggle;
            this.selfAnnounces = selfAnnounces;
            this.oneShot = oneShot;
        }
    }
}
