package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;

public class ConfigScreen extends Screen {
    private static final String[] TAB_NAMES = {"Элитры", "Движ.", "Вода", "Защита", "Бой", "Аура", "Визуал", "Прочее"};
    private static int currentTab = 0;

    private final Screen parent;

    public ConfigScreen(Screen parent) {
        super(Component.literal("VVVariousTweaks"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int totalW = 316;
        int leftX = cx - totalW / 2;
        int colW = 156;
        int rightX = leftX + colW + 4;

        int tabW = 38;
        int tabStartX = cx - (tabW * TAB_NAMES.length + 2 * (TAB_NAMES.length - 1)) / 2;
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int tabIdx = i;
            Button tabBtn = Button.builder(Component.literal(TAB_NAMES[i]), b -> {
                currentTab = tabIdx;
                this.rebuildWidgets();
            }).bounds(tabStartX + i * (tabW + 2), 10, tabW, 20).build();
            tabBtn.active = (i != currentTab);
            this.addRenderableWidget(tabBtn);
        }

        int y = 34;
        switch (currentTab) {
            case 0 -> buildElytraTab(leftX, rightX, colW, totalW, y);
            case 1 -> buildMovementTab(leftX, rightX, colW, totalW, y);
            case 2 -> buildFluidTab(leftX, rightX, colW, totalW, y);
            case 3 -> buildDefenseTab(leftX, rightX, colW, totalW, y);
            case 4 -> buildCombatTab(leftX, rightX, colW, totalW, y);
            case 5 -> buildAuraTab(leftX, rightX, colW, totalW, y);
            case 6 -> buildVisualTab(leftX, rightX, colW, totalW, y);
            case 7 -> buildOtherTab(leftX, rightX, colW, totalW, y);
            default -> buildElytraTab(leftX, rightX, colW, totalW, y);
        }

        int bottomY = this.height - 24;
        Button safeBtn = Button.builder(
                Component.literal("Без MW: " + (ModConfig.antiMovedWronglyEnabled ? "§aВКЛ" : "§7ВЫКЛ")),
                b -> {
                    ModConfig.antiMovedWronglyEnabled = !ModConfig.antiMovedWronglyEnabled;
                    if (ModConfig.antiMovedWronglyEnabled) {
                        if (BlinkState.active) BlinkState.flush(Minecraft.getInstance().player);
                        AirFreezeState.disable();
                        BedrockBreaker.reset();
                        ModConfig.enforceAntiMovedWrongly();
                        LavaSpoofState.reset();
                    }
                    ModConfig.save();
                    this.rebuildWidgets();
                }
        ).bounds(leftX, bottomY, 116, 20).build();
        safeBtn.setTooltip(Tooltip.create(Component.literal(
                "Отключает и блокирует функции, которые могут писать «moved wrongly» в консоль сервера, и ограничивает скорость ракет до 33 бл/с."
        )));
        this.addRenderableWidget(safeBtn);

        Button grimBtn = Button.builder(
                Component.literal("GrimAC: " + (ModConfig.grimAcModeEnabled ? "§aВКЛ" : "§7ВЫКЛ")),
                b -> {
                    ModConfig.grimAcModeEnabled = !ModConfig.grimAcModeEnabled;
                    if (ModConfig.grimAcModeEnabled) {
                        if (BlinkState.active) BlinkState.flush(Minecraft.getInstance().player);
                        AirFreezeState.disable();
                        BedrockBreaker.reset();
                        ModConfig.enforceGrimAc();
                        LavaSpoofState.reset();
                    }
                    ModConfig.save();
                    this.rebuildWidgets();
                }
        ).bounds(leftX + 120, bottomY, 112, 20).build();
        grimBtn.setTooltip(Tooltip.create(Component.literal(
                "Режим обхода GrimAC: отключает несовместимые с симуляцией функции, переводит SafeWalk на легитный Shift, Super Knockback на W-tap и защищает Gui Move."
        )));
        this.addRenderableWidget(grimBtn);

        this.addRenderableWidget(
                Button.builder(CommonComponents.GUI_DONE, b -> this.onClose())
                        .bounds(leftX + 236, bottomY, 80, 20)
                        .build()
        );
    }

    private void buildElytraTab(int leftX, int rightX, int colW, int totalW, int y) {
        addToggle(leftX, y, colW, "Взлёт в лаве",
                "Раскрытие элитр в глубине лавы через пакетный VClip и поиск воздуха (обход MC-305535).",
                true, () -> ModConfig.lavaSpoofEnabled, () -> ModConfig.lavaSpoofEnabled = !ModConfig.lavaSpoofEnabled);

        addToggle(rightX, y, colW, "С воды/лавы",
                "Нажмите ПКМ фейерверком в воде или лаве — персонаж сам вынырнет, раскроет элитры и запустит ракету.",
                true, () -> ModConfig.surfaceTakeoffEnabled, () -> ModConfig.surfaceTakeoffEnabled = !ModConfig.surfaceTakeoffEnabled);

        Button holdBtn = Button.builder(
                Component.literal("Задержка: " + ModConfig.holdTicks + " тик(а)"),
                b -> {
                    ModConfig.cycleHoldTicks();
                    b.setMessage(Component.literal("Задержка: " + ModConfig.holdTicks + " тик(а)"));
                    ModConfig.save();
                }
        ).bounds(leftX, y + 21, colW, 20).build();
        holdBtn.active = !isRiskyBlocked();
        holdBtn.setTooltip(buildTooltip(
                "Время удержания позиции в воздухе при подмене пакетов. Увеличьте до 4–5 при высоком пинге.",
                isRiskyBlocked()
        ));
        this.addRenderableWidget(holdBtn);

        addToggle(rightX, y + 21, colW, "С земли (2xПрыж)",
                "Нажмите пробел 2 раза подряд на земле — взлёт с места и автозапуск фейерверка из руки.",
                true, () -> ModConfig.groundTakeoffEnabled, () -> ModConfig.groundTakeoffEnabled = !ModConfig.groundTakeoffEnabled);

        addToggle(leftX, y + 42, colW, "Автораскрытие",
                "Раскрывает элитры в последний безопасный момент перед землёй (при необходимости само меняет нагрудник на элитры).",
                false, () -> ModConfig.autoDeployEnabled, () -> ModConfig.autoDeployEnabled = !ModConfig.autoDeployEnabled);

        addToggle(rightX, y + 42, colW, "Тормоз (Shift)",
                "При зажатии Shift в полёте плавно тормозит до зависания (работает даже во время фейерверка).",
                true, () -> ModConfig.airBrakeEnabled, () -> ModConfig.airBrakeEnabled = !ModConfig.airBrakeEnabled);

        IntSlider ctrlSlider = new IntSlider(
                rightX, y + 63, colW, 20, 10, 60,
                () -> ModConfig.elytraControlSpeedBps,
                v -> ModConfig.elytraControlSpeedBps = v,
                v -> "Полёт: " + v + " бл/с",
                "Скорость свободного полёта в режиме «Контроль полёта» (10–60 бл/с).",
                isRiskyBlocked()
        );
        ctrlSlider.active = ModConfig.elytraControlEnabled && !isRiskyBlocked();
        addToggleWithChild(leftX, y + 63, colW, "Контроль полёта",
                "Свободный полёт на элитрах (WASD + Пробел/Shift) без падения и без траты фейерверков.",
                true, () -> ModConfig.elytraControlEnabled, () -> ModConfig.elytraControlEnabled = !ModConfig.elytraControlEnabled, ctrlSlider);
        this.addRenderableWidget(ctrlSlider);

        addToggle(leftX, y + 84, colW, "Элитры-прыжки",
                "Зажмите пробел для быстрого разгона под скрытым оптимальным углом (камера вверх/вниз свободна, влево/вправо меняет курс).",
                false, () -> ModConfig.elytraBounceEnabled, () -> ModConfig.elytraBounceEnabled = !ModConfig.elytraBounceEnabled);

        addToggle(rightX, y + 84, colW, "Авто-ракета",
                "Сам запускает фейерверк из руки во время полёта, когда скорость падает ниже порога.",
                false, () -> ModConfig.autoBoostEnabled, () -> ModConfig.autoBoostEnabled = !ModConfig.autoBoostEnabled);

        addToggle(leftX, y + 105, colW, "Анти-удар стен",
                "Гасит скорость в последний момент перед столкновением со стеной, спасая от урона.",
                false, () -> ModConfig.noKineticDamageEnabled, () -> ModConfig.noKineticDamageEnabled = !ModConfig.noKineticDamageEnabled);

        addToggle(rightX, y + 105, colW, "Авто-броня",
                "Надевает элитры при повторном прыжке в воздухе и возвращает нагрудник после приземления.",
                false, () -> ModConfig.autoElytraSwapEnabled, () -> ModConfig.autoElytraSwapEnabled = !ModConfig.autoElytraSwapEnabled);

        IntSlider pitchSlider = new IntSlider(
                rightX, y + 126, colW, 20, -45, 45,
                () -> ModConfig.pitchLockAngle,
                v -> ModConfig.pitchLockAngle = v,
                v -> "Угол: " + v + "°",
                "Фиксированный угол наклона камеры в полёте (-45° вверх .. +45° вниз).",
                false
        );
        pitchSlider.active = ModConfig.pitchLockEnabled;
        addToggleWithChild(leftX, y + 126, colW, "Фикс угла",
                "Блокирует вертикальный угол камеры на заданном значении для ровных дальних перелётов.",
                false, () -> ModConfig.pitchLockEnabled, () -> ModConfig.pitchLockEnabled = !ModConfig.pitchLockEnabled, pitchSlider);
        this.addRenderableWidget(pitchSlider);

        addToggle(leftX, y + 147, colW, "Элитры-угол (Pitch40)",
                "Автоматически меняет угол (+38° / -42°) для бесконечного полёта без фейерверков. Зажмите Shift, чтобы снизиться.",
                false, () -> ModConfig.elytraPitchEnabled, () -> ModConfig.elytraPitchEnabled = !ModConfig.elytraPitchEnabled);

        addToggle(rightX, y + 147, colW, "ElytraRecast (Grim)",
                "Grim-совместимое авто-перераскрытие элитр при удержании пробела (без спуфа координат).",
                false, () -> ModConfig.elytraRecastEnabled, () -> ModConfig.elytraRecastEnabled = !ModConfig.elytraRecastEnabled);

        int toggleW = 114;
        FireworkSpeedSlider fwSlider = new FireworkSpeedSlider(leftX + toggleW + 4, y + 168, totalW - toggleW - 4, 20);
        fwSlider.active = ModConfig.uncapFireworkSpeed && !ModConfig.grimAcModeEnabled;
        addToggleWithChild(leftX, y + 168, toggleW, "Ракеты",
                "Своя скорость фейерверков: ускорение выше 33 бл/с или замедление (5–32 бл/с) для удобной стройки.",
                false, () -> ModConfig.uncapFireworkSpeed, () -> ModConfig.uncapFireworkSpeed = !ModConfig.uncapFireworkSpeed, fwSlider);
        this.addRenderableWidget(fwSlider);
    }

    private void buildMovementTab(int leftX, int rightX, int colW, int totalW, int y) {
        addToggle(leftX, y, colW, "Всегда спринт",
                "Автоматически включает бег при движении вперёд без двойного W и Ctrl.",
                false, () -> ModConfig.alwaysSprintEnabled, () -> ModConfig.alwaysSprintEnabled = !ModConfig.alwaysSprintEnabled);

        addToggle(rightX, y, colW, "Прыжок без кд",
                "Убирает ванильную паузу между прыжками при удержании пробела (NoJumpDelay).",
                false, () -> ModConfig.noJumpDelayEnabled, () -> ModConfig.noJumpDelayEnabled = !ModConfig.noJumpDelayEnabled);

        addToggle(leftX, y + 22, colW, "SafeWalk",
                "Не даёт сорваться с края блока. В режиме GrimAC автоматически зажимает настоящий Shift на краю.",
                false, () -> ModConfig.safeWalkEnabled, () -> ModConfig.safeWalkEnabled = !ModConfig.safeWalkEnabled);

        addToggle(rightX, y + 22, colW, "Быстр. присед",
                "Позволяет двигаться на Shift со скоростью обычной ходьбы.",
                true, () -> ModConfig.fastSneakEnabled, () -> ModConfig.fastSneakEnabled = !ModConfig.fastSneakEnabled);

        addToggle(leftX, y + 44, colW, "Быстр. лестницы",
                "Ускоряет подъём по лестницам, лианам и лесам и позволяет зависать на них без Shift.",
                true, () -> ModConfig.fastClimbEnabled, () -> ModConfig.fastClimbEnabled = !ModConfig.fastClimbEnabled);

        addToggle(rightX, y + 44, colW, "Контр. воздуха",
                "Убирает инерцию в прыжке — мгновенный разворот и точная остановка в воздухе (Air Strafe).",
                true, () -> ModConfig.airStrafeEnabled, () -> ModConfig.airStrafeEnabled = !ModConfig.airStrafeEnabled);

        addToggle(leftX, y + 66, colW, "Паук (стены)",
                "Позволяет забираться по любым вертикальным стенам, просто идя в них (Spider).",
                true, () -> ModConfig.spiderEnabled, () -> ModConfig.spiderEnabled = !ModConfig.spiderEnabled);

        addToggle(rightX, y + 66, colW, "Быстр. спуск",
                "Плавно притягивает к земле при сходе со ступенек и склонов без потери спринта.",
                true, () -> ModConfig.reverseStepEnabled, () -> ModConfig.reverseStepEnabled = !ModConfig.reverseStepEnabled);

        addToggle(leftX, y + 88, colW, "Паркур",
                "Автоматически нажимает пробел на самом последнем пикселе края блока.",
                false, () -> ModConfig.parkourEnabled, () -> ModConfig.parkourEnabled = !ModConfig.parkourEnabled);

        addToggle(rightX, y + 88, colW, "Gui Move",
                "Позволяет ходить, прыгать, бегать и крутить камеру стрелками при открытом инвентаре/сундуке (не мешает чату и полям ввода).",
                false, () -> ModConfig.guiMoveEnabled, () -> ModConfig.guiMoveEnabled = !ModConfig.guiMoveEnabled);

        IntSlider stepSlider = new IntSlider(
                rightX, y + 112, colW, 20, 10, 20,
                () -> ModConfig.stepHeightTenths,
                v -> ModConfig.stepHeightTenths = v,
                v -> String.format("Шаг: %.1f бл.", v / 10.0),
                "Максимальная высота блока для плавного автоматического шага без прыжка (1.0–2.0 блока).",
                isRiskyBlocked()
        );
        stepSlider.active = ModConfig.stepEnabled && !isRiskyBlocked();
        addToggleWithChild(leftX, y + 112, colW, "Авто-шаг (Step)",
                "Плавно заходит на блоки без нажатия пробела и без потери спринта.",
                true, () -> ModConfig.stepEnabled, () -> ModConfig.stepEnabled = !ModConfig.stepEnabled, stepSlider);
        this.addRenderableWidget(stepSlider);

        IntSlider jumpSlider = new IntSlider(
                rightX, y + 134, colW, 20, 100, 250,
                () -> ModConfig.highJumpPercent,
                v -> ModConfig.highJumpPercent = v,
                v -> String.format("Прыжок: %.2fx", v / 100.0),
                "Множитель высоты обычного прыжка (1.0x–2.5x).",
                isRiskyBlocked()
        );
        jumpSlider.active = ModConfig.highJumpEnabled && !isRiskyBlocked();
        addToggleWithChild(leftX, y + 134, colW, "Высокий прыжок",
                "Увеличивает высоту прыжка, чтобы перепрыгивать заборы и уступы.",
                true, () -> ModConfig.highJumpEnabled, () -> ModConfig.highJumpEnabled = !ModConfig.highJumpEnabled, jumpSlider);
        this.addRenderableWidget(jumpSlider);

        boolean freezeBlocked = isRiskyBlocked();
        Button freezeBtn = Button.builder(formatToggle("Зависание (Air Freeze)", AirFreezeState.active), b -> {
            AirFreezeState.toggle(Minecraft.getInstance().player);
            b.setMessage(formatToggle("Зависание (Air Freeze)", AirFreezeState.active));
        }).bounds(leftX, y + 156, totalW, 20).build();
        freezeBtn.active = !freezeBlocked;
        freezeBtn.setTooltip(buildTooltip(
                "Замораживает пакеты движения и удерживает в воздухе (удобно над лавой/бездной). Также работает по клавише и команде .freeze.",
                freezeBlocked
        ));
        this.addRenderableWidget(freezeBtn);

        addToggle(leftX, y + 178, colW, "GrimScaffold",
                "Автоматически подставляет блоки под ноги из хотбара (с поддержкой GrimAirPlace).",
                false, () -> ModConfig.grimScaffoldEnabled, () -> ModConfig.grimScaffoldEnabled = !ModConfig.grimScaffoldEnabled);

        addToggle(rightX, y + 178, colW, "GrimAirPlace",
                "Позволяет ставить блоки в воздухе по ПКМ на серверах с GrimAC (через Offhand Swap).",
                false, () -> ModConfig.grimAirPlaceEnabled, () -> ModConfig.grimAirPlaceEnabled = !ModConfig.grimAirPlaceEnabled);
    }

    private void buildFluidTab(int leftX, int rightX, int colW, int totalW, int y) {
        addToggle(leftX, y, colW, "Быстр. плавание",
                "Автоматически включает быстрое плавание (позу дельфина) при движении вперёд в воде.",
                false, () -> ModConfig.autoFastSwimEnabled, () -> ModConfig.autoFastSwimEnabled = !ModConfig.autoFastSwimEnabled);

        addToggle(rightX, y, colW, "Быстр. погруж.",
                "Ускоряет погружение ко дну воды и лавы при зажатии Shift.",
                true, () -> ModConfig.fastSinkEnabled, () -> ModConfig.fastSinkEnabled = !ModConfig.fastSinkEnabled);

        addToggle(leftX, y + 24, colW, "Ходьба по воде",
                "Позволяет ходить и бегать по поверхности воды и лавы (Shift — нырнуть внутрь).",
                true, () -> ModConfig.jesusEnabled, () -> ModConfig.jesusEnabled = !ModConfig.jesusEnabled);

        addToggle(rightX, y + 24, colW, "Нет течения",
                "Отключает снос персонажа потоками воды и лавы.",
                true, () -> ModConfig.noFluidPushEnabled, () -> ModConfig.noFluidPushEnabled = !ModConfig.noFluidPushEnabled);

        IntSlider fluidSlider = new IntSlider(
                rightX, y + 48, colW, 20, 100, 300,
                () -> ModConfig.fluidSpeedPercent,
                v -> ModConfig.fluidSpeedPercent = v,
                v -> String.format("Скорость: %.1fx", v / 100.0),
                "Множитель скорости плавания в воде и лаве (1.0x–3.0x).",
                isRiskyBlocked()
        );
        fluidSlider.active = ModConfig.fluidSpeedEnabled && !isRiskyBlocked();
        addToggleWithChild(leftX, y + 48, colW, "Ускор. в жидкостях",
                "Увеличивает скорость плавания в воде и лаве.",
                true, () -> ModConfig.fluidSpeedEnabled, () -> ModConfig.fluidSpeedEnabled = !ModConfig.fluidSpeedEnabled, fluidSlider);
        this.addRenderableWidget(fluidSlider);

        addToggle(leftX, y + 72, totalW, "Тягун на суше (Water-Dip)",
                "При отпускании трезубца с Тягуном на суше пакетно ныряет в ближайшую воду (до 18 бл.) и запускает рывок.",
                true, () -> ModConfig.waterDipRiptideEnabled, () -> ModConfig.waterDipRiptideEnabled = !ModConfig.waterDipRiptideEnabled);
    }

    private void buildDefenseTab(int leftX, int rightX, int colW, int totalW, int y) {
        addToggle(leftX, y, colW, "Нет голода",
                "Убирает трату сытости при беге и прыжках. Безопасен для приземления на элитрах.",
                false, () -> ModConfig.noHungerEnabled, () -> ModConfig.noHungerEnabled = !ModConfig.noHungerEnabled);

        addToggle(rightX, y, colW, "Нет коллизии",
                "Отключает выталкивание от мобов и других игроков — вас невозможно сдвинуть.",
                false, () -> ModConfig.noCollisionEnabled, () -> ModConfig.noCollisionEnabled = !ModConfig.noCollisionEnabled);

        addToggle(leftX, y + 24, colW, "Без ур. падения",
                "Отменяет урон от падения с высоты с помощью пакетного сброса (NoFall).",
                false, () -> ModConfig.noFallEnabled, () -> ModConfig.noFallEnabled = !ModConfig.noFallEnabled);

        addToggle(rightX, y + 24, colW, "NoSlow",
                "Убирает замедление при еде, луке и в паутине. В режиме GrimAC автоматически использует DutyCycle и Web Bypass.",
                false, () -> ModConfig.noSlowEnabled, () -> ModConfig.noSlowEnabled = !ModConfig.noSlowEnabled);

        addToggle(leftX, y + 48, colW, "Нет скольжения",
                "Убирает скольжение на обычном, плотном и синем льду (No Slip).",
                false, () -> ModConfig.noSlipEnabled, () -> ModConfig.noSlipEnabled = !ModConfig.noSlipEnabled);

        addToggle(rightX, y + 48, colW, "Анти-АФК",
                "Раз в минуту слегка поворачивает камеру и прыгает на месте, чтобы не кикало за АФК.",
                false, () -> ModConfig.antiAfkEnabled, () -> ModConfig.antiAfkEnabled = !ModConfig.antiAfkEnabled);

        IntSlider velSlider = new IntSlider(
                rightX, y + 72, colW, 20, 0, 100,
                () -> ModConfig.velocityPercent,
                v -> ModConfig.velocityPercent = v,
                v -> "Откидывание: " + v + "%",
                "Сколько процентов откидывания оставлять (0% — полное отключение).",
                ModConfig.grimAcModeEnabled
        );
        velSlider.active = ModConfig.antiVelocityEnabled && !ModConfig.grimAcModeEnabled;
        addToggleWithChild(leftX, y + 72, colW, "Анти-откид.",
                "Уменьшает или полностью отменяет откидывание от ударов мобов и взрывов.",
                false, () -> ModConfig.antiVelocityEnabled, () -> ModConfig.antiVelocityEnabled = !ModConfig.antiVelocityEnabled, velSlider);
        this.addRenderableWidget(velSlider);

        addToggle(leftX, y + 96, totalW, "Защита друзей от ударов (" + ModConfig.getFriends().size() + ")",
                "Блокирует случайные удары по друзьям (.friend add/remove/list <ник>).",
                false, () -> ModConfig.friendProtectEnabled, () -> ModConfig.friendProtectEnabled = !ModConfig.friendProtectEnabled);

        addToggle(leftX, y + 120, colW, "Радар игроков",
                "Оповещает в чат и звуком о каждом игроке, вошедшем в зону прорисовки (с координатами и дистанцией).",
                false, () -> ModConfig.visualRangeNotifierEnabled, () -> ModConfig.visualRangeNotifierEnabled = !ModConfig.visualRangeNotifierEnabled);

        addToggle(rightX, y + 120, colW, "NoRotate",
                "Не даёт серверу резко дёргать вашу камеру при телепортах и откатах (безопасно для GrimAC).",
                false, () -> ModConfig.noRotateEnabled, () -> ModConfig.noRotateEnabled = !ModConfig.noRotateEnabled);

        IntSlider totemSlider = new IntSlider(
                rightX, y + 142, colW, 20, 4, 20,
                () -> ModConfig.autoTotemHealth,
                v -> ModConfig.autoTotemHealth = v,
                v -> "Тотем ХП: <=" + v,
                "Порог здоровья (4–20), ниже которого тотем автоматически ставится в левую руку.",
                false
        );
        totemSlider.active = ModConfig.autoTotemEnabled;
        addToggleWithChild(leftX, y + 142, colW, "AutoTotem",
                "Автоматически кладёт тотем бессмертия в левую руку при низком ХП, падении или пустой левой руке.",
                false, () -> ModConfig.autoTotemEnabled, () -> ModConfig.autoTotemEnabled = !ModConfig.autoTotemEnabled, totemSlider);
        this.addRenderableWidget(totemSlider);

        IntSlider logSlider = new IntSlider(
                rightX, y + 164, colW, 20, 2, 18,
                () -> ModConfig.autoLogHealth,
                v -> ModConfig.autoLogHealth = v,
                v -> "Выход ХП: <=" + v,
                "Порог здоровья (2–18) для мгновенного выхода с сервера (AutoLog).",
                false
        );
        logSlider.active = ModConfig.autoLogEnabled;
        addToggleWithChild(leftX, y + 164, colW, "AutoLog",
                "Мгновенно отключает от сервера при падении здоровья до порога (после выхода сам отключается).",
                false, () -> ModConfig.autoLogEnabled, () -> ModConfig.autoLogEnabled = !ModConfig.autoLogEnabled, logSlider);
        this.addRenderableWidget(logSlider);
    }

    private void buildCombatTab(int leftX, int rightX, int colW, int totalW, int y) {
        addToggle(leftX, y, colW, "Пакет-криты",
                "Критические удары (1.5x) с места без прыжка через микро-сдвиг 0.0625. Работает даже на бегу.",
                false, () -> ModConfig.packetCriticalsEnabled, () -> ModConfig.packetCriticalsEnabled = !ModConfig.packetCriticalsEnabled);

        addToggle(rightX, y, colW, "Супер-откид",
                "Максимальный откид с каждого удара. В режиме GrimAC автоматически переходит на легитный W-tap.",
                false, () -> ModConfig.superKnockbackEnabled, () -> ModConfig.superKnockbackEnabled = !ModConfig.superKnockbackEnabled);

        IntSlider maceSlider = new IntSlider(
                rightX, y + 24, colW, 20, 5, 19,
                () -> ModConfig.maceSmashHeight,
                v -> ModConfig.maceSmashHeight = v,
                v -> "Булава: " + v + " бл.",
                "Высота пакетного скачка вверх для удара булавой с ровной земли (5–19 блоков).",
                isRiskyBlocked()
        );
        maceSlider.active = ModConfig.maceSmashEnabled && !isRiskyBlocked();
        addToggleWithChild(leftX, y + 24, colW, "Удар булавой",
                "Симулирует падение с высоты перед ударом булавой (нужен свободный воздух над головой).",
                true, () -> ModConfig.maceSmashEnabled, () -> ModConfig.maceSmashEnabled = !ModConfig.maceSmashEnabled, maceSlider);
        this.addRenderableWidget(maceSlider);

        IntSlider tpHitSlider = new IntSlider(
                rightX, y + 48, colW, 20, 5, 16,
                () -> ModConfig.tpHitRange,
                v -> ModConfig.tpHitRange = v,
                v -> "Дальн.: " + v + " бл.",
                "Максимальная дальность удара по мобам/игрокам и клика по рычагам/кнопкам (5–16 блоков).",
                isRiskyBlocked()
        );
        tpHitSlider.active = ModConfig.tpHitEnabled && !isRiskyBlocked();
        addToggleWithChild(leftX, y + 48, colW, "TP-Hit (рука)",
                "Удар по мобам/игрокам и клик по кнопкам/рычагам/дверям до 16 блоков пакетным прыжком туда-обратно за 1 тик.",
                true, () -> ModConfig.tpHitEnabled, () -> ModConfig.tpHitEnabled = !ModConfig.tpHitEnabled, tpHitSlider);
        this.addRenderableWidget(tpHitSlider);

        IntSlider bombSlider = new IntSlider(
                rightX, y + 72, colW, 20, 1, 10,
                () -> ModConfig.bowPearlBombPower,
                v -> ModConfig.bowPearlBombPower = v,
                v -> "Сила: " + v + "/10",
                "Сила пакетного рывка для стрел, трезубцев и эндер-жемчуга (1–10). Чем выше — тем больше урон и дальность.",
                isRiskyBlocked()
        );
        bombSlider.active = ModConfig.bowPearlBombEnabled && !isRiskyBlocked();
        addToggleWithChild(leftX, y + 72, colW, "Bow/Pearl Bomb",
                "Добавляет пакетный рывок в момент выстрела из лука/трезубца (огромный урон) или броска жемчуга (дальность 2–3x).",
                true, () -> ModConfig.bowPearlBombEnabled, () -> ModConfig.bowPearlBombEnabled = !ModConfig.bowPearlBombEnabled, bombSlider);
        this.addRenderableWidget(bombSlider);

        addToggle(leftX, y + 96, colW, "Ломатель щитов",
                "Если цель держит щит, на 1 тик скрыто подставляет топор из хотбара и возвращает слот.",
                false, () -> ModConfig.shieldBreakerEnabled, () -> ModConfig.shieldBreakerEnabled = !ModConfig.shieldBreakerEnabled);

        addToggle(rightX, y + 96, colW, "Свап на удар",
                "При ударе на 1 тик скрыто подставляет булаву с Пробиванием или меч с Заговором огня из хотбара.",
                false, () -> ModConfig.breachSwapEnabled, () -> ModConfig.breachSwapEnabled = !ModConfig.breachSwapEnabled);

        addToggle(leftX, y + 120, colW, "Авто-добыча",
                "При добивании мобов на 1 тик скрыто подставляет меч с Добычей из хотбара.",
                false, () -> ModConfig.autoLootingEnabled, () -> ModConfig.autoLootingEnabled = !ModConfig.autoLootingEnabled);

        boolean blinkBlocked = isRiskyBlocked();
        Button blinkBtn = Button.builder(formatToggle("Блинк (Blink)", BlinkState.active), b -> {
            BlinkState.toggle(Minecraft.getInstance().player);
            b.setMessage(formatToggle("Блинк (Blink)", BlinkState.active));
        }).bounds(rightX, y + 120, colW, 20).build();
        blinkBtn.active = !blinkBlocked;
        blinkBtn.setTooltip(buildTooltip(
                "Замораживает пакеты движения до выключения (также работает по клавише в Управлении и команде .blink).",
                blinkBlocked
        ));
        this.addRenderableWidget(blinkBtn);

        Button desyncBtn = Button.builder(Component.literal("HitboxDesync (угол блока)"), b -> {
            NamiModules.performHitboxDesync(Minecraft.getInstance().player);
            this.onClose();
        }).bounds(leftX, y + 144, totalW, 20).build();
        desyncBtn.setTooltip(Tooltip.create(Component.literal(
                "Одноразовое микро-смещение хитбокса на угол блока (полезно в PvP). Также работает командой .desync."
        )));
        this.addRenderableWidget(desyncBtn);
    }

    private void buildAuraTab(int leftX, int rightX, int colW, int totalW, int y) {
        addToggle(leftX, y, totalW, "KillAura (Nami)",
                "Автоматическая атака целей со скрытыми серверными поворотами под GrimAC (клавиша в Управлении или команда .aura).",
                false, () -> ModConfig.auraEnabled, () -> {
                    ModConfig.auraEnabled = !ModConfig.auraEnabled;
                    if (!ModConfig.auraEnabled) KillAura.reset();
                });

        IntSlider rangeSlider = new IntSlider(
                leftX, y + 24, colW, 20, 10, 60,
                () -> ModConfig.auraRangeTenths,
                v -> ModConfig.auraRangeTenths = v,
                v -> String.format("Дистанция: %.1f бл.", v / 10.0),
                "Дальность атаки KillAura (1.0–6.0 блоков). Для GrimAC рекомендуется 3.0 бл.",
                false
        );
        this.addRenderableWidget(rangeSlider);

        IntSlider delaySlider = new IntSlider(
                rightX, y + 24, colW, 20, 0, 100,
                () -> ModConfig.auraDelayPercent,
                v -> ModConfig.auraDelayPercent = v,
                v -> "Заряд удара: " + v + "%",
                "Минимальный процент заряда атаки перед ударом (рекомендуется 92%).",
                false
        );
        this.addRenderableWidget(delaySlider);

        String[] targetNames = {"Игроки+Мобы", "Только игроки", "Только мобы", "Все живые"};
        Button targetBtn = Button.builder(
                Component.literal("Цели: " + targetNames[ModConfig.clamp(ModConfig.auraTargetMode, 0, 3)]),
                b -> {
                    ModConfig.auraTargetMode = (ModConfig.auraTargetMode + 1) % 4;
                    b.setMessage(Component.literal("Цели: " + targetNames[ModConfig.auraTargetMode]));
                    ModConfig.save();
                }
        ).bounds(leftX, y + 48, colW, 20).build();
        targetBtn.setTooltip(Tooltip.create(Component.literal("Кого атакует KillAura (друзья всегда защищены при включённой Защите друзей).")));
        this.addRenderableWidget(targetBtn);

        String[] sortNames = {"Ближайший", "Мин. ХП", "По прицелу"};
        Button sortBtn = Button.builder(
                Component.literal("Сорт.: " + sortNames[ModConfig.clamp(ModConfig.auraSortMode, 0, 2)]),
                b -> {
                    ModConfig.auraSortMode = (ModConfig.auraSortMode + 1) % 3;
                    b.setMessage(Component.literal("Сорт.: " + sortNames[ModConfig.auraSortMode]));
                    ModConfig.save();
                }
        ).bounds(rightX, y + 48, colW, 20).build();
        sortBtn.setTooltip(Tooltip.create(Component.literal("Приоритет выбора цели.")));
        this.addRenderableWidget(sortBtn);

        String[] rotNames = {"Silent (скрытно)", "Hold (держать)", "Выкл"};
        Button rotBtn = Button.builder(
                Component.literal("Поворот: " + rotNames[ModConfig.clamp(ModConfig.auraRotateMode, 0, 2)]),
                b -> {
                    ModConfig.auraRotateMode = (ModConfig.auraRotateMode + 1) % 3;
                    b.setMessage(Component.literal("Поворот: " + rotNames[ModConfig.auraRotateMode]));
                    ModConfig.save();
                }
        ).bounds(leftX, y + 72, colW, 20).build();
        rotBtn.setTooltip(Tooltip.create(Component.literal("Silent — скрытый серверный поворот без тряски камеры; Hold — удерживает прицел на цели.")));
        this.addRenderableWidget(rotBtn);

        String[] swapNames = {"Выкл", "С оружием", "Обычный", "Silent"};
        Button swapBtn = Button.builder(
                Component.literal("Оружие: " + swapNames[ModConfig.clamp(ModConfig.auraSwapMode, 0, 3)]),
                b -> {
                    ModConfig.auraSwapMode = (ModConfig.auraSwapMode + 1) % 4;
                    b.setMessage(Component.literal("Оружие: " + swapNames[ModConfig.auraSwapMode]));
                    ModConfig.save();
                }
        ).bounds(rightX, y + 72, colW, 20).build();
        swapBtn.setTooltip(Tooltip.create(Component.literal("С оружием — бьёт только с мечом/топором/булавой в руке; Обычный/Silent — сам берёт лучшее оружие из хотбара.")));
        this.addRenderableWidget(swapBtn);

        String[] sprintNames = {"Выкл", "Пакетный"};
        Button sprintBtn = Button.builder(
                Component.literal("Стоп спринт: " + sprintNames[ModConfig.clamp(ModConfig.auraSprintMode, 0, 1)]),
                b -> {
                    ModConfig.auraSprintMode = (ModConfig.auraSprintMode + 1) % 2;
                    b.setMessage(Component.literal("Стоп спринт: " + sprintNames[ModConfig.auraSprintMode]));
                    ModConfig.save();
                }
        ).bounds(leftX, y + 96, colW, 20).build();
        sprintBtn.setTooltip(Tooltip.create(Component.literal("Пакетно сбрасывает спринт перед ударом (W-tap).")));
        this.addRenderableWidget(sprintBtn);

        addToggle(rightX, y + 96, colW, "StanceAbuse",
                "Проверяет альтернативные высоты глаз (1.62/1.27/0.40) для более точного доставания цели под GrimAC.",
                false, () -> ModConfig.auraStanceAbuse, () -> ModConfig.auraStanceAbuse = !ModConfig.auraStanceAbuse);

        addToggle(leftX, y + 120, colW, "Multitask",
                "Разрешает бить цель, пока вы едите или используете предмет в левой руке.",
                false, () -> ModConfig.auraMultitask, () -> ModConfig.auraMultitask = !ModConfig.auraMultitask);

        addToggle(rightX, y + 120, colW, "Взмах (Swing)",
                "Отправлять анимацию взмаха рукой при ударе.",
                false, () -> ModConfig.auraSwing, () -> ModConfig.auraSwing = !ModConfig.auraSwing);
    }

    private void buildVisualTab(int leftX, int rightX, int colW, int totalW, int y) {
        IntSlider followSlider = new IntSlider(
                rightX, y, colW, 20, 15, 180,
                () -> ModConfig.freeCamFollowAngle,
                v -> ModConfig.freeCamFollowAngle = v,
                v -> v >= 180 ? "Поворот: 360° (выкл)" : "Поворот: >" + v + "°",
                "Угол отклонения камеры в 3-м лице, при котором голова (и вверх/вниз) и тело начинают поворачиваться за камерой. 360° — полный свободный обзор.",
                false
        );
        followSlider.active = ModConfig.freeThirdPersonEnabled;
        addToggleWithChild(leftX, y, colW, "3-е лицо (своб.)",
                "Свободная камера от 3-го лица; WASD идёт относительно камеры, а при отклонении выше порога голова и тело поворачиваются за ней.",
                false, () -> ModConfig.freeThirdPersonEnabled, () -> {
                    ModConfig.freeThirdPersonEnabled = !ModConfig.freeThirdPersonEnabled;
                    if (!ModConfig.freeThirdPersonEnabled) {
                        FreeCameraState.reset();
                    }
                }, followSlider);
        this.addRenderableWidget(followSlider);

        addToggle(leftX, y + 21, totalW, "Без 2-го вида F5 (вид спереди)",
                "Убирает вид спереди из переключения F5 — оставляет только 1-е лицо и 3-е лицо со спины.",
                false, () -> ModConfig.skipFrontThirdPersonEnabled, () -> ModConfig.skipFrontThirdPersonEnabled = !ModConfig.skipFrontThirdPersonEnabled);

        IntSlider nameScaleSlider = new IntSlider(
                rightX, y + 42, colW, 20, 50, 200,
                () -> ModConfig.playerNameScalePercent,
                v -> ModConfig.playerNameScalePercent = v,
                v -> "Размер: " + v + "%",
                "Дополнительный масштаб ников игроков (50%–200% поверх автоувеличения с дистанцией).",
                false
        );
        nameScaleSlider.active = ModConfig.playerNamesEnabled;
        Button namesBtn = Button.builder(formatToggle("Имена игроков", ModConfig.playerNamesEnabled), b -> {
            ModConfig.playerNamesEnabled = !ModConfig.playerNamesEnabled;
            ModConfig.save();
            this.rebuildWidgets();
        }).bounds(leftX, y + 42, colW, 20).build();
        namesBtn.setTooltip(Tooltip.create(Component.literal(
                "Крупные и яркие ники игроков на любом расстоянии и сквозь стены. Друзья (.friend add <ник>) помечаются бирюзовой ★."
        )));
        this.addRenderableWidget(namesBtn);
        this.addRenderableWidget(nameScaleSlider);

        addSubToggle(leftX, y + 63, colW, "ХП в никах",
                "Показывает точное здоровье и золотые сердца поглощения рядом с ником игрока.",
                ModConfig.playerNamesEnabled, () -> ModConfig.playerNamesHealthEnabled, () -> ModConfig.playerNamesHealthEnabled = !ModConfig.playerNamesHealthEnabled);

        addSubToggle(rightX, y + 63, colW, "Дистанция ников",
                "Показывает расстояние до игрока в блоках [42м] рядом с ником.",
                ModConfig.playerNamesEnabled, () -> ModConfig.playerNamesDistEnabled, () -> ModConfig.playerNamesDistEnabled = !ModConfig.playerNamesDistEnabled);

        Button glowColorBtn = Button.builder(
                Component.literal("Цвет: " + ModConfig.getGlowColorName()),
                b -> {
                    ModConfig.cycleGlowColor();
                    b.setMessage(Component.literal("Цвет: " + ModConfig.getGlowColorName()));
                    ModConfig.save();
                }
        ).bounds(rightX, y + 84, colW, 20).build();
        glowColorBtn.active = ModConfig.playerGlowEnabled;
        glowColorBtn.setTooltip(Tooltip.create(Component.literal(
                "Цвет спектрального контура игроков (друзья всегда подсвечиваются бирюзовым)."
        )));
        addToggleWithChild(leftX, y + 84, colW, "Подсветка игр.",
                "Подсвечивает других игроков контуром спектральной стрелы выбранного цвета (не снижает FPS).",
                false, () -> ModConfig.playerGlowEnabled, () -> ModConfig.playerGlowEnabled = !ModConfig.playerGlowEnabled, glowColorBtn);
        this.addRenderableWidget(glowColorBtn);

        Button tracerColorBtn = Button.builder(
                Component.literal("Линия: " + ModConfig.getTracerColorName()),
                b -> {
                    ModConfig.cycleTracerColor();
                    b.setMessage(Component.literal("Линия: " + ModConfig.getTracerColorName()));
                    ModConfig.save();
                }
        ).bounds(rightX, y + 105, colW, 20).build();
        tracerColorBtn.active = ModConfig.playerTracersEnabled;
        tracerColorBtn.setTooltip(Tooltip.create(Component.literal(
                "Цвет трейсеров. «Дистанция»: красный (<20 бл.), жёлтый (20–50 бл.), зелёный (>50 бл.). Друзья — бирюзовые."
        )));
        addToggleWithChild(leftX, y + 105, colW, "Трейсеры игр.",
                "Рисует линии от центра экрана ко всем игрокам сквозь стены (включая тех, кто сзади).",
                false, () -> ModConfig.playerTracersEnabled, () -> ModConfig.playerTracersEnabled = !ModConfig.playerTracersEnabled, tracerColorBtn);
        this.addRenderableWidget(tracerColorBtn);

        Button hudBtn = Button.builder(formatToggle("Инфо-HUD", ModConfig.hudEnabled), b -> {
            ModConfig.hudEnabled = !ModConfig.hudEnabled;
            ModConfig.save();
            this.rebuildWidgets();
        }).bounds(leftX, y + 126, colW, 20).build();
        hudBtn.setTooltip(Tooltip.create(Component.literal(
                "Информативная панель в углу экрана с настраиваемыми блоками: скорость, координаты, прочность брони/элитр, FPS/пинг и зелья."
        )));
        this.addRenderableWidget(hudBtn);

        addSubToggle(rightX, y + 126, colW, "HUD: Скор./Угол",
                "Показывает текущую скорость (бл/с) и угол наклона камеры.",
                ModConfig.hudEnabled, () -> ModConfig.hudSpeedEnabled, () -> ModConfig.hudSpeedEnabled = !ModConfig.hudSpeedEnabled);

        addSubToggle(leftX, y + 147, colW, "HUD: Координаты",
                "Показывает XYZ и автоматический пересчёт координат Обычный мир ↔ Незер.",
                ModConfig.hudEnabled, () -> ModConfig.hudCoordsEnabled, () -> ModConfig.hudCoordsEnabled = !ModConfig.hudCoordsEnabled);

        addSubToggle(rightX, y + 147, colW, "HUD: Броня/Эл.",
                "Показывает прочность брони и элитр (мигает красным, когда осталось мало прочности).",
                ModConfig.hudEnabled, () -> ModConfig.hudArmorEnabled, () -> ModConfig.hudArmorEnabled = !ModConfig.hudArmorEnabled);

        addSubToggle(leftX, y + 168, colW, "HUD: FPS и Пинг",
                "Показывает текущий FPS и пинг до сервера в миллисекундах.",
                ModConfig.hudEnabled, () -> ModConfig.hudFpsPingEnabled, () -> ModConfig.hudFpsPingEnabled = !ModConfig.hudFpsPingEnabled);

        addSubToggle(rightX, y + 168, colW, "HUD: Зелья",
                "Показывает активные эффекты зелий с уровнем и обратным таймером.",
                ModConfig.hudEnabled, () -> ModConfig.hudPotionsEnabled, () -> ModConfig.hudPotionsEnabled = !ModConfig.hudPotionsEnabled);
    }

    private void buildOtherTab(int leftX, int rightX, int colW, int totalW, int y) {
        IntSlider entSlider = new IntSlider(
                rightX, y, colW, 20, 100, 400,
                () -> ModConfig.entitySpeedPercent,
                v -> ModConfig.entitySpeedPercent = v,
                v -> String.format("Трансп.: %.1fx", v / 100.0),
                "Множитель скорости для лодок, лошадей и страйдеров (1.0x–4.0x).",
                isRiskyBlocked()
        );
        entSlider.active = ModConfig.entitySpeedEnabled && !isRiskyBlocked();
        addToggleWithChild(leftX, y, colW, "Скор. транспорта",
                "Ускоряет езду на лодках, лошадях, страйдерах и другом транспорте.",
                true, () -> ModConfig.entitySpeedEnabled, () -> ModConfig.entitySpeedEnabled = !ModConfig.entitySpeedEnabled, entSlider);
        this.addRenderableWidget(entSlider);

        addToggle(leftX, y + 22, colW, "Шаг транспорта",
                "Позволяет лодкам и лошадям плавно заезжать на блоки высотой 1 блок.",
                true, () -> ModConfig.entityStepEnabled, () -> ModConfig.entityStepEnabled = !ModConfig.entityStepEnabled);

        addToggle(rightX, y + 22, colW, "Прыжок лошади",
                "Всегда заряжает прыжок лошади на 100% с первого нажатия пробела.",
                false, () -> ModConfig.maxHorseJumpEnabled, () -> ModConfig.maxHorseJumpEnabled = !ModConfig.maxHorseJumpEnabled);

        addToggle(leftX, y + 44, colW, "Полёт на лодке",
                "Позволяет летать на лодке (Пробел — вверх, Shift — вниз).",
                true, () -> ModConfig.boatFlyEnabled, () -> ModConfig.boatFlyEnabled = !ModConfig.boatFlyEnabled);

        addToggle(rightX, y + 44, colW, "GUI в портале",
                "Позволяет открывать инвентарь, чат и меню внутри портала Незера и меню мода в кровати.",
                false, () -> ModConfig.portalGuiEnabled, () -> ModConfig.portalGuiEnabled = !ModConfig.portalGuiEnabled);

        Button mceModeBtn = Button.builder(
                Component.literal("МКМ: " + ModConfig.getMiddleClickModeName()),
                b -> {
                    ModConfig.cycleMiddleClickMode();
                    b.setMessage(Component.literal("МКМ: " + ModConfig.getMiddleClickModeName()));
                    ModConfig.save();
                }
        ).bounds(rightX, y + 66, colW, 20).build();
        mceModeBtn.active = ModConfig.middleClickExtraEnabled;
        mceModeBtn.setTooltip(Tooltip.create(Component.literal(
                "Действие на клик колёсика: Авто (ракета/пёрл), Фейерверк, Жемчуг, Опыт, Взрывное зелье, Заряд ветра, Снежок/Яйцо, Тотем в левую или Фаза жемчугом."
        )));
        addToggleWithChild(leftX, y + 66, colW, "Средн. клик (МКМ)",
                "Мгновенно применяет выбранный предмет по нажатию колёсика мыши (берёт из руки, хотбара или инвентаря).",
                false, () -> ModConfig.middleClickExtraEnabled, () -> ModConfig.middleClickExtraEnabled = !ModConfig.middleClickExtraEnabled, mceModeBtn);
        this.addRenderableWidget(mceModeBtn);

        addToggle(leftX, y + 88, colW, "Авто-фаза (кл.)",
                "Разрешает запуск авто-фазы эндер-жемчугом сквозь 1-блоковую стену по назначенной клавише (или используйте .phase / МКМ).",
                false, () -> ModConfig.pearlPhaseEnabled, () -> ModConfig.pearlPhaseEnabled = !ModConfig.pearlPhaseEnabled);

        addToggle(rightX, y + 88, colW, "Радар событий",
                "Пишет в клиентский чат координаты и направление создания Визера, смерти Дракона, портала в Энд и молний.",
                false, () -> ModConfig.globalEventsEnabled, () -> ModConfig.globalEventsEnabled = !ModConfig.globalEventsEnabled);

        addToggle(leftX, y + 110, colW, "XCarry (4 слота)",
                "Оставляет предметы в 4 слотах крафта 2×2 после закрытия инвентаря (отменяет пакет закрытия).",
                false, () -> ModConfig.xCarryEnabled, () -> ModConfig.xCarryEnabled = !ModConfig.xCarryEnabled);

        addToggle(rightX, y + 110, colW, "Ломатель бедрока",
                "Ломает бедрок под прицелом по 1 нажатию назначенной клавиши (нужны Поршень, Рычаг и Кирка в хотбаре; команда .bb).",
                false, () -> ModConfig.bedrockBreakerEnabled, () -> ModConfig.bedrockBreakerEnabled = !ModConfig.bedrockBreakerEnabled);

        addToggle(leftX, y + 131, colW, "FastPlace",
                "Убирает задержку при удержании ПКМ (быстрая установка блоков и использование предметов).",
                false, () -> ModConfig.fastPlaceEnabled, () -> ModConfig.fastPlaceEnabled = !ModConfig.fastPlaceEnabled);

        addToggle(rightX, y + 131, colW, "NoBreakDelay",
                "Убирает ванильную паузу между ломанием соседних блоков.",
                false, () -> ModConfig.noBreakDelayEnabled, () -> ModConfig.noBreakDelayEnabled = !ModConfig.noBreakDelayEnabled);

        IntSlider mineSlider = new IntSlider(
                rightX, y + 152, colW, 20, 70, 100,
                () -> ModConfig.speedMinePercent,
                v -> ModConfig.speedMinePercent = v,
                v -> "Долом: " + v + "%",
                "Процент прогресса ломания (70%–100%), на котором SpeedMine пакетно завершает слом блока.",
                false
        );
        mineSlider.active = ModConfig.speedMineEnabled;
        addToggleWithChild(leftX, y + 152, colW, "SpeedMine",
                "Ускоренное ломание блоков: доламывает блок пакетом STOP_DESTROY_BLOCK раньше срока.",
                false, () -> ModConfig.speedMineEnabled, () -> ModConfig.speedMineEnabled = !ModConfig.speedMineEnabled, mineSlider);
        this.addRenderableWidget(mineSlider);

        int pW = 76;
        Button buildBtn = Button.builder(Component.literal("Стройка"), b -> {
            if (BlinkState.active) BlinkState.flush(Minecraft.getInstance().player);
            AirFreezeState.disable();
            BedrockBreaker.reset();
            ModConfig.applyBuildPreset();
            ModConfig.save();
            this.rebuildWidgets();
        }).bounds(leftX, y + 174, pW, 20).build();
        buildBtn.setTooltip(Tooltip.create(Component.literal("Профиль для стройки.")));
        this.addRenderableWidget(buildBtn);

        Button netherBtn = Button.builder(Component.literal("Незер"), b -> {
            if (BlinkState.active) BlinkState.flush(Minecraft.getInstance().player);
            AirFreezeState.disable();
            BedrockBreaker.reset();
            ModConfig.applyNetherPreset();
            ModConfig.save();
            this.rebuildWidgets();
        }).bounds(leftX + (pW + 4), y + 174, pW, 20).build();
        netherBtn.setTooltip(Tooltip.create(Component.literal("Профиль для Незера.")));
        this.addRenderableWidget(netherBtn);

        Button travelBtn = Button.builder(Component.literal("Полёт"), b -> {
            if (BlinkState.active) BlinkState.flush(Minecraft.getInstance().player);
            AirFreezeState.disable();
            BedrockBreaker.reset();
            ModConfig.applyTravelPreset();
            ModConfig.save();
            this.rebuildWidgets();
        }).bounds(leftX + (pW + 4) * 2, y + 174, pW, 20).build();
        travelBtn.setTooltip(Tooltip.create(Component.literal("Профиль для перелётов.")));
        this.addRenderableWidget(travelBtn);

        Button offBtn = Button.builder(Component.literal("§cВыкл (" + ModConfig.countActiveFeatures() + ")"), b -> {
            if (BlinkState.active) BlinkState.flush(Minecraft.getInstance().player);
            AirFreezeState.disable();
            BedrockBreaker.reset();
            ModConfig.disableAll();
            ModConfig.save();
            this.rebuildWidgets();
        }).bounds(leftX + (pW + 4) * 3, y + 174, pW, 20).build();
        offBtn.setTooltip(Tooltip.create(Component.literal("Мгновенно отключает все функции.")));
        this.addRenderableWidget(offBtn);
    }

    private void addToggle(
            int x, int y, int w, String label, String desc, boolean risky,
            BooleanSupplier getter, Runnable toggle
    ) {
        addToggleWithChild(x, y, w, label, desc, risky, getter, toggle, null);
    }

    private void addSubToggle(
            int x, int y, int w, String label, String desc, boolean parentEnabled,
            BooleanSupplier getter, Runnable toggle
    ) {
        Button btn = Button.builder(formatToggle(label, getter.getAsBoolean()), b -> {
            toggle.run();
            b.setMessage(formatToggle(label, getter.getAsBoolean()));
            ModConfig.save();
        }).bounds(x, y, w, 20).build();
        btn.active = parentEnabled;
        btn.setTooltip(Tooltip.create(Component.literal(desc)));
        this.addRenderableWidget(btn);
    }

    private static boolean isRiskyBlocked() {
        return ModConfig.antiMovedWronglyEnabled || ModConfig.grimAcModeEnabled;
    }

    private void addToggleWithChild(
            int x, int y, int w, String label, String desc, boolean risky,
            BooleanSupplier getter, Runnable toggle, AbstractWidget child
    ) {
        boolean grimOnlyBlocked = ModConfig.grimAcModeEnabled && isGrimExtraBlocked(label);
        boolean blocked = (risky && isRiskyBlocked()) || grimOnlyBlocked;
        Button btn = Button.builder(formatToggle(label, getter.getAsBoolean()), b -> {
            toggle.run();
            boolean now = getter.getAsBoolean();
            b.setMessage(formatToggle(label, now));
            if (child != null) {
                child.active = now;
            }
            ModConfig.save();
        }).bounds(x, y, w, 20).build();
        btn.active = !blocked;
        btn.setTooltip(buildTooltip(desc, blocked));
        this.addRenderableWidget(btn);
    }

    private static boolean isGrimExtraBlocked(String label) {
        return label.equals("Элитры-прыжки")
                || label.equals("Анти-удар стен")
                || label.equals("Ракеты")
                || label.equals("Нет голода")
                || label.equals("Нет коллизии")
                || label.equals("Без ур. падения")
                || label.equals("Нет скольжения")
                || label.equals("Пакет-криты");
    }

    private static Tooltip buildTooltip(String desc, boolean blocked) {
        String reason = ModConfig.grimAcModeEnabled
                ? "\n\n§cЗаблокировано режимом GrimAC."
                : "\n\n§cЗаблокировано режимом «Без moved wrongly».";
        return Tooltip.create(Component.literal(blocked ? desc + reason : desc));
    }

    private static Component formatToggle(String label, boolean enabled) {
        return Component.literal(label + ": " + (enabled ? "§aВКЛ" : "§7ВЫКЛ"));
    }

    @Override
    public void onClose() {
        ModConfig.save();
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        }
    }

