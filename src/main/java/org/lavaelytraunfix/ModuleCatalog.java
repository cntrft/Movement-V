package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import org.lavaelytraunfix.core.PacketRateLimiter;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Каталог всех 7 категорий, модулей и их настроек для ClickGUI ({@link ConfigScreen}).
 * Вынесен из ConfigScreen.java для разгрузки основного экрана рендера и удобства правок.
 */
public final class ModuleCatalog {

    private ModuleCatalog() {}

    static List<CategoryCol> buildAll(ConfigScreen screen) {
        List<CategoryCol> cols = new ArrayList<>(7);
        cols.add(buildCombatCategory());
        cols.add(buildElytraCategory());
        cols.add(buildMovementCategory());
        cols.add(buildFluidCategory());
        cols.add(buildDefenseCategory());
        cols.add(buildVisualCategory(screen));
        cols.add(buildOtherCategory(screen));
        return cols;
    }

    static boolean isRiskyBlocked() {
        return ModConfig.antiMovedWronglyEnabled;
    }

    private static CategoryCol buildCombatCategory() {
        CategoryCol c = new CategoryCol("Бой");

        ModuleEntry aura = c.add("killaura", "KillAura", "Автоатака с RotationManager, MoveFix, GCD и проверкой стен (клавиша или .aura).",
                () -> false, () -> ModConfig.auraEnabled, () -> { ModConfig.auraEnabled = !ModConfig.auraEnabled; if (!ModConfig.auraEnabled) KillAura.reset(); });
        aura.slider("Дистанция", 10, 60, () -> ModConfig.auraRangeTenths, v -> ModConfig.auraRangeTenths = v,
                v -> String.format("Дист.: %.1f бл.", v / 10.0), "Дальность атаки (для GrimAC держите <= 3.0 бл.).");
        aura.slider("Заряд удара", 0, 100, () -> ModConfig.auraDelayPercent, v -> ModConfig.auraDelayPercent = v,
                v -> "Заряд: " + v + "%", "Минимальный заряд атаки перед ударом (рекомендуется 92%).");
        String[] targetNames = {"Игроки+Мобы", "Игроки", "Мобы", "Все"};
        aura.cycle(() -> "Цели: " + targetNames[ModConfig.clamp(ModConfig.auraTargetMode, 0, 3)],
                () -> ModConfig.auraTargetMode = (ModConfig.auraTargetMode + 1) % 4, "Кого атакует KillAura.");
        String[] sortNames = {"Ближайший", "Мин. ХП", "По прицелу"};
        aura.cycle(() -> "Сорт.: " + sortNames[ModConfig.clamp(ModConfig.auraSortMode, 0, 2)],
                () -> ModConfig.auraSortMode = (ModConfig.auraSortMode + 1) % 3, "Приоритет выбора цели.");
        aura.slider("Макс. целей", 1, 5, () -> ModConfig.auraMaxTargets, v -> ModConfig.auraMaxTargets = v,
                v -> "Целей: " + v, "Сколько врагов атаковать за 1 удар (1 — строго GrimAC, 2–5 — мультиатака как в Meteor).");
        aura.slider("FOV угла", 30, 360, () -> ModConfig.auraFov, v -> ModConfig.auraFov = v,
                v -> v >= 360 ? "FOV: 360°" : "FOV: " + v + "°", "Максимальный угол обзора поиска целей (чтобы не дёргало за спину).");
        aura.slider("Сквозь стены", 0, 45, () -> ModConfig.auraWallRangeTenths, v -> ModConfig.auraWallRangeTenths = v,
                v -> v == 0 ? "Стены: выкл" : String.format("Стены: %.1f бл.", v / 10.0), "Отдельная дистанция атаки сквозь стены (0 = выкл, безопасно для GrimAC).");
        String[] rotNames = {"Silent", "Hold", "Выкл", "На удар"};
        aura.cycle(() -> "Поворот: " + rotNames[ModConfig.clamp(ModConfig.auraRotateMode, 0, 3)],
                () -> ModConfig.auraRotateMode = (ModConfig.auraRotateMode + 1) % 4, "Silent / Hold / Выкл / На удар (OnHit — поворот только в тик атаки).");
        String[] swapNames = {"Выкл", "С оружием", "Обычный", "Silent"};
        aura.cycle(() -> "Оружие: " + swapNames[ModConfig.clamp(ModConfig.auraSwapMode, 0, 3)],
                () -> ModConfig.auraSwapMode = (ModConfig.auraSwapMode + 1) % 4, "Автовыбор оружия из хотбара.");
        String[] sprintNames = {"Выкл", "W-tap"};
        aura.cycle(() -> "Стоп спринт: " + sprintNames[ModConfig.clamp(ModConfig.auraSprintMode, 0, 1)],
                () -> ModConfig.auraSprintMode = (ModConfig.auraSprintMode + 1) % 2, "Мягкий сброс спринта через SprintController.");
        String[] shieldNames = {"Обычный", "Игнор", "Ломать"};
        aura.cycle(() -> "Щит цели: " + shieldNames[ModConfig.clamp(ModConfig.auraShieldMode, 0, 2)],
                () -> ModConfig.auraShieldMode = (ModConfig.auraShieldMode + 1) % 3, "Поведение против игрока с поднятым щитом (Ломать — скрытый свап на топор).");
        aura.toggle("Без нейтралов", () -> ModConfig.auraIgnorePassive, () -> ModConfig.auraIgnorePassive = !ModConfig.auraIgnorePassive,
                "Не бить Эндерменов, Пиглинов, Зомби-пиглинов, Волков и NeutralMob без агрессии на вас.");
        aura.toggle("Без питомцев", () -> ModConfig.auraIgnoreTamed, () -> ModConfig.auraIgnoreTamed = !ModConfig.auraIgnoreTamed,
                "Не атаковать приручённых животных (OwnableEntity).");
        aura.toggle("Без имён", () -> ModConfig.auraIgnoreNamed, () -> ModConfig.auraIgnoreNamed = !ModConfig.auraIgnoreNamed,
                "Не атаковать мобов с биркой (CustomName).");
        aura.toggle("Без детёнышей", () -> ModConfig.auraIgnoreBabies, () -> ModConfig.auraIgnoreBabies = !ModConfig.auraIgnoreBabies,
                "Игнорировать детёнышей мобов и животных.");
        aura.toggle("Без невидимых", () -> ModConfig.auraIgnoreInvisible, () -> ModConfig.auraIgnoreInvisible = !ModConfig.auraIgnoreInvisible,
                "Не атаковать невидимых игроков и мобов.");
        aura.toggle("Auto-Unblock", () -> ModConfig.auraAutoUnblock, () -> ModConfig.auraAutoUnblock = !ModConfig.auraAutoUnblock,
                "Опускать собственный щит на тик удара, чтобы атака проходила в 26.3.");
        aura.toggle("Пауза Элитры", () -> ModConfig.auraPauseElytra, () -> ModConfig.auraPauseElytra = !ModConfig.auraPauseElytra,
                "Не атаковать во время полёта на элитрах.");
        aura.toggle("Пауза в GUI", () -> ModConfig.auraPauseGui, () -> ModConfig.auraPauseGui = !ModConfig.auraPauseGui,
                "Не атаковать, пока открыт инвентарь или сундук.");
        aura.toggle("StanceAbuse", () -> ModConfig.auraStanceAbuse, () -> ModConfig.auraStanceAbuse = !ModConfig.auraStanceAbuse,
                "Проверять альтернативные высоты глаз для лучшего доставания.");
        aura.toggle("Multitask", () -> ModConfig.auraMultitask, () -> ModConfig.auraMultitask = !ModConfig.auraMultitask,
                "Разрешить бить во время использования предмета в левой руке.");
        aura.toggle("Взмах", () -> ModConfig.auraSwing, () -> ModConfig.auraSwing = !ModConfig.auraSwing,
                "Отправлять анимацию взмаха рукой.");
        aura.toggle("TPS-синк", () -> ModConfig.auraTpsSync, () -> ModConfig.auraTpsSync = !ModConfig.auraTpsSync,
                "Синхронизировать заряд удара с реальным TPS сервера (TickManager).");
        aura.toggle("Smart Crits", () -> ModConfig.auraSmartCrits, () -> ModConfig.auraSmartCrits = !ModConfig.auraSmartCrits,
                "Если вы уже в прыжке — ждёт начала падения для гарантированного критического удара.");
        aura.toggle("Lead Aim", () -> ModConfig.rotLeadAim, () -> ModConfig.rotLeadAim = !ModConfig.rotLeadAim,
                "Упреждение скорости цели на 1 тик вперёд (меньше промахов на стрейфах).");
        aura.toggle("Deadzone", () -> ModConfig.rotDeadzone, () -> ModConfig.rotDeadzone = !ModConfig.rotDeadzone,
                "Не дёргать камеру лишними микроповоротами, если серверный луч уже в хитбоксе цели.");
        aura.toggle("Голова F5", () -> ModConfig.rotVisualSync, () -> ModConfig.rotVisualSync = !ModConfig.rotVisualSync,
                "Визуально синхронизировать поворот головы/тела в 3-м лице (F5) с RotationManager.");
        aura.toggle("Гуманиз. рот.", () -> ModConfig.rotHumanizeEnabled, () -> ModConfig.rotHumanizeEnabled = !ModConfig.rotHumanizeEnabled,
                "Плавное нелинейное сглаживание и анти-паттерн дельт в RotationManager.");
        aura.slider("Скор. рот.", 15, 90, () -> ModConfig.rotSmoothSpeed, v -> ModConfig.rotSmoothSpeed = v,
                v -> "Скор. рот.: " + v + "°", "Максимальный шаг гуманизированного поворота за тик.");

        ModuleEntry ca = c.add("crystalaura", "CrystalAura", "Гибридная кристаллаура (Nami + Shoreline + BepHax): точный урон, StrictDirection и NoSelfPop (кл. / .ca).",
                () -> false, () -> ModConfig.crystalAuraEnabled, () -> { ModConfig.crystalAuraEnabled = !ModConfig.crystalAuraEnabled; if (!ModConfig.crystalAuraEnabled) CrystalAura.reset(); });
        ca.toggle("Ставить", () -> ModConfig.crystalDoPlace, () -> ModConfig.crystalDoPlace = !ModConfig.crystalDoPlace, "Автоматически ставить кристаллы.");
        ca.toggle("Взрывать", () -> ModConfig.crystalDoBreak, () -> ModConfig.crystalDoBreak = !ModConfig.crystalDoBreak, "Автоматически взрывать кристаллы.");
        ca.slider("Дальн. станд.", 20, 60, () -> ModConfig.crystalPlaceRangeTenths, v -> ModConfig.crystalPlaceRangeTenths = v,
                v -> String.format("Ставить: %.1f бл.", v / 10.0), "Дальность установки кристаллов (для GrimAC держите <= 4.4 бл.).");
        ca.slider("Дальн. взрыва", 20, 60, () -> ModConfig.crystalBreakRangeTenths, v -> ModConfig.crystalBreakRangeTenths = v,
                v -> String.format("Взрыв: %.1f бл.", v / 10.0), "Дальность атаки кристалла (для GrimAC держите <= 3.0 бл.).");
        ca.slider("Мин. урон", 1, 36, () -> ModConfig.crystalMinDmg, v -> ModConfig.crystalMinDmg = v,
                v -> "Мин. урон: " + v, "Минимальный урон по врагу.");
        ca.slider("Макс. себе", 1, 36, () -> ModConfig.crystalMaxSelfDmg, v -> ModConfig.crystalMaxSelfDmg = v,
                v -> "Макс. себе: " + v, "Максимальный допустимый урон по себе.");
        ca.toggle("NoSelfPop", () -> ModConfig.crystalNoSelfPop, () -> ModConfig.crystalNoSelfPop = !ModConfig.crystalNoSelfPop,
                "Защита от самоподрыва / слива тотема.");
        ca.toggle("FacePlace", () -> ModConfig.crystalFacePlace, () -> ModConfig.crystalFacePlace = !ModConfig.crystalFacePlace,
                "Снижать порог урона до 2.0, когда у врага мало ХП.");
        ca.slider("FacePlace ХП", 2, 20, () -> ModConfig.crystalFacePlaceHp, v -> ModConfig.crystalFacePlaceHp = v,
                v -> "FP ХП: <=" + v, "Здоровье цели для включения FacePlace.");
        ca.slider("Задерж. уст.", 0, 10, () -> ModConfig.crystalPlaceDelay, v -> ModConfig.crystalPlaceDelay = v,
                v -> "КД уст.: " + v + "т", "Пауза в тиках между установками.");
        ca.slider("Задерж. взр.", 0, 10, () -> ModConfig.crystalBreakDelay, v -> ModConfig.crystalBreakDelay = v,
                v -> "КД взр.: " + v + "т", "Пауза в тиках между взрывами.");
        ca.slider("Inhibit", 1, 15, () -> ModConfig.crystalInhibitTicks, v -> ModConfig.crystalInhibitTicks = v,
                v -> "Inhibit: " + v + "т", "Не бить один и тот же кристалл повторно N тиков.");
        ca.toggle("Повороты", () -> ModConfig.crystalRotate, () -> ModConfig.crystalRotate = !ModConfig.crystalRotate, "Серверные повороты через RotationManager.");
        ca.toggle("StrictDir", () -> ModConfig.crystalStrictDirection, () -> ModConfig.crystalStrictDirection = !ModConfig.crystalStrictDirection, "Выбор видимой грани под GrimAC.");
        ca.toggle("AutoSwap", () -> ModConfig.crystalAutoSwap, () -> ModConfig.crystalAutoSwap = !ModConfig.crystalAutoSwap, "Скрытый свап на кристалл из хотбара.");
        ca.toggle("AntiWeak", () -> ModConfig.crystalAntiWeak, () -> ModConfig.crystalAntiWeak = !ModConfig.crystalAntiWeak, "Свап на оружие при эффекте Слабости.");
        ca.toggle("Multitask", () -> ModConfig.crystalMultitask, () -> ModConfig.crystalMultitask = !ModConfig.crystalMultitask, "Разрешить ставить/взрывать кристаллы во время использования предмета.");
        ca.toggle("Взмах", () -> ModConfig.crystalSwing, () -> ModConfig.crystalSwing = !ModConfig.crystalSwing, "Отправлять анимацию взмаха рукой.");
        ca.toggle("InstantBreak", () -> ModConfig.crystalInstantBreak, () -> ModConfig.crystalInstantBreak = !ModConfig.crystalInstantBreak,
                "Мгновенно взрывать кристалл прямо по пакету его спавна (и ставить по слому блока).");
        ca.slider("Extrapolate", 0, 4, () -> ModConfig.crystalExtrapolateTicks, v -> ModConfig.crystalExtrapolateTicks = v,
                v -> "Прогноз: " + v + "т", "Прогноз движения врага на 0–4 тика вперёд при расчёте урона.");
        ca.toggle("BasePlace", () -> ModConfig.crystalBasePlace, () -> ModConfig.crystalBasePlace = !ModConfig.crystalBasePlace,
                "Подставлять обсидиан рядом с врагом, если нет готовой опоры под кристалл.");
        ca.toggle("MineIgnore", () -> ModConfig.crystalMineIgnore, () -> ModConfig.crystalMineIgnore = !ModConfig.crystalMineIgnore,
                "Считать доламываемые SpeedMine / чужие блоки прозрачными при расчёте урона.");
        ca.slider("DamageRatio", 0, 30, () -> ModConfig.crystalMinRatioTenths, v -> ModConfig.crystalMinRatioTenths = v,
                v -> v == 0 ? "Ratio: выкл" : String.format("Ratio: %.1fx", v / 10.0), "Минимальное отношение урона врагу к урону по себе.");
        ca.toggle("NoFriendPop", () -> ModConfig.crystalNoFriendPop, () -> ModConfig.crystalNoFriendPop = !ModConfig.crystalNoFriendPop,
                "Защита друзей от сплеша кристаллов (не ставить/взрывать, если заденет друга).");
        ca.slider("ArmorBreak %", 0, 30, () -> ModConfig.crystalArmorBreakPct, v -> ModConfig.crystalArmorBreakPct = v,
                v -> v == 0 ? "ArmorFP: выкл" : "ArmorFP: <=" + v + "%", "Авто-FacePlace (мин. урон 2.0), если любая часть брони цели ниже % прочности.");
        ca.toggle("Sequential", () -> ModConfig.crystalSequential, () -> ModConfig.crystalSequential = !ModConfig.crystalSequential,
                "Мгновенно переставлять новый кристалл сразу после взрыва старого в тот же тик.");

        ModuleEntry sur = c.add("surround", "Surround", "Обстройка ног (Mio FeetPlace): Sequential Pre-Replace, сбивание кристаллов, Extend и DoubleHeight (.surround).",
                () -> false, () -> ModConfig.surroundEnabled, Surround::toggle);
        sur.toggle("Автоцентр", () -> ModConfig.surroundAutoCenter, () -> ModConfig.surroundAutoCenter = !ModConfig.surroundAutoCenter,
                "Центрироваться в середине блока при включении.");
        sur.toggle("Выкл. прыжок", () -> ModConfig.surroundAutoDisableJump, () -> ModConfig.surroundAutoDisableJump = !ModConfig.surroundAutoDisableJump,
                "Автоматически выключаться при прыжке вверх.");
        sur.toggle("Повороты", () -> ModConfig.surroundRotate, () -> ModConfig.surroundRotate = !ModConfig.surroundRotate,
                "Поворачивать серверный взгляд на ставимый блок.");
        sur.toggle("Extend", () -> ModConfig.surroundExtend, () -> ModConfig.surroundExtend = !ModConfig.surroundExtend,
                "Расширять обстройку на весь реальный хитбокс игрока, если вы на стыке блоков.");
        sur.toggle("Бить крист.", () -> ModConfig.surroundBreakCrystals, () -> ModConfig.surroundBreakCrystals = !ModConfig.surroundBreakCrystals,
                "Сбивать кристаллы, мешающие постановке обсидиана (с защитой NoSelfPop).");
        sur.toggle("Sequential", () -> ModConfig.surroundSequential, () -> ModConfig.surroundSequential = !ModConfig.surroundSequential,
                "Мгновенно восстанавливать сломанную стену в тот же тик по пакету обновления блока.");
        sur.toggle("DoubleHeight", () -> ModConfig.surroundDoubleHeight, () -> ModConfig.surroundDoubleHeight = !ModConfig.surroundDoubleHeight,
                "Достраивать второй ряд обсидиана на уровне головы от FacePlace.");

        ModuleEntry blk = c.add("blocker", "Blocker", "Защита ломаемого surround и потолка (Anti-City + Anti-CEV) по прогрессу копания врагов (.blocker).",
                () -> false, () -> ModConfig.blockerEnabled, Blocker::toggle);
        blk.toggle("Стены (City)", () -> ModConfig.blockerSurround, () -> ModConfig.blockerSurround = !ModConfig.blockerSurround,
                "Ставить внешний обсидиан при копании вашего surround.");
        blk.toggle("Лицо (Face)", () -> ModConfig.blockerFace, () -> ModConfig.blockerFace = !ModConfig.blockerFace,
                "Ставить блок сверху над ломаемой стеной.");
        blk.toggle("Anti-CEV", () -> ModConfig.blockerAntiCev, () -> ModConfig.blockerAntiCev = !ModConfig.blockerAntiCev,
                "Ставить блок выше потолка, когда враг копает блок над вашей головой.");
        blk.slider("Порог трещ.", 1, 9, () -> ModConfig.blockerMinStage, v -> ModConfig.blockerMinStage = v,
                v -> "Стадия: " + v + "/9", "Стадия разрушения блока, на которой Blocker реагирует.");

        ModuleEntry tb = c.add("triggerbot", "TriggerBot", "Легитная автоатака строго по цели под прицелом без поворотов (LiquidBounce + Nurik / .trigger).",
                () -> false, () -> ModConfig.triggerBotEnabled, TriggerBot::toggle);
        tb.slider("Заряд удара", 50, 100, () -> ModConfig.triggerBotDelayPercent, v -> ModConfig.triggerBotDelayPercent = v,
                v -> "Заряд: " + v + "%", "Минимальный заряд оружия перед ударом.");
        String[] tbTargets = {"Игроки+Мобы", "Игроки", "Мобы", "Все"};
        tb.cycle(() -> "Цели: " + tbTargets[ModConfig.clamp(ModConfig.triggerBotTargetMode, 0, 3)],
                () -> ModConfig.triggerBotTargetMode = (ModConfig.triggerBotTargetMode + 1) % 4, "Кого атакует TriggerBot.");
        tb.toggle("Только криты", () -> ModConfig.triggerBotCritsOnly, () -> ModConfig.triggerBotCritsOnly = !ModConfig.triggerBotCritsOnly,
                "Бить только на спаде прыжка (критические удары).");
        tb.toggle("Только оружие", () -> ModConfig.triggerBotOnlyWeapon, () -> ModConfig.triggerBotOnlyWeapon = !ModConfig.triggerBotOnlyWeapon,
                "Срабатывать только с мечом/топором/булавой/трезубцем в руке.");
        tb.toggle("Multitask", () -> ModConfig.triggerBotMultitask, () -> ModConfig.triggerBotMultitask = !ModConfig.triggerBotMultitask,
                "Разрешить атаку во время использования предмета.");

        ModuleEntry ks = c.add("keepsprint", "KeepSprint", "Не гасит спринт и скорость бега до 60% при ударе по цели (LiquidBounce 26.3 / .keepsprint).",
                () -> false, () -> ModConfig.keepSprintEnabled, () -> {
                    ModConfig.keepSprintEnabled = !ModConfig.keepSprintEnabled;
                    if (!ModConfig.keepSprintEnabled) KeepSprint.reset();
                });
        ks.slider("Скорость", 60, 100, () -> ModConfig.keepSprintMotionPercent, v -> ModConfig.keepSprintMotionPercent = v,
                v -> "Скорость: " + v + "%", "Сохраняемая горизонтальная скорость при ударе (ваниль 60%).");
        ks.slider("При уроне", 60, 100, () -> ModConfig.keepSprintHurtPercent, v -> ModConfig.keepSprintHurtPercent = v,
                v -> "В бою: " + v + "%", "Сохраняемая скорость, когда вы сами получаете урон.");

        ModuleEntry nmc = c.add("nomisscooldown", "NoMissCooldown", "Убирает 10-тиковый штраф промаха (missTime) и/или отменяет взмах в воздух (LiquidBounce 26.3).",
                () -> false, () -> ModConfig.noMissCooldownEnabled, () -> ModConfig.noMissCooldownEnabled = !ModConfig.noMissCooldownEnabled);
        nmc.toggle("Без штрафа", () -> ModConfig.noMissRemoveDelay, () -> ModConfig.noMissRemoveDelay = !ModConfig.noMissRemoveDelay,
                "Убирает задержку 10 тиков при промахе ЛКМ.");
        nmc.toggle("Анти-промах", () -> ModConfig.noMissCancelAirSwing, () -> ModConfig.noMissCancelAirSwing = !ModConfig.noMissCancelAirSwing,
                "Отменяет взмах ЛКМ в воздух, если под прицелом нет цели/блока.");

        ModuleEntry sk = c.add("spearkill", "SpearKill", "Атака и разгон копьём 26.3 (KineticWeapon): рывок к цели под прицелом или SpearBoost (.spear).", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.spearKillEnabled, SpearKill::toggle);
        sk.slider("Дальность", 6, 120, () -> ModConfig.spearMaxRange, v -> ModConfig.spearMaxRange = v,
                v -> "Дист.: " + v + " бл.", "Максимальная дистанция поиска цели для рывка копьём.");
        sk.slider("Скорость", 20, 100, () -> ModConfig.spearMaxSpeedTenths, v -> ModConfig.spearMaxSpeedTenths = v,
                v -> String.format("Скор.: %.1f", v / 10.0), "Максимальная скорость рывка копьём за тик.");
        sk.toggle("SpearBoost", () -> ModConfig.spearBoostMode, () -> ModConfig.spearBoostMode = !ModConfig.spearBoostMode,
                "ВКЛ — ускорение по взгляду вместо телепорт-рывка туда-обратно.");

        ModuleEntry aa = c.add("anchoraura", "AnchorAura", "Автоустановка, зарядка светящимся камнем и подрыв якорей возрождения вне Незера (.anchor).", () -> false,
                () -> ModConfig.anchorAuraEnabled, AnchorAura::toggle);
        aa.slider("Дистанция", 25, 55, () -> ModConfig.anchorRangeTenths, v -> ModConfig.anchorRangeTenths = v,
                v -> String.format("Дист.: %.1f бл.", v / 10.0), "Дальность установки и подрыва якорей.");
        aa.slider("Мин. урон", 1, 36, () -> ModConfig.anchorMinDmg, v -> ModConfig.anchorMinDmg = v,
                v -> "Мин. урон: " + v, "Минимальный урон якоря по врагу.");
        aa.slider("Макс. себе", 1, 36, () -> ModConfig.anchorMaxSelfDmg, v -> ModConfig.anchorMaxSelfDmg = v,
                v -> "Макс. себе: " + v, "Максимальный допустимый урон себе.");
        aa.slider("Задержка", 0, 8, () -> ModConfig.anchorDelayTicks, v -> ModConfig.anchorDelayTicks = v,
                v -> "Пауза: " + v + "т", "Пауза в тиках между действиями AnchorAura.");
        aa.toggle("Повороты", () -> ModConfig.anchorRotate, () -> ModConfig.anchorRotate = !ModConfig.anchorRotate,
                "Серверные повороты на якорь через RotationManager.");
        aa.toggle("NoFriendPop", () -> ModConfig.anchorNoFriendPop, () -> ModConfig.anchorNoFriendPop = !ModConfig.anchorNoFriendPop,
                "Защита друзей от взрыва якоря возрождения.");
        aa.toggle("StrictDir", () -> ModConfig.anchorStrictDirection, () -> ModConfig.anchorStrictDirection = !ModConfig.anchorStrictDirection,
                "Выбор видимой грани якоря под GrimAC (работает и под потолком).");

        c.add("autotrap", "AutoTrap", "Автоматически застраивает ближайшего врага обсидианом (стены + крыша).", () -> false,
                () -> ModConfig.autoTrapEnabled, () -> ModConfig.autoTrapEnabled = !ModConfig.autoTrapEnabled);
        c.add("selftrap", "SelfTrap", "Автоматически закрывает вашу голову обсидианом сверху от кристаллов и булавы.", () -> false,
                () -> ModConfig.selfTrapEnabled, () -> ModConfig.selfTrapEnabled = !ModConfig.selfTrapEnabled);
        c.add("holefiller", "HoleFiller", "Автоматически заливает обсидианом свободные холки рядом с врагом.", () -> false,
                () -> ModConfig.holeFillerEnabled, () -> ModConfig.holeFillerEnabled = !ModConfig.holeFillerEnabled);
        c.add("antiphase", "AntiPhase", "Ставит блок/лестницу в ноги врага, пытающегося зафазиться в стену.", () -> false,
                () -> ModConfig.antiPhaseEnabled, () -> ModConfig.antiPhaseEnabled = !ModConfig.antiPhaseEnabled);
        c.add("antipearl", "AntiPearl", "Прогнозирует траекторию вражеского жемчуга и ставит обсидиан в точку прилёта.", () -> false,
                () -> ModConfig.antiPearlEnabled, () -> {
                    ModConfig.antiPearlEnabled = !ModConfig.antiPearlEnabled;
                    if (!ModConfig.antiPearlEnabled) TacticalTrap.reset();
                });

        ModuleEntry abr = c.add("autobow", "AutoBowRelease", "Автоматически отпускает тетиву лука на заданном натяжении + автовыстрел арбалета.", () -> false,
                () -> ModConfig.autoBowReleaseEnabled, () -> {
                    ModConfig.autoBowReleaseEnabled = !ModConfig.autoBowReleaseEnabled;
                    if (!ModConfig.autoBowReleaseEnabled) AutoBowRelease.reset();
                });
        abr.slider("Натяжение", 3, 20, () -> ModConfig.autoBowChargeTicks, v -> ModConfig.autoBowChargeTicks = v,
                v -> "Тиков: " + v, "Число тиков натяжения лука перед автовыстрелом.");
        abr.toggle("Арбалет", () -> ModConfig.autoBowCrossbow, () -> ModConfig.autoBowCrossbow = !ModConfig.autoBowCrossbow,
                "Автоматически выстреливать уже заряженный арбалет в руке.");

        ModuleEntry bt = c.add("backtrack", "Backtrack", "Задерживает входящие пакеты позиции цели в бою (LiquidBounce) для стабильных комбо под GrimAC.",
                () -> false, () -> ModConfig.backtrackEnabled, () -> {
                    ModConfig.backtrackEnabled = !ModConfig.backtrackEnabled;
                    if (!ModConfig.backtrackEnabled) Backtrack.reset(true);
                });
        bt.slider("Задержка мс", 20, 350, () -> ModConfig.backtrackDelayMs, v -> ModConfig.backtrackDelayMs = v,
                v -> "Задерж.: " + v + " мс", "Время удержания пакетов цели (рекомендуется 100–150 мс).");
        bt.slider("Дистанция", 20, 60, () -> ModConfig.backtrackRangeTenths, v -> ModConfig.backtrackRangeTenths = v,
                v -> String.format("Дист.: %.1f бл.", v / 10.0), "Максимальная дальность удержания цели.");
        bt.toggle("Только в бою", () -> ModConfig.backtrackAttackOnly, () -> ModConfig.backtrackAttackOnly = !ModConfig.backtrackAttackOnly,
                "ВКЛ — включается после удара по цели; ВЫКЛ — срабатывает по дистанции.");

        c.add("criticals", "Пакет-криты", "Критические удары 1.5x с места без прыжка.", () -> false,
                () -> ModConfig.packetCriticalsEnabled, () -> ModConfig.packetCriticalsEnabled = !ModConfig.packetCriticalsEnabled);
        ModuleEntry skb = c.add("superkb", "Супер-откид", "Усиленный откид с каждого удара (поддерживает легитный W-tap для GrimAC и пакетный режим).", () -> false,
                () -> ModConfig.superKnockbackEnabled, () -> ModConfig.superKnockbackEnabled = !ModConfig.superKnockbackEnabled);
        skb.toggle("Легит W-tap", () -> ModConfig.superKbLegit, () -> ModConfig.superKbLegit = !ModConfig.superKbLegit,
                "ВКЛ — легитная пауза спринта (для GrimAC); ВЫКЛ — пакетный STOP/START спринта.");

        ModuleEntry mace = c.add("macesmash", "Удар булавой", "Пакетный скачок вверх + автосвап на булаву при пикировании с элитр/падении.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.maceSmashEnabled, () -> ModConfig.maceSmashEnabled = !ModConfig.maceSmashEnabled);
        mace.slider("Высота", 5, 19, () -> ModConfig.maceSmashHeight, v -> ModConfig.maceSmashHeight = v,
                v -> "Высота: " + v + " бл.", "Высота виртуального падения булавой.");
        mace.toggle("Элитры-свап", () -> ModConfig.maceElytraSwap, () -> ModConfig.maceElytraSwap = !ModConfig.maceElytraSwap,
                "Скрыто подставлять булаву из хотбара при атаке в падении или полёте на элитрах.");

        ModuleEntry tpHit = c.add("tphit", "TP-Hit", "Удар по врагам и клик по рычагам/дверям до 16 блоков за 1 тик.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.tpHitEnabled, () -> ModConfig.tpHitEnabled = !ModConfig.tpHitEnabled);
        tpHit.slider("Дальность", 5, 16, () -> ModConfig.tpHitRange, v -> ModConfig.tpHitRange = v,
                v -> "Дальность: " + v + " бл.", "Максимальная дистанция TP-Hit.");

        ModuleEntry bomb = c.add("bowbomb", "Bow/Pearl Bomb", "Пакетный рывок при выстреле из лука/трезубца или броске жемчуга.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.bowPearlBombEnabled, () -> ModConfig.bowPearlBombEnabled = !ModConfig.bowPearlBombEnabled);
        bomb.slider("Сила", 1, 10, () -> ModConfig.bowPearlBombPower, v -> ModConfig.bowPearlBombPower = v,
                v -> "Сила: " + v + "/10", "Мощность импульса стрелы / жемчуга.");

        c.add("shieldbreaker", "Ломатель щитов", "Скрыто подставляет топор против врага со щитом.", () -> false,
                () -> ModConfig.shieldBreakerEnabled, () -> ModConfig.shieldBreakerEnabled = !ModConfig.shieldBreakerEnabled);
        c.add("breachswap", "Свап на удар", "Скрыто подставляет булаву с Пробиванием или меч с Огнём.", () -> false,
                () -> ModConfig.breachSwapEnabled, () -> ModConfig.breachSwapEnabled = !ModConfig.breachSwapEnabled);
        c.add("autolooting", "Авто-добыча", "Скрыто подставляет меч с Добычей при добивании мобов.", () -> false,
                () -> ModConfig.autoLootingEnabled, () -> ModConfig.autoLootingEnabled = !ModConfig.autoLootingEnabled);
        c.add("blink", "Блинк (Blink)", "Замораживает пакеты движения до выключения (.blink).", ModuleCatalog::isRiskyBlocked,
                () -> BlinkState.active, () -> BlinkState.toggle(Minecraft.getInstance().player));
        return c;
    }

    private static CategoryCol buildElytraCategory() {
        CategoryCol c = new CategoryCol("Элитры");
        c.add("autodeploy", "Автораскрытие", "Раскрывает элитры в последний момент перед землёй.", () -> false,
                () -> ModConfig.autoDeployEnabled, () -> ModConfig.autoDeployEnabled = !ModConfig.autoDeployEnabled);
        c.add("autoelytraswap", "Авто-броня", "Надевает элитры в прыжке и возвращает нагрудник при приземлении.", () -> false,
                () -> ModConfig.autoElytraSwapEnabled, () -> ModConfig.autoElytraSwapEnabled = !ModConfig.autoElytraSwapEnabled);
        ModuleEntry er = c.add("elytrareplace", "Замена элитр", "Автоматически меняет изношенные элитры на целые из инвентаря прямо в полёте.", () -> false,
                () -> ModConfig.elytraReplaceEnabled, () -> {
                    ModConfig.elytraReplaceEnabled = !ModConfig.elytraReplaceEnabled;
                    if (!ModConfig.elytraReplaceEnabled) ElytraReplace.reset();
                });
        er.slider("Порог прочн.", 2, 100, () -> ModConfig.elytraReplaceDurability, v -> ModConfig.elytraReplaceDurability = v,
                v -> "Ост.: <=" + v, "Остаток прочности элитр, при котором они заменяются на новые.");
        c.add("autoboost", "Авто-ракета", "Запускает фейерверк из руки при падении скорости.", () -> false,
                () -> ModConfig.autoBoostEnabled, () -> ModConfig.autoBoostEnabled = !ModConfig.autoBoostEnabled);
        c.add("pitch40", "Pitch40", "Бесконечный полёт без ракет (+38° / -42°). Зажмите Shift для снижения.", () -> false,
                () -> ModConfig.elytraPitchEnabled, () -> ModConfig.elytraPitchEnabled = !ModConfig.elytraPitchEnabled);

        ModuleEntry fw = c.add("fireworkspeed", "Ракеты", "Своя скорость фейерверков (5–100 бл/с или без лимита).", () -> false,
                () -> ModConfig.uncapFireworkSpeed, () -> ModConfig.uncapFireworkSpeed = !ModConfig.uncapFireworkSpeed);
        fw.sliderDynamic("Скорость", ModConfig.MIN_FIREWORK_BPS,
                () -> ModConfig.antiMovedWronglyEnabled ? ModConfig.SAFE_MAX_FIREWORK_BPS : ModConfig.MAX_FIREWORK_BPS,
                () -> ModConfig.maxFireworkSpeedBps <= 0 ? ModConfig.MAX_FIREWORK_BPS : ModConfig.maxFireworkSpeedBps,
                v -> ModConfig.maxFireworkSpeedBps = v,
                v -> "Скорость: " + v + " бл/с", "Целевая скорость полёта на фейерверке.");

        ModuleEntry fwh = c.add("fireworkhyper", "Firework Hyper", "GrimAC 2.3.75 обход на ракетах (EXP-09): до 46–58 бл/с по диагонали, тормоз на Shift и скрытый WASD-стрейф (.fwh).",
                () -> false, () -> ModConfig.fireworkHyperEnabled, FireworkHyperSpeed::toggle);
        fwh.slider("Макс. скорость", 30, 58, () -> ModConfig.fireworkHyperMaxBps, v -> ModConfig.fireworkHyperMaxBps = v,
                v -> "Лимит: " + v + " бл/с", "Потолок скорости на ракете (46 — оптимум для 45° диагонали без кика, до 58 на 3D-диагонали).");
        fwh.toggle("Тормоз (Shift)", () -> ModConfig.fireworkHyperBrake, () -> ModConfig.fireworkHyperBrake = !ModConfig.fireworkHyperBrake,
                "Мгновенная бесфлаговая остановка до 0 бл/с в воздухе при зажатии Shift во время ракеты.");
        fwh.toggle("WASD Контроль", () -> ModConfig.fireworkHyperStrafe, () -> ModConfig.fireworkHyperStrafe = !ModConfig.fireworkHyperStrafe,
                "Скрытый поворот через RotationManager при A/D/S и Space — свободный стрейф и взлёт без вращения камеры.");
        fwh.toggle("Держать высоту", () -> ModConfig.fireworkHyperLevelLock, () -> ModConfig.fireworkHyperLevelLock = !ModConfig.fireworkHyperLevelLock,
                "Удерживает dy = 0 при горизонтальном взгляде (|pitch| < 12°) для ровного полёта.");
        fwh.toggle("Анти-столкновение", () -> ModConfig.fireworkHyperWallSafe, () -> ModConfig.fireworkHyperWallSafe = !ModConfig.fireworkHyperWallSafe,
                "Автоматически сбрасывает скорость перед препятствием на траектории.");
        fwh.toggle("Авто-ракета", () -> ModConfig.fireworkHyperAutoRocket, () -> ModConfig.fireworkHyperAutoRocket = !ModConfig.fireworkHyperAutoRocket,
                "Автоматически поджигает следующую ракету из руки/оффхенда без просадки скорости.");
        fwh.toggle("Авто-диагональ 45°", () -> ModConfig.fireworkHyperAutoDiag, () -> ModConfig.fireworkHyperAutoDiag = !ModConfig.fireworkHyperAutoDiag,
                "Скрыто выравнивает курс по ближайшей диагонали 45° для постоянных ~46.7 бл/с.");
        fwh.toggle("Портал ∞ (EXP-18)", () -> ModConfig.fireworkHyperPortal, () -> ModConfig.fireworkHyperPortal = !ModConfig.fireworkHyperPortal,
                "После влёта в портал Незера/Энда на ракете включает бесконечный полёт без фейерверков (.fwh inf).");
        fwh.toggle("Авто-запуск в портале", () -> ModConfig.fireworkHyperAutoPortal, () -> ModConfig.fireworkHyperAutoPortal = !ModConfig.fireworkHyperAutoPortal,
                "В портале Незера сам прыгает, раскрывает элитры и запускает ракету перед телепортом для EXP-18.");
        fwh.slider("Тик в портале", 5, 75, () -> ModConfig.fireworkHyperPortalTick, v -> ModConfig.fireworkHyperPortalTick = v,
                v -> "Запуск: " + v + "т", "На каком тике в портале прыгать и пускать ракету (16т под ускоренный портал 23-24т, 66т под ваниль 80т).");

        ModuleEntry re = c.add("rocketextender", "RocketExtender", "Продлевает полёт одной ракеты удержанием ping-пакетов (Open-Zio / .rocket).", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.rocketExtenderEnabled, RocketExtender::toggle);
        re.slider("Таймаут с", 3, 55, () -> ModConfig.rocketExtenderTimeoutSec, v -> ModConfig.rocketExtenderTimeoutSec = v,
                v -> "Лимит: " + v + "с", "Максимальное время продления одной ракеты.");
        re.toggle("Держать без эл.", () -> ModConfig.rocketExtenderHold, () -> ModConfig.rocketExtenderHold = !ModConfig.rocketExtenderHold,
                "Не сбрасывать продление при кратком выходе из полёта.");

        c.add("elytrarecast", "ElytraRecast", "Моментально перезапускает элитры при касании земли, если зажат пробел (LiquidBounce 26.3).", () -> false,
                () -> ModConfig.elytraRecastEnabled, () -> ModConfig.elytraRecastEnabled = !ModConfig.elytraRecastEnabled);

        c.add("nokinetic", "Анти-удар стен", "Гасит скорость перед столкновением со стеной.", () -> false,
                () -> ModConfig.noKineticDamageEnabled, () -> ModConfig.noKineticDamageEnabled = !ModConfig.noKineticDamageEnabled);
        c.add("elytrabounce", "Элитры-прыжки", "Разгон на элитрах под скрытым углом по удержанию пробела.", () -> false,
                () -> ModConfig.elytraBounceEnabled, () -> ModConfig.elytraBounceEnabled = !ModConfig.elytraBounceEnabled);

        ModuleEntry lava = c.add("lavaspoof", "Взлёт в лаве", "Пакетный VClip-взлёт из глубины лавы.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.lavaSpoofEnabled, () -> ModConfig.lavaSpoofEnabled = !ModConfig.lavaSpoofEnabled);
        lava.cycle(() -> "Задержка: " + ModConfig.holdTicks + "т", ModConfig::cycleHoldTicks,
                "Время удержания позиции в воздухе при спуфе.");

        c.add("surfacetakeoff", "С воды/лавы", "Взлёт с поверхности воды/лавы по ПКМ фейерверком.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.surfaceTakeoffEnabled, () -> ModConfig.surfaceTakeoffEnabled = !ModConfig.surfaceTakeoffEnabled);
        c.add("airbrake", "Тормоз (Shift)", "Плавное зависание в воздухе при зажатии Shift.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.airBrakeEnabled, () -> ModConfig.airBrakeEnabled = !ModConfig.airBrakeEnabled);

        ModuleEntry ctrl = c.add("elytracontrol", "Контроль полёта", "Свободный полёт WASD + Пробел/Shift без ракет.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.elytraControlEnabled, () -> ModConfig.elytraControlEnabled = !ModConfig.elytraControlEnabled);
        ctrl.slider("Скорость", 10, 60, () -> ModConfig.elytraControlSpeedBps, v -> ModConfig.elytraControlSpeedBps = v,
                v -> "Полёт: " + v + " бл/с", "Скорость свободного полёта.");
        return c;
    }

    private static CategoryCol buildMovementCategory() {
        CategoryCol c = new CategoryCol("Движ.");
        c.add("alwayssprint", "Всегда спринт", "Ванильный автоспринт через KeyboardInput (как реальный Ctrl — без откатов на GrimAC).", () -> false,
                () -> ModConfig.alwaysSprintEnabled, () -> ModConfig.alwaysSprintEnabled = !ModConfig.alwaysSprintEnabled);
        c.add("nojumpdelay", "Прыжок без кд", "Убирает паузу между прыжками при удержании пробела.", () -> false,
                () -> ModConfig.noJumpDelayEnabled, () -> ModConfig.noJumpDelayEnabled = !ModConfig.noJumpDelayEnabled);
        ModuleEntry sw = c.add("safewalk", "SafeWalk", "Не даёт упасть с края блока (обычный или легитный авто-Shift для GrimAC).", () -> false,
                () -> ModConfig.safeWalkEnabled, () -> ModConfig.safeWalkEnabled = !ModConfig.safeWalkEnabled);
        sw.toggle("Авто-Shift (Grim)", () -> ModConfig.safeWalkLegitShift, () -> ModConfig.safeWalkLegitShift = !ModConfig.safeWalkLegitShift,
                "ВКЛ — зажимает настоящий Shift на краю блока (обход GrimAC); ВЫКЛ — классический SafeWalk.");
        c.add("grimscaffold", "GrimScaffold", "Подставка блоков под ноги с поворотами RotationManager и реальным sequence.", () -> false,
                () -> ModConfig.grimScaffoldEnabled, () -> ModConfig.grimScaffoldEnabled = !ModConfig.grimScaffoldEnabled);
        c.add("grimairplace", "GrimAirPlace", "Установка блоков в воздухе по ПКМ на серверах GrimAC.", () -> false,
                () -> ModConfig.grimAirPlaceEnabled, () -> ModConfig.grimAirPlaceEnabled = !ModConfig.grimAirPlaceEnabled);

        c.add("snaptap", "SnapTap (SOCD)", "При одновременном нажатии A+D или W+S приоритет у последней клавиши (мгновенный стрейф, 100% легит).", () -> false,
                () -> ModConfig.snapTapEnabled, () -> {
                    ModConfig.snapTapEnabled = !ModConfig.snapTapEnabled;
                    if (!ModConfig.snapTapEnabled) SnapTap.reset();
                });

        ModuleEntry wh = c.add("windhop", "WindHop", "Авто-прыжок и рывок Зарядом ветра при удержании пробела (LiquidBounce + Nurik / .windhop).", () -> false,
                () -> ModConfig.windHopEnabled, AutoWindCharge::toggle);
        wh.toggle("Гориз. рывок", () -> ModConfig.windHopHorizontal, () -> ModConfig.windHopHorizontal = !ModConfig.windHopHorizontal,
                "На спринте бросать заряд назад-вниз для дальнего рывка вперёд.");
        wh.slider("Угол броска", 55, 90, () -> ModConfig.windHopPitch, v -> ModConfig.windHopPitch = v,
                v -> "Угол: " + v + "°", "Угол наклона камеры для горизонтального рывка.");

        ModuleEntry hs = c.add("holesnap", "HoleSnap", "Быстрый затяг в ближайшую безопасную холку 1×1 (Open-Zio / .holesnap).", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.holeSnapEnabled, HoleSnap::toggle);
        hs.slider("Радиус", 2, 8, () -> ModConfig.holeSnapRange, v -> ModConfig.holeSnapRange = v,
                v -> "Радиус: " + v + " бл.", "Максимальная дистанция поиска безопасной холки.");
        hs.toggle("Автовыкл.", () -> ModConfig.holeSnapAutoDisable, () -> ModConfig.holeSnapAutoDisable = !ModConfig.holeSnapAutoDisable,
                "Автоматически выключаться после попадания в центр холки.");
        c.add("guimove", "Gui Move", "Ходьба и прыжки в открытом инвентаре (автопауза при вводе текста и перетаскивании в GrimAC).", () -> false,
                () -> ModConfig.guiMoveEnabled, () -> ModConfig.guiMoveEnabled = !ModConfig.guiMoveEnabled);

        ModuleEntry step = c.add("step", "Авто-шаг (Step)", "Плавный заход на блоки без прыжка.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.stepEnabled, () -> ModConfig.stepEnabled = !ModConfig.stepEnabled);
        step.slider("Высота шага", 10, 20, () -> ModConfig.stepHeightTenths, v -> ModConfig.stepHeightTenths = v,
                v -> String.format("Шаг: %.1f бл.", v / 10.0), "Высота автоматического шага.");

        ModuleEntry hj = c.add("highjump", "Высокий прыжок", "Увеличивает высоту обычного прыжка.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.highJumpEnabled, () -> ModConfig.highJumpEnabled = !ModConfig.highJumpEnabled);
        hj.slider("Множитель", 100, 250, () -> ModConfig.highJumpPercent, v -> ModConfig.highJumpPercent = v,
                v -> String.format("Прыжок: %.2fx", v / 100.0), "Высота прыжка.");

        c.add("fastsneak", "Быстр. присед", "Движение на Shift со скоростью ходьбы.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.fastSneakEnabled, () -> ModConfig.fastSneakEnabled = !ModConfig.fastSneakEnabled);
        c.add("fastclimb", "Быстр. лестницы", "Ускоренный подъём и зависание на лестницах.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.fastClimbEnabled, () -> ModConfig.fastClimbEnabled = !ModConfig.fastClimbEnabled);
        c.add("airstrafe", "Контр. воздуха", "Мгновенный разворот и остановка в прыжке (AirStrafe).", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.airStrafeEnabled, () -> ModConfig.airStrafeEnabled = !ModConfig.airStrafeEnabled);
        c.add("spider", "Паук (стены)", "Подъём по вертикальным стенам.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.spiderEnabled, () -> ModConfig.spiderEnabled = !ModConfig.spiderEnabled);
        c.add("reversestep", "Быстр. спуск", "Притягивание к земле при сходе со ступенек.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.reverseStepEnabled, () -> ModConfig.reverseStepEnabled = !ModConfig.reverseStepEnabled);
        c.add("airfreeze", "Air Freeze", "Зависание в воздухе заморозкой пакетов (.freeze).", ModuleCatalog::isRiskyBlocked,
                () -> AirFreezeState.active, () -> AirFreezeState.toggle(Minecraft.getInstance().player));
        return c;
    }

    private static CategoryCol buildFluidCategory() {
        CategoryCol c = new CategoryCol("Вода");
        c.add("fastswim", "Быстр. плавание", "Ванильный вход в позу плавания в воде через sprint-ввод (без спуфа и триггеров GrimAC).", () -> false,
                () -> ModConfig.autoFastSwimEnabled, () -> ModConfig.autoFastSwimEnabled = !ModConfig.autoFastSwimEnabled);
        c.add("fastsink", "Быстр. погруж.", "Быстрое погружение в воде и лаве на Shift.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.fastSinkEnabled, () -> ModConfig.fastSinkEnabled = !ModConfig.fastSinkEnabled);
        c.add("jesus", "Ходьба по воде", "Ходьба по поверхности воды и лавы (Shift — нырнуть).", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.jesusEnabled, () -> ModConfig.jesusEnabled = !ModConfig.jesusEnabled);
        c.add("nofluidpush", "Нет течения", "Отключает снос потоками воды и лавы.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.noFluidPushEnabled, () -> ModConfig.noFluidPushEnabled = !ModConfig.noFluidPushEnabled);

        ModuleEntry fs = c.add("fluidspeed", "Скор. жидкостей", "Ускоряет плавание в воде и лаве.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.fluidSpeedEnabled, () -> ModConfig.fluidSpeedEnabled = !ModConfig.fluidSpeedEnabled);
        fs.slider("Множитель", 100, 300, () -> ModConfig.fluidSpeedPercent, v -> ModConfig.fluidSpeedPercent = v,
                v -> String.format("Скорость: %.1fx", v / 100.0), "Множитель скорости в жидкостях.");

        c.add("waterdip", "Тягун на суше", "Water-Dip Riptide: пакетный нырок в ближайшую воду при отпускании трезубца.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.waterDipRiptideEnabled, () -> ModConfig.waterDipRiptideEnabled = !ModConfig.waterDipRiptideEnabled);
        return c;
    }

    private static CategoryCol buildDefenseCategory() {
        CategoryCol c = new CategoryCol("Защита");

        ModuleEntry totem = c.add("autototem", "AutoTotem", "AutoTotem v2: Lethal Crystal/Fall, TotemMaceDive, Mainhand Totem и Offhand Gapple/Crystal.", () -> false,
                () -> ModConfig.autoTotemEnabled, () -> ModConfig.autoTotemEnabled = !ModConfig.autoTotemEnabled);
        totem.slider("Порог ХП", 4, 20, () -> ModConfig.autoTotemHealth, v -> ModConfig.autoTotemHealth = v,
                v -> "Тотем ХП: <=" + v, "Ставить тотем при здоровье не выше порога.");
        String[] offModes = {"Тотем", "Гэппл (ПКМ)", "Гэппл", "Кристалл"};
        totem.cycle(() -> "Левая: " + offModes[ModConfig.clamp(ModConfig.autoTotemOffhandMode, 0, 3)],
                () -> ModConfig.autoTotemOffhandMode = (ModConfig.autoTotemOffhandMode + 1) % 4,
                "Предмет в левой руке при безопасном ХП (при угрозе мгновенно ставится тотем).");
        totem.toggle("Lethal Check", () -> ModConfig.autoTotemLethal, () -> ModConfig.autoTotemLethal = !ModConfig.autoTotemLethal,
                "Мгновенно ставить тотем при смертельном кристалле рядом или опасном падении.");
        totem.toggle("MaceDive", () -> ModConfig.autoTotemMaceDive, () -> ModConfig.autoTotemMaceDive = !ModConfig.autoTotemMaceDive,
                "Ставить тотем, если сверху на вас пикирует враг с булавой (LiquidBounce).");
        totem.toggle("Mainhand", () -> ModConfig.autoTotemMainhand, () -> ModConfig.autoTotemMainhand = !ModConfig.autoTotemMainhand,
                "Аварийно переключить хотбар на тотем в основной руке, если оффхэнд пуст.");
        totem.toggle("Crapple", () -> ModConfig.autoTotemCrapple, () -> ModConfig.autoTotemCrapple = !ModConfig.autoTotemCrapple,
                "Использовать обычное золотое яблоко при активном поглощении вместо чаренного.");
        totem.toggle("Grim-свап", () -> ModConfig.autoTotemStrict, () -> ModConfig.autoTotemStrict = !ModConfig.autoTotemStrict,
                "Использовать F-свап из хотбара и 1-кликовый SWAP с паузой спринта (для GrimAC).");

        ModuleEntry armor = c.add("autoarmor", "AutoArmor", "Автоподбор лучшей брони по чарам/прочности + BlastProt штаны + SaveArmor.", () -> false,
                () -> ModConfig.autoArmorEnabled, () -> {
                    ModConfig.autoArmorEnabled = !ModConfig.autoArmorEnabled;
                    if (!ModConfig.autoArmorEnabled) AutoArmor.reset();
                });
        String[] armorPrios = {"Защита", "Взрывоуст."};
        armor.cycle(() -> "Приор.: " + armorPrios[ModConfig.clamp(ModConfig.autoArmorPriorityMode, 0, 1)],
                () -> ModConfig.autoArmorPriorityMode = (ModConfig.autoArmorPriorityMode + 1) % 2,
                "Приоритетное зачарование брони.");
        armor.toggle("Штаны Взрыв.", () -> ModConfig.autoArmorBlastLeggings, () -> ModConfig.autoArmorBlastLeggings = !ModConfig.autoArmorBlastLeggings,
                "Предпочитать Взрывоустойчивость на поножах (стандарт для кристального PvP).");
        armor.toggle("ElytraPrio", () -> ModConfig.autoArmorElytraPriority, () -> ModConfig.autoArmorElytraPriority = !ModConfig.autoArmorElytraPriority,
                "Не снимать надетые элитры ради нагрудника.");
        armor.toggle("SaveArmor", () -> ModConfig.autoArmorSaveArmor, () -> ModConfig.autoArmorSaveArmor = !ModConfig.autoArmorSaveArmor,
                "Снимать/менять броню до поломки, чтобы не потерять незерит.");
        armor.slider("Мин. прочн.", 0, 50, () -> ModConfig.autoArmorMinDurability, v -> ModConfig.autoArmorMinDurability = v,
                v -> "Прочн.: " + v + "%", "Порог прочности (%) для замены или снятия брони (SaveArmor).");
        armor.toggle("Без прокл.", () -> ModConfig.autoArmorNoBinding, () -> ModConfig.autoArmorNoBinding = !ModConfig.autoArmorNoBinding,
                "Игнорировать броню с Проклятием несъёмности.");
        armor.slider("Задержка", 1, 20, () -> ModConfig.autoArmorDelayTicks, v -> ModConfig.autoArmorDelayTicks = v,
                v -> "Пауза: " + v + "т", "Пауза в тиках между заменами слотов брони.");

        ModuleEntry pop = c.add("totempop", "Учёт тотемов", "Считает срабатывания тотемов у игроков (оповещения в чат + счётчик [-N] в никах).", () -> false,
                () -> ModConfig.totemPopTrackerEnabled, () -> ModConfig.totemPopTrackerEnabled = !ModConfig.totemPopTrackerEnabled);
        pop.toggle("Писать в чат", () -> ModConfig.totemPopChatNotify, () -> ModConfig.totemPopChatNotify = !ModConfig.totemPopChatNotify,
                "Выводить в чат каждый слитый тотем и смерть игрока.");

        ModuleEntry eat = c.add("autoeat", "AutoEat", "Автоматически ест лучшую еду (сначала оффхэнд, затем хотбар), ставя ауры на паузу.", () -> false,
                () -> ModConfig.autoEatEnabled, () -> { ModConfig.autoEatEnabled = !ModConfig.autoEatEnabled; if (!ModConfig.autoEatEnabled) AutoEat.reset(); });
        eat.slider("Голод", 2, 19, () -> ModConfig.autoEatHunger, v -> ModConfig.autoEatHunger = v,
                v -> "Голод: <=" + v, "Порог сытости для авто-еды.");
        eat.slider("Здоровье", 2, 19, () -> ModConfig.autoEatHealth, v -> ModConfig.autoEatHealth = v,
                v -> "ХП: <=" + v, "Порог ХП (предпочитает золотые яблоки).");

        ModuleEntry log = c.add("autolog", "AutoLog", "AutoLog v2 (Lambda): выход по ХП, окончанию тотемов, врагу рядом или битой броне.", () -> false,
                () -> ModConfig.autoLogEnabled, () -> ModConfig.autoLogEnabled = !ModConfig.autoLogEnabled);
        log.slider("Выход ХП", 2, 18, () -> ModConfig.autoLogHealth, v -> ModConfig.autoLogHealth = v,
                v -> "Выход: <=" + v + " ХП", "Порог здоровья для отключения.");
        log.toggle("0 тотемов", () -> ModConfig.autoLogNoTotems, () -> ModConfig.autoLogNoTotems = !ModConfig.autoLogNoTotems,
                "Выйти, если в сессии были тотемы и они полностью закончились.");
        log.toggle("Враг рядом", () -> ModConfig.autoLogOnEnemy, () -> ModConfig.autoLogOnEnemy = !ModConfig.autoLogOnEnemy,
                "Выйти при приближении игрока не из списка друзей.");
        log.slider("Радиус врага", 8, 96, () -> ModConfig.autoLogEnemyRange, v -> ModConfig.autoLogEnemyRange = v,
                v -> "Дист.: " + v + "м", "Дистанция срабатывания триггера «Враг рядом».");
        log.toggle("Битая броня", () -> ModConfig.autoLogLowArmor, () -> ModConfig.autoLogLowArmor = !ModConfig.autoLogLowArmor,
                "Выйти, если любой элемент брони упал ниже 10% прочности.");

        ModuleEntry vel = c.add("velocity", "Анти-откид.", "Уменьшает или отменяет откидывание (Обычный %, Grim 2.3.71, GRIM_SKIP, Mio Grim, JumpReset).", () -> false,
                () -> ModConfig.antiVelocityEnabled, () -> ModConfig.antiVelocityEnabled = !ModConfig.antiVelocityEnabled);
        String[] velModes = {"Обычный (%)", "Grim 2.3.71", "GRIM_SKIP", "Mio Grim", "JumpReset"};
        vel.cycle(() -> "Режим: " + velModes[ModConfig.clamp(ModConfig.velocityMode, 0, 4)],
                () -> ModConfig.velocityMode = (ModConfig.velocityMode + 1) % 5,
                "Mio Grim — STOP_DESTROY без фриза; JumpReset — 100% легитный прыжок на hurtTime=9.");
        vel.slider("Процент", 0, 100, () -> ModConfig.velocityPercent, v -> ModConfig.velocityPercent = v,
                v -> "Откид: " + v + "%", "Процент оставляемого откидывания (для режима «Обычный (%)»).");
        vel.slider("Шанс Jump", 10, 100, () -> ModConfig.velocityJumpChance, v -> ModConfig.velocityJumpChance = v,
                v -> "Шанс: " + v + "%", "Шанс срабатывания легитного JumpReset при ударе.");

        ModuleEntry ns = c.add("noslow", "NoSlow", "Убирает замедление при еде, в паутине, на слизи/мёде/снегу (Обычный, Grim 2.3.71, DutyCycle, Mio Grim, 2b2t).", () -> false,
                () -> ModConfig.noSlowEnabled, () -> ModConfig.noSlowEnabled = !ModConfig.noSlowEnabled);
        String[] nsModes = {"Обычный", "Grim 2.3.71", "DutyCycle", "Mio Grim", "2b2t Swap"};
        ns.cycle(() -> "Режим: " + nsModes[ModConfig.clamp(ModConfig.noSlowMode, 0, 4)],
                () -> ModConfig.noSlowMode = (ModConfig.noSlowMode + 1) % 5,
                "Mio Grim — пакет второй рукой; 2b2t Swap — двойной свап слота; Grim 2.3.71 / DutyCycle.");
        ns.toggle("Слизь/Мёд/Снег/Паутина", () -> ModConfig.noSlowBlocksEnabled, () -> ModConfig.noSlowBlocksEnabled = !ModConfig.noSlowBlocksEnabled,
                "Снимать замедление со слизи, мёда, песка душ, рыхлого снега и паутины.");

        c.add("norotate", "NoRotate", "Запрещает серверу дёргать камеру при телепортах и откатах.", () -> false,
                () -> ModConfig.noRotateEnabled, () -> ModConfig.noRotateEnabled = !ModConfig.noRotateEnabled);
        c.add("noserverslot", "NoServerSlot", "Запрещает серверу принудительно переключать активный слот хотбара (LiquidBounce / Mio).", () -> false,
                () -> ModConfig.noServerSlotEnabled, () -> ModConfig.noServerSlotEnabled = !ModConfig.noServerSlotEnabled);
        ModuleEntry pl = c.add("packetlimiter", "PacketLimiter", "Глобальный предохранитель частоты пакетов (Mio AntiCheat), защищает от кика за спам пакетами.", () -> false,
                () -> ModConfig.packetLimiterEnabled, () -> {
                    ModConfig.packetLimiterEnabled = !ModConfig.packetLimiterEnabled;
                    if (!ModConfig.packetLimiterEnabled) PacketRateLimiter.reset();
                });
        pl.slider("Макс. пак/с", 120, 450, () -> ModConfig.packetLimiterMaxPerSec, v -> ModConfig.packetLimiterMaxPerSec = v,
                v -> "Лимит: " + v + "/с", "Максимальное число исходящих пакетов действий в секунду (рекомендуется 280).");
        c.add("visualrange", "Радар игроков", "VisualRangeNotifier: оповещает в чат и звуком о появлении игроков рядом.", () -> false,
                () -> ModConfig.visualRangeNotifierEnabled, () -> ModConfig.visualRangeNotifierEnabled = !ModConfig.visualRangeNotifierEnabled);
        c.add("friendprotect", "Защита друзей", "Запрещает бить друзей (" + ModConfig.getFriends().size() + " в списке .friend).", () -> false,
                () -> ModConfig.friendProtectEnabled, () -> ModConfig.friendProtectEnabled = !ModConfig.friendProtectEnabled);
        c.add("nohunger", "Нет голода", "Снижает трату сытости на бегу.", () -> false,
                () -> ModConfig.noHungerEnabled, () -> ModConfig.noHungerEnabled = !ModConfig.noHungerEnabled);
        c.add("nocollision", "Нет коллизии", "Отключает выталкивание игроками и мобами.", () -> false,
                () -> ModConfig.noCollisionEnabled, () -> ModConfig.noCollisionEnabled = !ModConfig.noCollisionEnabled);
        ModuleEntry nf = c.add("nofall", "Без ур. падения", "Отменяет урон от падения (Пакетный или обход Grim 2.3.71).", () -> false,
                () -> ModConfig.noFallEnabled, () -> ModConfig.noFallEnabled = !ModConfig.noFallEnabled);
        String[] nfModes = {"Пакетный", "Grim 2.3.71"};
        nf.cycle(() -> "Режим: " + nfModes[ModConfig.clamp(ModConfig.noFallMode, 0, 1)],
                () -> ModConfig.noFallMode = (ModConfig.noFallMode + 1) % 2,
                "Пакетный — подмена onGround; Grim 2.3.71 — StatusOnly + прыжок при приземлении.");
        c.add("noslip", "Нет скольжения", "Убирает скольжение на льду.", () -> false,
                () -> ModConfig.noSlipEnabled, () -> ModConfig.noSlipEnabled = !ModConfig.noSlipEnabled);
        return c;
    }

    private static CategoryCol buildVisualCategory(ConfigScreen screen) {
        CategoryCol c = new CategoryCol("Визуал");

        ModuleEntry guiEntry = c.add("clickgui", "ClickGUI", "Масштаб интерфейса ClickGUI (50%–100%), цвет акцента и раскладка колонок.", () -> false,
                () -> ModConfig.guiScalePercent != 100, () -> {
                    screen.openGuiSettingsModal();
                });
        guiEntry.slider("Масштаб GUI", 50, 100,
                screen::getPendingGuiScale,
                screen::setPendingGuiScale,
                v -> "Масштаб: " + v + "%", "Масштаб интерфейса ClickGUI (50%–100%, шаг 5%). Применяется при отпускании ЛКМ.");
        guiEntry.cycle(() -> "Акцент: " + ModConfig.getGuiAccentName(), ModConfig::cycleGuiAccent,
                "Цветовой акцент ClickGUI и HUD.");

        ModuleEntry cam = c.add("freecam3p", "3-е лицо (своб.)", "Свободная камера в 3-м лице с плавным поворотом тела.", () -> false,
                () -> ModConfig.freeThirdPersonEnabled, () -> {
                    ModConfig.freeThirdPersonEnabled = !ModConfig.freeThirdPersonEnabled;
                    if (!ModConfig.freeThirdPersonEnabled) FreeCameraState.reset();
                });
        cam.slider("Порог угла", 15, 180, () -> ModConfig.freeCamFollowAngle, v -> ModConfig.freeCamFollowAngle = v,
                v -> v >= 180 ? "Поворот: 360° (выкл)" : "Поворот: >" + v + "°", "Угол следования головы/тела за камерой.");

        c.add("skipfrontf5", "Без 2-го F5", "Убирает вид спереди из переключения F5.", () -> false,
                () -> ModConfig.skipFrontThirdPersonEnabled, () -> ModConfig.skipFrontThirdPersonEnabled = !ModConfig.skipFrontThirdPersonEnabled);

        ModuleEntry names = c.add("nametags", "Имена игроков", "Крупные ники игроков на любом расстоянии и сквозь стены.", () -> false,
                () -> ModConfig.playerNamesEnabled, () -> ModConfig.playerNamesEnabled = !ModConfig.playerNamesEnabled);
        names.slider("Масштаб", 50, 200, () -> ModConfig.playerNameScalePercent, v -> ModConfig.playerNameScalePercent = v,
                v -> "Размер: " + v + "%", "Масштаб ников игроков.");
        names.toggle("ХП в никах", () -> ModConfig.playerNamesHealthEnabled, () -> ModConfig.playerNamesHealthEnabled = !ModConfig.playerNamesHealthEnabled,
                "Показывать здоровье и золотые сердца.");
        names.toggle("Дистанция", () -> ModConfig.playerNamesDistEnabled, () -> ModConfig.playerNamesDistEnabled = !ModConfig.playerNamesDistEnabled,
                "Показывать расстояние в блоках.");
        names.toggle("Тотемы [-N]", () -> ModConfig.playerNamesPopsEnabled, () -> ModConfig.playerNamesPopsEnabled = !ModConfig.playerNamesPopsEnabled,
                "Показывать счётчик слитых тотемов игрока в нике.");

        ModuleEntry glow = c.add("playerglow", "Подсветка игр.", "Спектральный контур игроков (друзья — бирюзовые).", () -> false,
                () -> ModConfig.playerGlowEnabled, () -> ModConfig.playerGlowEnabled = !ModConfig.playerGlowEnabled);
        glow.cycle(() -> "Цвет: " + ModConfig.getGlowColorName(), ModConfig::cycleGlowColor, "Цвет спектрального контура.");

        ModuleEntry tr = c.add("tracers", "Трейсеры игр.", "Линии от центра экрана ко всем игрокам сквозь стены.", () -> false,
                () -> ModConfig.playerTracersEnabled, () -> ModConfig.playerTracersEnabled = !ModConfig.playerTracersEnabled);
        tr.cycle(() -> "Линия: " + ModConfig.getTracerColorName(), ModConfig::cycleTracerColor, "Цвет линий трейсеров.");

        ModuleEntry hud = c.add("hud", "Инфо-HUD", "Панель скорости, координат, прочности брони, FPS/пинга и зелий.", () -> false,
                () -> ModConfig.hudEnabled, () -> ModConfig.hudEnabled = !ModConfig.hudEnabled);
        hud.toggle("Скор./Угол", () -> ModConfig.hudSpeedEnabled, () -> ModConfig.hudSpeedEnabled = !ModConfig.hudSpeedEnabled, "Скорость в бл/с и угол камеры.");
        hud.toggle("Координаты", () -> ModConfig.hudCoordsEnabled, () -> ModConfig.hudCoordsEnabled = !ModConfig.hudCoordsEnabled, "XYZ и пересчёт Незер ↔ Обычный мир.");
        hud.toggle("Броня/Элитры", () -> ModConfig.hudArmorEnabled, () -> ModConfig.hudArmorEnabled = !ModConfig.hudArmorEnabled, "Прочность брони и элитр.");
        hud.toggle("FPS/Пинг/TPS", () -> ModConfig.hudFpsPingEnabled, () -> ModConfig.hudFpsPingEnabled = !ModConfig.hudFpsPingEnabled, "Отображение FPS, пинга и реального TPS сервера.");
        hud.toggle("Зелья", () -> ModConfig.hudPotionsEnabled, () -> ModConfig.hudPotionsEnabled = !ModConfig.hudPotionsEnabled, "Активные эффекты с таймерами.");

        ModuleEntry al = c.add("arraylist", "ArrayList", "Список активных модулей в правом верхнем углу в стиле ClickGUI.", () -> false,
                () -> ModConfig.arrayListEnabled, () -> ModConfig.arrayListEnabled = !ModConfig.arrayListEnabled);
        al.toggle("Режимы [tag]", () -> ModConfig.arrayListSuffixes, () -> ModConfig.arrayListSuffixes = !ModConfig.arrayListSuffixes,
                "Показывать активный режим/значение рядом с модулем (Velocity [Mio Grim], SpeedMine [95%]).");
        c.add("fullbright", "Fullbright", "Максимальная яркость в темноте и пещерах (нативная Gamma 15.0 без мерцания и эффектов).", () -> false,
                () -> ModConfig.fullbrightEnabled, () -> ModConfig.fullbrightEnabled = !ModConfig.fullbrightEnabled);

        ModuleEntry zm = c.add("zoom", "Zoom", "Плавное приближение камеры (удобно назначить бинд ПКМ).", () -> false,
                () -> ModConfig.zoomEnabled, () -> ModConfig.zoomEnabled = !ModConfig.zoomEnabled);
        zm.slider("Кратность", 15, 80, () -> ModConfig.zoomFactorTenths, v -> ModConfig.zoomFactorTenths = v,
                v -> String.format("Зум: %.1fx", v / 10.0), "Сила приближения камеры.");
        zm.toggle("Плавн. сенса", () -> ModConfig.zoomSmoothCamera, () -> ModConfig.zoomSmoothCamera = !ModConfig.zoomSmoothCamera,
                "Включать плавную кинематографичную камеру при приближении.");

        ModuleEntry nr = c.add("norender", "NoRender", "Отключает мешающие эффекты экрана (огонь, вода, тряска от урона, тошнота, портал, виньетка).", () -> false,
                () -> ModConfig.noRenderEnabled, () -> ModConfig.noRenderEnabled = !ModConfig.noRenderEnabled);
        nr.toggle("Без огня", () -> ModConfig.noRenderFire, () -> ModConfig.noRenderFire = !ModConfig.noRenderFire, "Убирает оверлей огня и удушья в блоках.");
        nr.toggle("Без воды", () -> ModConfig.noRenderWater, () -> ModConfig.noRenderWater = !ModConfig.noRenderWater, "Убирает подводный оверлей.");
        nr.toggle("Без тряски", () -> ModConfig.noRenderHurtCam, () -> ModConfig.noRenderHurtCam = !ModConfig.noRenderHurtCam, "Убирает тряску камеры при получении урона.");
        nr.toggle("Без тошноты", () -> ModConfig.noRenderNausea, () -> ModConfig.noRenderNausea = !ModConfig.noRenderNausea, "Убирает искажение экрана от тошноты.");
        nr.toggle("Без портала", () -> ModConfig.noRenderPortal, () -> ModConfig.noRenderPortal = !ModConfig.noRenderPortal, "Убирает фиолетовый оверлей портала Незера.");
        nr.toggle("Без виньетки", () -> ModConfig.noRenderVignette, () -> ModConfig.noRenderVignette = !ModConfig.noRenderVignette, "Убирает затемнение по краям экрана.");
        nr.toggle("Без тыквы/трубы", () -> ModConfig.noRenderPumpkin, () -> ModConfig.noRenderPumpkin = !ModConfig.noRenderPumpkin, "Убирает оверлей резной тыквы и рамку подзорной трубы.");
        nr.toggle("Без тотема", () -> ModConfig.noRenderTotem, () -> ModConfig.noRenderTotem = !ModConfig.noRenderTotem, "Убирает анимацию срабатывания тотема на весь экран.");
        nr.toggle("Без слепоты", () -> ModConfig.noRenderBlindness, () -> ModConfig.noRenderBlindness = !ModConfig.noRenderBlindness, "Убирает туман Слепоты/Тьмы и пульсацию экрана (Blindness / Darkness).");

        ModuleEntry bt = c.add("bettertooltips", "BetterTooltips", "Предпросмотр шалкеров, сундуков, Эндер-сундука (сетка 9×3), книг, пчёл, еды, рагу, карт и прочности (как в Meteor).", () -> false,
                () -> ModConfig.betterTooltipsEnabled, () -> ModConfig.betterTooltipsEnabled = !ModConfig.betterTooltipsEnabled);
        bt.toggle("Контейнеры", () -> ModConfig.tooltipsContainers, () -> ModConfig.tooltipsContainers = !ModConfig.tooltipsContainers,
                "Визуальная сетка 9×3 с точными слотами для шалкеров, сундуков, бочек и раздатчиков.");
        bt.toggle("Мешки (Bundle)", () -> ModConfig.tooltipsBundles, () -> ModConfig.tooltipsBundles = !ModConfig.tooltipsBundles,
                "Визуальный предпросмотр содержимого мешков (Bundle).");
        bt.toggle("Эндер-сундук", () -> ModConfig.tooltipsEnderChest, () -> ModConfig.tooltipsEnderChest = !ModConfig.tooltipsEnderChest,
                "Показывать кэшированное содержимое Эндер-сундука при наведении.");
        bt.toggle("Доп. инфо", () -> ModConfig.tooltipsExtraInfo, () -> ModConfig.tooltipsExtraInfo = !ModConfig.tooltipsExtraInfo,
                "Прочность %, сытость еды, эффекты рагу, 1-я страница книг, пчёлы и ID карт.");
        return c;
    }

    private static CategoryCol buildOtherCategory(ConfigScreen screen) {
        CategoryCol c = new CategoryCol("Прочее");

        ModuleEntry sm = c.add("speedmine", "SpeedMine", "Пакетный майнер (Open-Zio + Meteor 26.3): PacketMine, Grim, DoubleBreak, Instant Rebreak и Silent AutoSwap (.sm).", () -> false,
                () -> ModConfig.speedMineEnabled, () -> {
                    ModConfig.speedMineEnabled = !ModConfig.speedMineEnabled;
                    if (!ModConfig.speedMineEnabled) SpeedMine.reset();
                });
        String[] smModes = {"Пакетный (Mio)", "Долом (Клас.)"};
        sm.cycle(() -> "Режим: " + smModes[ModConfig.clamp(ModConfig.speedMineMode, 0, 1)],
                () -> { ModConfig.speedMineMode = (ModConfig.speedMineMode + 1) % 2; SpeedMine.reset(); },
                "Пакетный — полноценный PacketMine без удержания ЛКМ; Долом — классический режим.");
        sm.slider("Порог %", 70, 100, () -> ModConfig.speedMinePercent, v -> ModConfig.speedMinePercent = v,
                v -> "Порог: " + v + "%", "Процент прогресса для завершения добычи (рекомендуется 95–100% под GrimAC).");
        sm.slider("Дистанция", 30, 60, () -> ModConfig.speedMineRangeTenths, v -> ModConfig.speedMineRangeTenths = v,
                v -> String.format("Дист.: %.1f бл.", v / 10.0), "Максимальная дистанция пакетного копания.");
        sm.toggle("Grim режим", () -> ModConfig.speedMineGrim, () -> ModConfig.speedMineGrim = !ModConfig.speedMineGrim,
                "Чистая GrimAC-последовательность пакетов STOP/START/STOP/ABORT.");
        sm.toggle("DoubleBreak", () -> ModConfig.speedMineDoubleBreak, () -> ModConfig.speedMineDoubleBreak = !ModConfig.speedMineDoubleBreak,
                "Параллельное копание 2 блоков одновременно (Mio ExtraBreak).");
        sm.toggle("InstantRebreak", () -> ModConfig.speedMineInstantRebreak, () -> ModConfig.speedMineInstantRebreak = !ModConfig.speedMineInstantRebreak,
                "Мгновенный перекоп блока, если враг поставил новый на ту же точку.");
        sm.toggle("AutoSwap", () -> ModConfig.speedMineAutoSwap, () -> ModConfig.speedMineAutoSwap = !ModConfig.speedMineAutoSwap,
                "Скрытый свап на лучшую кирку в момент завершения копания.");
        sm.toggle("Повороты", () -> ModConfig.speedMineRotate, () -> ModConfig.speedMineRotate = !ModConfig.speedMineRotate,
                "Серверные повороты на копаемый блок через RotationManager.");
        sm.toggle("TPS-синк", () -> ModConfig.speedMineTpsSync, () -> ModConfig.speedMineTpsSync = !ModConfig.speedMineTpsSync,
                "Учитывать реальный TPS сервера при подсчёте прогресса.");
        sm.toggle("Multitask", () -> ModConfig.speedMineMultitask, () -> ModConfig.speedMineMultitask = !ModConfig.speedMineMultitask,
                "Завершать копание, даже если вы едите или используете предмет.");

        ModuleEntry am = c.add("automine", "AutoMine", "Автовыбор целей для SpeedMine: Auto-City врага, Burrow, Anti-Crawl, AvoidSelf и AntiRegear (.am).", () -> false,
                () -> ModConfig.autoMineEnabled, AutoMine::toggle);
        am.slider("Дистанция", 30, 60, () -> ModConfig.autoMineRangeTenths, v -> ModConfig.autoMineRangeTenths = v,
                v -> String.format("Дист.: %.1f бл.", v / 10.0), "Дальность поиска блоков врага.");
        am.toggle("Anti-Crawl", () -> ModConfig.autoMineAntiCrawl, () -> ModConfig.autoMineAntiCrawl = !ModConfig.autoMineAntiCrawl,
                "Автоматически выкапывать блок над головой, если вас загнали в ползание.");
        am.toggle("AvoidSelf", () -> ModConfig.autoMineAvoidSelf, () -> ModConfig.autoMineAvoidSelf = !ModConfig.autoMineAvoidSelf,
                "Не копать блоки собственного surround.");
        am.toggle("AntiRegear", () -> ModConfig.autoMineAntiRegear, () -> ModConfig.autoMineAntiRegear = !ModConfig.autoMineAntiRegear,
                "Ломать вражеские шалкеры поблизости.");

        ModuleEntry gbf = c.add("ghostblockfixer", "GhostBlockFixer", "Автоматически убирает фантомные блоки после SpeedMine и рассинхронов GrimAC.", () -> false,
                () -> ModConfig.ghostBlockFixerEnabled, () -> { ModConfig.ghostBlockFixerEnabled = !ModConfig.ghostBlockFixerEnabled; if (!ModConfig.ghostBlockFixerEnabled) GhostBlockFixer.reset(); });
        gbf.slider("Задержка мс", 20, 250, () -> ModConfig.ghostFixDelayMs, v -> ModConfig.ghostFixDelayMs = v,
                v -> "Пауза: " + v + " мс", "Интервал отправки ABORT_DESTROY_BLOCK.");

        ModuleEntry xp = c.add("autoxp", "AutoXP", "Быстрая починка брони пузырьками опыта под ноги (.xp) с автовыключением на 100%.", () -> false,
                () -> ModConfig.autoXpEnabled, AutoXP::toggle);
        xp.slider("Бутылок/тик", 1, 4, () -> ModConfig.autoXpBottlesPerTick, v -> ModConfig.autoXpBottlesPerTick = v,
                v -> "Шт./тик: " + v, "Сколько пузырьков опыта бросать за тик.");
        xp.slider("Задержка", 0, 5, () -> ModConfig.autoXpDelayTicks, v -> ModConfig.autoXpDelayTicks = v,
                v -> "Пауза: " + v + "т", "Пауза в тиках между бросками.");
        xp.toggle("Выкл на 100%", () -> ModConfig.autoXpDurabilityCheck, () -> ModConfig.autoXpDurabilityCheck = !ModConfig.autoXpDurabilityCheck,
                "Автоматически выключаться, когда вся броня с Починкой цела.");
        xp.toggle("Поворот вниз", () -> ModConfig.autoXpRotate, () -> ModConfig.autoXpRotate = !ModConfig.autoXpRotate,
                "Скрытно смотреть вниз (90°) через RotationManager.");
        xp.toggle("Multitask", () -> ModConfig.autoXpMultitask, () -> ModConfig.autoXpMultitask = !ModConfig.autoXpMultitask,
                "Разрешить бросать опыт во время использования предмета.");
        xp.toggle("Взмах", () -> ModConfig.autoXpSwing, () -> ModConfig.autoXpSwing = !ModConfig.autoXpSwing,
                "Отправлять анимацию взмаха рукой.");

        ModuleEntry rep = c.add("replenish", "Replenish", "Автопополнение хотбара из инвентаря при расходе стака ниже порога %.", () -> false,
                () -> ModConfig.replenishEnabled, () -> {
                    ModConfig.replenishEnabled = !ModConfig.replenishEnabled;
                    if (!ModConfig.replenishEnabled) Replenish.reset();
                });
        rep.slider("Порог %", 5, 80, () -> ModConfig.replenishPercent, v -> ModConfig.replenishPercent = v,
                v -> "Порог: <=" + v + "%", "Процент остатка стака для пополнения.");
        rep.slider("Задержка", 1, 10, () -> ModConfig.replenishDelayTicks, v -> ModConfig.replenishDelayTicks = v,
                v -> "Пауза: " + v + "т", "Пауза в тиках между пополнениями.");
        rep.toggle("AllowResistant", () -> ModConfig.replenishAllowResistant, () -> ModConfig.replenishAllowResistant = !ModConfig.replenishAllowResistant,
                "Заменять обсидиан плачущим обсидианом или энд-сундуками, если он кончился.");

        ModuleEntry at = c.add("autotool", "AutoTool", "Мгновенно выбирает лучший инструмент в хотбаре под ломаемый блок (и меч для паутины).", () -> false,
                () -> ModConfig.autoToolEnabled, () -> {
                    ModConfig.autoToolEnabled = !ModConfig.autoToolEnabled;
                    if (!ModConfig.autoToolEnabled) ToolHelper.reset();
                });
        at.toggle("Возврат слота", () -> ModConfig.autoToolSwitchBack, () -> ModConfig.autoToolSwitchBack = !ModConfig.autoToolSwitchBack,
                "Возвращать предыдущий слот после окончания копания.");

        ModuleEntry ts = c.add("toolsaver", "ToolSaver", "Защищает дорогие инструменты и оружие от поломки в ноль, уводя слот.", () -> false,
                () -> ModConfig.toolSaverEnabled, () -> ModConfig.toolSaverEnabled = !ModConfig.toolSaverEnabled);
        ts.slider("Порог %", 1, 30, () -> ModConfig.toolSaverPercent, v -> ModConfig.toolSaverPercent = v,
                v -> "Защита: <=" + v + "%", "Минимальный остаток прочности, при котором срабатывает защита.");

        ModuleEntry res = c.add("invresync", "InvResync", "Периодическая пересинхронизация слотов инвентаря с сервером (Lambda / .resync).", () -> false,
                () -> ModConfig.invResyncEnabled, () -> ModConfig.invResyncEnabled = !ModConfig.invResyncEnabled);
        res.slider("Интервал", 40, 600, () -> ModConfig.invResyncDelayTicks, v -> ModConfig.invResyncDelayTicks = v,
                v -> "Каждые " + (v / 20) + "с", "Период автоматического ресинка инвентаря.");

        c.add("clutch", "Clutch (MLG)", "Авто-MLG при падении: ставит воду (и подбирает обратно), паутину, рыхлый снег или сено.", () -> false,
                () -> ModConfig.clutchEnabled, () -> ModConfig.clutchEnabled = !ModConfig.clutchEnabled);
        c.add("choruscontrol", "ChorusControl", "Удерживает телепорт плода хоруса до нажатия Shift.", () -> false,
                () -> ModConfig.chorusControlEnabled, () -> {
                    ModConfig.chorusControlEnabled = !ModConfig.chorusControlEnabled;
                    if (!ModConfig.chorusControlEnabled) UtilityModules.releaseChorus(true);
                });
        ModuleEntry av = c.add("avoid", "Avoid", "Не даёт зайти в огонь, костры, магму, кактусы, ягоды, розы визера и падать в пустоту.", () -> false,
                () -> ModConfig.avoidEnabled, () -> ModConfig.avoidEnabled = !ModConfig.avoidEnabled);
        av.toggle("Без пустоты", () -> ModConfig.avoidVoid, () -> ModConfig.avoidVoid = !ModConfig.avoidVoid,
                "Останавливаться на краю, если под ногами пустота до самого низа мира.");
        c.add("antilevitation", "AntiLevitation", "Отменяет эффект левитации от шалкеров.", () -> false,
                () -> ModConfig.antiLevitationEnabled, () -> ModConfig.antiLevitationEnabled = !ModConfig.antiLevitationEnabled);
        c.add("nopacketkick", "NoPacketKick", "Защита от вылета с сервера при битых или некорректных пакетах.", () -> false,
                () -> ModConfig.noPacketKickEnabled, () -> ModConfig.noPacketKickEnabled = !ModConfig.noPacketKickEnabled);

        ModuleEntry ar = c.add("autoreconnect", "AutoReconnect", "Автоматически переподключается к последнему серверу после дисконнекта.", () -> false,
                () -> ModConfig.autoReconnectEnabled, () -> ModConfig.autoReconnectEnabled = !ModConfig.autoReconnectEnabled);
        ar.slider("Задержка с", 2, 60, () -> ModConfig.autoReconnectDelaySec, v -> ModConfig.autoReconnectDelaySec = v,
                v -> "Через " + v + "с", "Пауза перед переподключением.");

        c.add("autorespawn", "AutoRespawn", "Мгновенно нажимает «Возродиться» на экране смерти.", () -> false,
                () -> ModConfig.autoRespawnEnabled, () -> ModConfig.autoRespawnEnabled = !ModConfig.autoRespawnEnabled);
        c.add("antiafk", "AntiAFK", "Защита от кика за АФК (периодический прыжок и взмах).", () -> false,
                () -> ModConfig.antiAfkEnabled, () -> ModConfig.antiAfkEnabled = !ModConfig.antiAfkEnabled);
        c.add("autowalk", "AutoWalk", "Автоматическая ходьба вперёд без удержания W.", () -> false,
                () -> ModConfig.autoWalkEnabled, () -> ModConfig.autoWalkEnabled = !ModConfig.autoWalkEnabled);

        ModuleEntry ls = c.add("lockslots", "LockSlots", "Запрещает выбрасывать предметы клавишей Q из выбранных слотов хотбара (.lock <1-9>).", () -> false,
                () -> ModConfig.lockSlotsEnabled, () -> ModConfig.lockSlotsEnabled = !ModConfig.lockSlotsEnabled);
        for (int sIdx = 0; sIdx < 9; sIdx++) {
            final int slot = sIdx;
            ls.toggle("Слот " + (slot + 1),
                    () -> (ModConfig.lockedSlotsMask & (1 << slot)) != 0,
                    () -> UtilityModules.toggleSlotLock(slot),
                    "Заблокировать слот хотбара #" + (slot + 1) + " от выброса (Q).");
        }

        c.add("fastplace", "FastPlace", "Убирает задержку при удержании ПКМ.", () -> false,
                () -> ModConfig.fastPlaceEnabled, () -> ModConfig.fastPlaceEnabled = !ModConfig.fastPlaceEnabled);
        c.add("nobreakdelay", "NoBreakDelay", "Убирает ванильную паузу между ломанием соседних блоков.", () -> false,
                () -> ModConfig.noBreakDelayEnabled, () -> ModConfig.noBreakDelayEnabled = !ModConfig.noBreakDelayEnabled);

        ModuleEntry mce = c.add("middleclick", "Средн. клик", "Мгновенное действие по нажатию колёсика мыши (ракета/жемчуг/тотем/фаза).", () -> false,
                () -> ModConfig.middleClickExtraEnabled, () -> ModConfig.middleClickExtraEnabled = !ModConfig.middleClickExtraEnabled);
        mce.cycle(() -> "МКМ: " + ModConfig.getMiddleClickModeName(), ModConfig::cycleMiddleClickMode, "Действие на среднюю кнопку мыши.");

        c.add("xcarry", "XCarry (4 слота)", "Сохраняет предметы в сетке крафта 2×2 после закрытия инвентаря.", () -> false,
                () -> ModConfig.xCarryEnabled, () -> ModConfig.xCarryEnabled = !ModConfig.xCarryEnabled);
        c.add("bedrockbreaker", "Ломатель бедрока", "Запускает ломание бедрока под прицелом (или назначьте бинд ПКМ / команда .bb).", () -> false,
                BedrockBreaker::isActive, () -> {
                    var lp = Minecraft.getInstance().player;
                    if (lp == null) return;
                    if (BedrockBreaker.isActive()) {
                        BedrockBreaker.reset();
                        ChatCommands.sendChat("§b[VVVariousTweaks] §7Ломатель бедрока остановлен.");
                    } else {
                        screen.closeGuiScreen();
                        BedrockBreaker.tryStart(lp);
                    }
                });
        c.add("pearlphase", "Авто-фаза", "Мгновенная фаза сквозь стену эндер-жемчугом (удобно на бинд ПКМ или .phase).", () -> false,
                () -> false, () -> {
                    var lp = Minecraft.getInstance().player;
                    if (lp == null) return;
                    screen.closeGuiScreen();
                    if (!MovementFeatures.performPearlPhase(lp)) {
                        ChatCommands.sendChat("§b[VVVariousTweaks] §cНет эндер-жемчуга в инвентаре.");
                    }
                });
        c.add("globalevents", "Радар событий", "Координаты Визера, Дракона, портала в Энд и молний в чат.", () -> false,
                () -> ModConfig.globalEventsEnabled, () -> ModConfig.globalEventsEnabled = !ModConfig.globalEventsEnabled);
        c.add("portalgui", "GUI в портале", "Открытие инвентаря и чата внутри портала Незера.", () -> false,
                () -> ModConfig.portalGuiEnabled, () -> ModConfig.portalGuiEnabled = !ModConfig.portalGuiEnabled);
        c.add("horsejump", "Прыжок лошади", "Всегда заряжает прыжок лошади на 100%.", () -> false,
                () -> ModConfig.maxHorseJumpEnabled, () -> ModConfig.maxHorseJumpEnabled = !ModConfig.maxHorseJumpEnabled);

        ModuleEntry es = c.add("entityspeed", "Скор. транспорта", "Ускорение лодок, лошадей и страйдеров.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.entitySpeedEnabled, () -> ModConfig.entitySpeedEnabled = !ModConfig.entitySpeedEnabled);
        es.slider("Множитель", 100, 400, () -> ModConfig.entitySpeedPercent, v -> ModConfig.entitySpeedPercent = v,
                v -> String.format("Трансп.: %.1fx", v / 100.0), "Скорость транспорта.");

        c.add("entitystep", "Шаг транспорта", "Плавный заезд лодок и лошадей на 1 блок.", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.entityStepEnabled, () -> ModConfig.entityStepEnabled = !ModConfig.entityStepEnabled);
        c.add("boatfly", "Полёт на лодке", "Свободный полёт на лодке (Пробел / Shift).", ModuleCatalog::isRiskyBlocked,
                () -> ModConfig.boatFlyEnabled, () -> ModConfig.boatFlyEnabled = !ModConfig.boatFlyEnabled);

        ModuleEntry spf = c.add("striderfly", "Strider/Pig Fly", "GrimAC 2.3.75 стабильный обход на Страйдере/Свинье (удочка в руке): прогрев при посадке, Hover + ребейз ±0.43 + безопасный спуск (.sf).",
                () -> false, () -> ModConfig.striderPigFlyEnabled, StriderPigFly::toggle);
        spf.slider("Шаг X/Z", 15, 43, () -> ModConfig.striderFlyStepHundredths, v -> ModConfig.striderFlyStepHundredths = v,
                v -> String.format("Шаг: %.2f бл.", v / 100.0), "Чистый шаг ребейза за цикл (0.42 — 0 флагов GrimAC).");
        spf.slider("Пауза (Dummy)", 1, 5, () -> ModConfig.striderFlyDummyTicks, v -> ModConfig.striderFlyDummyTicks = v,
                v -> "Dummy: " + v + "т", "2т — стабильный цикл в такт с 3-тиковым трекером сервера 26.3.");
        spf.toggle("Набор высоты", () -> ModConfig.striderFlyClimb, () -> ModConfig.striderFlyClimb = !ModConfig.striderFlyClimb,
                "Разгон вверх по пробелу при стартовом импульсе (слизь / вода / лава).");
        spf.toggle("Спуск взглядом", () -> ModConfig.striderFlyPitchDescend, () -> ModConfig.striderFlyPitchDescend = !ModConfig.striderFlyPitchDescend,
                "Бесфлаговый спуск -0.06 за цикл при взгляде вниз (>35°) на W — без нажатия Shift.");
        spf.toggle("Анти-кик", () -> ModConfig.striderFlyAntiKick, () -> ModConfig.striderFlyAntiKick = !ModConfig.striderFlyAntiKick,
                "Микроспуск -0.04 каждые 35 тиков в воздухе (не опускает ниже поверхности воды).");
        return c;
    }

    // =========================================================================
    // Модели категорий, модулей и настроек
    // =========================================================================

    enum SettingKind { TOGGLE, CYCLE, SLIDER }

    static final class CategoryCol {
        final String title;
        final List<ModuleEntry> modules = new ArrayList<>();
        int scroll = 0;

        CategoryCol(String title) {
            this.title = title;
        }

        ModuleEntry add(String id, String name, String desc, BooleanSupplier blocked, BooleanSupplier getter, Runnable toggle) {
            ModuleEntry e = new ModuleEntry(id, name, desc, blocked, getter, toggle);
            modules.add(e);
            return e;
        }
    }

    static final class ModuleEntry {
        final String id;
        final String name;
        final String desc;
        final BooleanSupplier blocked;
        final BooleanSupplier getter;
        final Runnable toggleAction;
        final List<SettingEntry> settings = new ArrayList<>();

        ModuleEntry(String id, String name, String desc, BooleanSupplier blocked, BooleanSupplier getter, Runnable toggleAction) {
            this.id = id;
            this.name = name;
            this.desc = desc;
            this.blocked = blocked;
            this.getter = getter;
            this.toggleAction = toggleAction;
        }

        boolean isBlocked() { return blocked.getAsBoolean(); }
        boolean isEnabled() { return getter.getAsBoolean(); }
        void toggle() { toggleAction.run(); }

        void toggle(String label, BooleanSupplier get, Runnable act, String desc) {
            settings.add(SettingEntry.ofToggle(label, get, act, desc));
        }

        void cycle(Supplier<String> text, Runnable act, String desc) {
            settings.add(SettingEntry.ofCycle(text, act, desc));
        }

        void slider(String label, int min, int max, IntSupplier get, IntConsumer set, IntFunction<String> fmt, String desc) {
            settings.add(SettingEntry.ofSlider(label, min, max, null, get, set, fmt, desc));
        }

        void sliderDynamic(String label, int min, IntSupplier maxSup, IntSupplier get, IntConsumer set, IntFunction<String> fmt, String desc) {
            settings.add(SettingEntry.ofSlider(label, min, 100, maxSup, get, set, fmt, desc));
        }
    }

    static final class SettingEntry {
        final SettingKind kind;
        final String label;
        final String desc;
        BooleanSupplier boolGetter;
        Runnable action;
        Supplier<String> cycleText;
        int min;
        int max;
        IntSupplier maxSupplier;
        IntSupplier intGetter;
        IntConsumer intSetter;
        IntFunction<String> formatter;

        private SettingEntry(SettingKind kind, String label, String desc) {
            this.kind = kind;
            this.label = label;
            this.desc = desc;
        }

        boolean isBlocked() { return false; }

        static SettingEntry ofToggle(String label, BooleanSupplier get, Runnable act, String desc) {
            SettingEntry s = new SettingEntry(SettingKind.TOGGLE, label, desc);
            s.boolGetter = get;
            s.action = act;
            return s;
        }

        static SettingEntry ofCycle(Supplier<String> text, Runnable act, String desc) {
            SettingEntry s = new SettingEntry(SettingKind.CYCLE, "", desc);
            s.cycleText = text;
            s.action = act;
            return s;
        }

        static SettingEntry ofSlider(
                String label, int min, int max, IntSupplier maxSup,
                IntSupplier get, IntConsumer set, IntFunction<String> fmt, String desc
        ) {
            SettingEntry s = new SettingEntry(SettingKind.SLIDER, label, desc);
            s.min = min;
            s.max = max;
            s.maxSupplier = maxSup;
            s.intGetter = get;
            s.intSetter = set;
            s.formatter = fmt;
            return s;
        }
    }
}
