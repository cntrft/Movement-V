package org.lavaelytraunfix;

import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;

public class ConfigScreen extends Screen {
    private static final String[] TAB_NAMES = {"Элитры", "Движ.", "Вода", "Защита", "Прочее"};
    private static int currentTab = 0;

    private final Screen parent;

    public ConfigScreen(Screen parent) {
        super(Component.literal("Movement V"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int totalW = 316;
        int leftX = cx - totalW / 2;
        int colW = 156;
        int rightX = leftX + colW + 4;

        // Верхняя панель вкладок
        int tabW = 62;
        int tabStartX = cx - (tabW * TAB_NAMES.length + 2 * (TAB_NAMES.length - 1)) / 2;
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int tabIdx = i;
            Button tabBtn = Button.builder(Component.literal(TAB_NAMES[i]), b -> {
                currentTab = tabIdx;
                this.rebuildWidgets();
            }).bounds(tabStartX + i * (tabW + 2), 12, tabW, 20).build();
            tabBtn.active = (i != currentTab);
            this.addRenderableWidget(tabBtn);
        }

        int y = 40;
        switch (currentTab) {
            case 0 -> buildElytraTab(leftX, rightX, colW, totalW, y);
            case 1 -> buildMovementTab(leftX, rightX, colW, totalW, y);
            case 2 -> buildFluidTab(leftX, rightX, colW, totalW, y);
            case 3 -> buildDefenseTab(leftX, rightX, colW, totalW, y);
            case 4 -> buildOtherTab(leftX, rightX, colW, totalW, y);
            default -> buildElytraTab(leftX, rightX, colW, totalW, y);
        }

        this.addRenderableWidget(
                Button.builder(CommonComponents.GUI_DONE, b -> this.onClose())
                        .bounds(cx - 100, this.height - 26, 200, 20)
                        .build()
        );
    }

    private void buildElytraTab(int leftX, int rightX, int colW, int totalW, int y) {
        addToggle(leftX, y, colW, "Взлёт в лаве", () -> ModConfig.lavaSpoofEnabled, () -> ModConfig.lavaSpoofEnabled = !ModConfig.lavaSpoofEnabled);
        addToggle(rightX, y, colW, "С воды/лавы", () -> ModConfig.surfaceTakeoffEnabled, () -> ModConfig.surfaceTakeoffEnabled = !ModConfig.surfaceTakeoffEnabled);

        this.addRenderableWidget(Button.builder(
                Component.literal("Задержка: " + ModConfig.holdTicks + " тик(а)"),
                b -> {
                    ModConfig.cycleHoldTicks();
                    b.setMessage(Component.literal("Задержка: " + ModConfig.holdTicks + " тик(а)"));
                    ModConfig.save();
                }
        ).bounds(leftX, y + 22, colW, 20).build());
        addToggle(rightX, y + 22, colW, "С земли (2xПрыж)", () -> ModConfig.groundTakeoffEnabled, () -> ModConfig.groundTakeoffEnabled = !ModConfig.groundTakeoffEnabled);

        addToggle(leftX, y + 44, colW, "Автораскрытие", () -> ModConfig.autoDeployEnabled, () -> ModConfig.autoDeployEnabled = !ModConfig.autoDeployEnabled);
        addToggle(rightX, y + 44, colW, "Тормоз (Shift)", () -> ModConfig.airBrakeEnabled, () -> ModConfig.airBrakeEnabled = !ModConfig.airBrakeEnabled);

        IntSlider ctrlSlider = new IntSlider(
                rightX, y + 66, colW, 20, 10, 60,
                () -> ModConfig.elytraControlSpeedBps,
                v -> ModConfig.elytraControlSpeedBps = v,
                v -> "Полёт: " + v + " бл/с"
        );
        ctrlSlider.active = ModConfig.elytraControlEnabled;
        addToggleWithChild(leftX, y + 66, colW, "Контроль полёта", () -> ModConfig.elytraControlEnabled, () -> ModConfig.elytraControlEnabled = !ModConfig.elytraControlEnabled, ctrlSlider);
        this.addRenderableWidget(ctrlSlider);

        addToggle(leftX, y + 88, colW, "Элитры-прыжки", () -> ModConfig.elytraBounceEnabled, () -> ModConfig.elytraBounceEnabled = !ModConfig.elytraBounceEnabled);
        addToggle(rightX, y + 88, colW, "Авто-ракета", () -> ModConfig.autoBoostEnabled, () -> ModConfig.autoBoostEnabled = !ModConfig.autoBoostEnabled);

        addToggle(leftX, y + 110, colW, "Анти-удар стен", () -> ModConfig.noKineticDamageEnabled, () -> ModConfig.noKineticDamageEnabled = !ModConfig.noKineticDamageEnabled);
        addToggle(rightX, y + 110, colW, "Авто-броня", () -> ModConfig.autoElytraSwapEnabled, () -> ModConfig.autoElytraSwapEnabled = !ModConfig.autoElytraSwapEnabled);

        IntSlider pitchSlider = new IntSlider(
                rightX, y + 132, colW, 20, -45, 45,
                () -> ModConfig.pitchLockAngle,
                v -> ModConfig.pitchLockAngle = v,
                v -> "Угол: " + v + "°"
        );
        pitchSlider.active = ModConfig.pitchLockEnabled;
        addToggleWithChild(leftX, y + 132, colW, "Фикс угла", () -> ModConfig.pitchLockEnabled, () -> ModConfig.pitchLockEnabled = !ModConfig.pitchLockEnabled, pitchSlider);
        this.addRenderableWidget(pitchSlider);

        int toggleW = 114;
        FireworkSpeedSlider fwSlider = new FireworkSpeedSlider(leftX + toggleW + 4, y + 154, totalW - toggleW - 4, 20);
        fwSlider.active = ModConfig.uncapFireworkSpeed;
        addToggleWithChild(leftX, y + 154, toggleW, "Ракеты", () -> ModConfig.uncapFireworkSpeed, () -> ModConfig.uncapFireworkSpeed = !ModConfig.uncapFireworkSpeed, fwSlider);
        this.addRenderableWidget(fwSlider);
    }

    private void buildMovementTab(int leftX, int rightX, int colW, int totalW, int y) {
        addToggle(leftX, y, colW, "Всегда спринт", () -> ModConfig.alwaysSprintEnabled, () -> ModConfig.alwaysSprintEnabled = !ModConfig.alwaysSprintEnabled);
        addToggle(rightX, y, colW, "Прыжок без кд", () -> ModConfig.noJumpDelayEnabled, () -> ModConfig.noJumpDelayEnabled = !ModConfig.noJumpDelayEnabled);

        addToggle(leftX, y + 22, colW, "SafeWalk", () -> ModConfig.safeWalkEnabled, () -> ModConfig.safeWalkEnabled = !ModConfig.safeWalkEnabled);
        addToggle(rightX, y + 22, colW, "Быстр. присед", () -> ModConfig.fastSneakEnabled, () -> ModConfig.fastSneakEnabled = !ModConfig.fastSneakEnabled);

        addToggle(leftX, y + 44, colW, "Быстр. лестницы", () -> ModConfig.fastClimbEnabled, () -> ModConfig.fastClimbEnabled = !ModConfig.fastClimbEnabled);
        addToggle(rightX, y + 44, colW, "Контр. воздуха", () -> ModConfig.airStrafeEnabled, () -> ModConfig.airStrafeEnabled = !ModConfig.airStrafeEnabled);

        addToggle(leftX, y + 66, colW, "Паук (стены)", () -> ModConfig.spiderEnabled, () -> ModConfig.spiderEnabled = !ModConfig.spiderEnabled);
        addToggle(rightX, y + 66, colW, "Быстр. спуск", () -> ModConfig.reverseStepEnabled, () -> ModConfig.reverseStepEnabled = !ModConfig.reverseStepEnabled);

        addToggle(leftX, y + 88, totalW, "Паркур (автопрыжок с края)", () -> ModConfig.parkourEnabled, () -> ModConfig.parkourEnabled = !ModConfig.parkourEnabled);

        IntSlider stepSlider = new IntSlider(
                rightX, y + 112, colW, 20, 10, 20,
                () -> ModConfig.stepHeightTenths,
                v -> ModConfig.stepHeightTenths = v,
                v -> String.format("Шаг: %.1f бл.", v / 10.0)
        );
        stepSlider.active = ModConfig.stepEnabled;
        addToggleWithChild(leftX, y + 112, colW, "Авто-шаг (Step)", () -> ModConfig.stepEnabled, () -> ModConfig.stepEnabled = !ModConfig.stepEnabled, stepSlider);
        this.addRenderableWidget(stepSlider);

        IntSlider jumpSlider = new IntSlider(
                rightX, y + 134, colW, 20, 100, 250,
                () -> ModConfig.highJumpPercent,
                v -> ModConfig.highJumpPercent = v,
                v -> String.format("Прыжок: %.2fx", v / 100.0)
        );
        jumpSlider.active = ModConfig.highJumpEnabled;
        addToggleWithChild(leftX, y + 134, colW, "Высокий прыжок", () -> ModConfig.highJumpEnabled, () -> ModConfig.highJumpEnabled = !ModConfig.highJumpEnabled, jumpSlider);
        this.addRenderableWidget(jumpSlider);
    }

    private void buildFluidTab(int leftX, int rightX, int colW, int totalW, int y) {
        addToggle(leftX, y, colW, "Быстр. плавание", () -> ModConfig.autoFastSwimEnabled, () -> ModConfig.autoFastSwimEnabled = !ModConfig.autoFastSwimEnabled);
        addToggle(rightX, y, colW, "Быстр. погруж.", () -> ModConfig.fastSinkEnabled, () -> ModConfig.fastSinkEnabled = !ModConfig.fastSinkEnabled);

        addToggle(leftX, y + 24, colW, "Ходьба по воде", () -> ModConfig.jesusEnabled, () -> ModConfig.jesusEnabled = !ModConfig.jesusEnabled);
        addToggle(rightX, y + 24, colW, "Нет течения", () -> ModConfig.noFluidPushEnabled, () -> ModConfig.noFluidPushEnabled = !ModConfig.noFluidPushEnabled);

        IntSlider fluidSlider = new IntSlider(
                rightX, y + 48, colW, 20, 100, 300,
                () -> ModConfig.fluidSpeedPercent,
                v -> ModConfig.fluidSpeedPercent = v,
                v -> String.format("Скорость: %.1fx", v / 100.0)
        );
        fluidSlider.active = ModConfig.fluidSpeedEnabled;
        addToggleWithChild(leftX, y + 48, colW, "Ускор. в жидкостях", () -> ModConfig.fluidSpeedEnabled, () -> ModConfig.fluidSpeedEnabled = !ModConfig.fluidSpeedEnabled, fluidSlider);
        this.addRenderableWidget(fluidSlider);
    }

    private void buildDefenseTab(int leftX, int rightX, int colW, int totalW, int y) {
        addToggle(leftX, y, colW, "Нет голода", () -> ModConfig.noHungerEnabled, () -> ModConfig.noHungerEnabled = !ModConfig.noHungerEnabled);
        addToggle(rightX, y, colW, "Нет коллизии", () -> ModConfig.noCollisionEnabled, () -> ModConfig.noCollisionEnabled = !ModConfig.noCollisionEnabled);

        addToggle(leftX, y + 24, colW, "Без ур. падения", () -> ModConfig.noFallEnabled, () -> ModConfig.noFallEnabled = !ModConfig.noFallEnabled);
        addToggle(rightX, y + 24, colW, "NoSlow", () -> ModConfig.noSlowEnabled, () -> ModConfig.noSlowEnabled = !ModConfig.noSlowEnabled);

        addToggle(leftX, y + 48, colW, "Нет скольжения", () -> ModConfig.noSlipEnabled, () -> ModConfig.noSlipEnabled = !ModConfig.noSlipEnabled);
        addToggle(rightX, y + 48, colW, "Анти-АФК", () -> ModConfig.antiAfkEnabled, () -> ModConfig.antiAfkEnabled = !ModConfig.antiAfkEnabled);

        IntSlider velSlider = new IntSlider(
                rightX, y + 72, colW, 20, 0, 100,
                () -> ModConfig.velocityPercent,
                v -> ModConfig.velocityPercent = v,
                v -> "Откидывание: " + v + "%"
        );
        velSlider.active = ModConfig.antiVelocityEnabled;
        addToggleWithChild(leftX, y + 72, colW, "Анти-откид.", () -> ModConfig.antiVelocityEnabled, () -> ModConfig.antiVelocityEnabled = !ModConfig.antiVelocityEnabled, velSlider);
        this.addRenderableWidget(velSlider);
    }

    private void buildOtherTab(int leftX, int rightX, int colW, int totalW, int y) {
        IntSlider entSlider = new IntSlider(
                rightX, y, colW, 20, 100, 400,
                () -> ModConfig.entitySpeedPercent,
                v -> ModConfig.entitySpeedPercent = v,
                v -> String.format("Трансп.: %.1fx", v / 100.0)
        );
        entSlider.active = ModConfig.entitySpeedEnabled;
        addToggleWithChild(leftX, y, colW, "Скор. транспорта", () -> ModConfig.entitySpeedEnabled, () -> ModConfig.entitySpeedEnabled = !ModConfig.entitySpeedEnabled, entSlider);
        this.addRenderableWidget(entSlider);

        addToggle(leftX, y + 24, colW, "Шаг транспорта", () -> ModConfig.entityStepEnabled, () -> ModConfig.entityStepEnabled = !ModConfig.entityStepEnabled);
        addToggle(rightX, y + 24, colW, "Прыжок лошади", () -> ModConfig.maxHorseJumpEnabled, () -> ModConfig.maxHorseJumpEnabled = !ModConfig.maxHorseJumpEnabled);

        addToggle(leftX, y + 48, colW, "Полёт на лодке", () -> ModConfig.boatFlyEnabled, () -> ModConfig.boatFlyEnabled = !ModConfig.boatFlyEnabled);
        addToggle(rightX, y + 48, colW, "Мини-HUD", () -> ModConfig.hudEnabled, () -> ModConfig.hudEnabled = !ModConfig.hudEnabled);

        // Профили в 1 клик
        this.addRenderableWidget(Button.builder(Component.literal("Профиль: Стройка"), b -> {
            ModConfig.applyBuildPreset();
            ModConfig.save();
            this.rebuildWidgets();
        }).bounds(leftX, y + 82, colW, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("Профиль: Незер"), b -> {
            ModConfig.applyNetherPreset();
            ModConfig.save();
            this.rebuildWidgets();
        }).bounds(rightX, y + 82, colW, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("Профиль: Полёт"), b -> {
            ModConfig.applyTravelPreset();
            ModConfig.save();
            this.rebuildWidgets();
        }).bounds(leftX, y + 106, colW, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("§cВыкл всё (" + ModConfig.countActiveFeatures() + ")"), b -> {
            ModConfig.disableAll();
            ModConfig.save();
            this.rebuildWidgets();
        }).bounds(rightX, y + 106, colW, 20).build());
    }

    private void addToggle(int x, int y, int w, String label, BooleanSupplier getter, Runnable toggle) {
        addToggleWithChild(x, y, w, label, getter, toggle, null);
    }

    private void addToggleWithChild(
            int x, int y, int w, String label, BooleanSupplier getter, Runnable toggle, AbstractSliderButton child
    ) {
        this.addRenderableWidget(Button.builder(formatToggle(label, getter.getAsBoolean()), b -> {
            toggle.run();
            boolean now = getter.getAsBoolean();
            b.setMessage(formatToggle(label, now));
            if (child != null) {
                child.active = now;
            }
            ModConfig.save();
        }).bounds(x, y, w, 20).build());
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
                IntSupplier getter, IntConsumer setter, IntFunction<String> formatter
        ) {
            super(x, y, w, h, Component.empty(), (double) (ModConfig.clamp(getter.getAsInt(), min, max) - min) / (double) (max - min));
            this.min = min;
            this.max = max;
            this.getter = getter;
            this.setter = setter;
            this.formatter = formatter;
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
        private static final int MAX = ModConfig.MAX_FIREWORK_BPS;
        private static final int STEPS = MAX - MIN + 1;

        FireworkSpeedSlider(int x, int y, int w, int h) {
            super(x, y, w, h, Component.empty(), speedToSlider(ModConfig.maxFireworkSpeedBps));
            this.updateMessage();
        }

        @Override
        protected void updateMessage() {
            int bps = ModConfig.maxFireworkSpeedBps;
            String label;
            if (bps <= 0) {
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
            ModConfig.maxFireworkSpeedBps = sliderToSpeed(this.value);
        }

        private static double speedToSlider(int bps) {
            if (bps <= 0) return 1.0;
            int clamped = ModConfig.clamp(bps, MIN, MAX);
            return (double) (clamped - MIN) / (double) STEPS;
        }

        private static int sliderToSpeed(double sliderValue) {
            int raw = MIN + (int) Math.round(sliderValue * STEPS);
            return raw > MAX ? 0 : Math.max(MIN, raw);
        }
    }
}