    private static final class IntSlider extends AbstractSliderButton {
        private final int min;
        private final int max;
        private final IntSupplier getter;
        private final IntConsumer setter;
        private final IntFunction<String> formatter;

        IntSlider(
                int x, int y, int w, int h, int min, int max,
                IntSupplier getter, IntConsumer setter, IntFunction<String> formatter,
                String desc, boolean blocked
        ) {
            super(x, y, w, h, Component.empty(), (double) (ModConfig.clamp(getter.getAsInt(), min, max) - min) / (double) (max - min));
            this.min = min;
            this.max = max;
            this.getter = getter;
            this.setter = setter;
            this.formatter = formatter;
            this.setTooltip(buildTooltip(desc, blocked));
            this.updateMessage();
        }

        @Override
        protected void updateMessage() {
            this.setMessage(Component.literal(this.formatter.apply(this.getter.getAsInt())));
        }

        @Override
        protected void applyValue() {
            int val = this.min + (int) Math.round(this.value * (this.max - this.min));
            this.setter.accept(ModConfig.clamp(val, this.min, this.max));
        }
    }

    private static final class FireworkSpeedSlider extends AbstractSliderButton {
        private static final int MIN = ModConfig.MIN_FIREWORK_BPS;
        private static final int FULL_MAX = ModConfig.MAX_FIREWORK_BPS;
        private static final int SAFE_MAX = ModConfig.SAFE_MAX_FIREWORK_BPS;

        private final boolean safeLimited;

        FireworkSpeedSlider(int x, int y, int w, int h) {
            super(x, y, w, h, Component.empty(), speedToSlider(ModConfig.maxFireworkSpeedBps, ModConfig.antiMovedWronglyEnabled || ModConfig.grimAcModeEnabled));
            this.safeLimited = ModConfig.antiMovedWronglyEnabled || ModConfig.grimAcModeEnabled;
            String tip;
            if (ModConfig.grimAcModeEnabled) {
                tip = "Заблокировано режимом GrimAC.";
            } else if (this.safeLimited) {
                tip = "Целевая скорость ракет (5–33 бл/с). Выше 33 бл/с заблокировано режимом «Без moved wrongly».";
            } else {
                tip = "Целевая скорость ракет: 5–100 бл/с или Без лимита. Ниже 33 бл/с удобно для точной стройки.";
            }
            this.setTooltip(Tooltip.create(Component.literal(tip)));
            this.updateMessage();
        }

        @Override
        protected void updateMessage() {
            int bps = ModConfig.maxFireworkSpeedBps;
            String label;
            if (!this.safeLimited && bps <= 0) {
                label = "Скорость: Без лимита";
            } else if (bps == 33) {
                label = "Скорость: 33 бл/с (станд.)";
            } else {
                label = "Скорость: " + bps + " бл/с";
            }
            this.setMessage(Component.literal(label));
        }

        @Override
        protected void applyValue() {
            ModConfig.maxFireworkSpeedBps = sliderToSpeed(this.value, this.safeLimited);
        }

        private static double speedToSlider(int bps, boolean safe) {
            if (safe) {
                int clamped = bps <= 0 ? SAFE_MAX : ModConfig.clamp(bps, MIN, SAFE_MAX);
                return (double) (clamped - MIN) / (double) (SAFE_MAX - MIN);
            }
            if (bps <= 0) return 1.0;
            int clamped = ModConfig.clamp(bps, MIN, FULL_MAX);
            return (double) (clamped - MIN) / (double) (FULL_MAX - MIN + 1);
        }

        private static int sliderToSpeed(double sliderValue, boolean safe) {
            if (safe) {
                int val = MIN + (int) Math.round(sliderValue * (SAFE_MAX - MIN));
                return ModConfig.clamp(val, MIN, SAFE_MAX);
            }
            int raw = MIN + (int) Math.round(sliderValue * (FULL_MAX - MIN + 1));
            return raw > FULL_MAX ? 0 : Math.max(MIN, raw);
        }
    }
}
