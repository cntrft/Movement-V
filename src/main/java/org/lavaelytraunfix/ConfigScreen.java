package org.lavaelytraunfix;

import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

public class ConfigScreen extends Screen {
    private final Screen parent;
    private FireworkSpeedSlider speedSlider;

    public ConfigScreen(Screen parent) {
        super(Component.literal("Movement V"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        int colW = 156;
        int leftX = centerX - colW - 3;
        int rightX = centerX + 3;
        int fullW = colW * 2 + 6;
        int y = Math.max(18, this.height / 2 - 74);

        // Ряд 1: Элитры в жидкостях
        this.addRenderableWidget(
                Button.builder(getLavaSpoofText(), button -> {
                    ModConfig.lavaSpoofEnabled = !ModConfig.lavaSpoofEnabled;
                    button.setMessage(getLavaSpoofText());
                    ModConfig.save();
                }).bounds(leftX, y, colW, 20).build()
        );

        this.addRenderableWidget(
                Button.builder(getSurfaceTakeoffText(), button -> {
                    ModConfig.surfaceTakeoffEnabled = !ModConfig.surfaceTakeoffEnabled;
                    button.setMessage(getSurfaceTakeoffText());
                    ModConfig.save();
                }).bounds(rightX, y, colW, 20).build()
        );

        // Ряд 2: Задержка подмены и NoJumpDelay
        this.addRenderableWidget(
                Button.builder(getHoldTicksText(), button -> {
                    ModConfig.cycleHoldTicks();
                    button.setMessage(getHoldTicksText());
                    ModConfig.save();
                }).bounds(leftX, y + 24, colW, 20).build()
        );

        this.addRenderableWidget(
                Button.builder(getNoJumpDelayText(), button -> {
                    ModConfig.noJumpDelayEnabled = !ModConfig.noJumpDelayEnabled;
                    button.setMessage(getNoJumpDelayText());
                    ModConfig.save();
                }).bounds(rightX, y + 24, colW, 20).build()
        );

        // Ряд 3: Всегда спринт и Нет голода
        this.addRenderableWidget(
                Button.builder(getAlwaysSprintText(), button -> {
                    ModConfig.alwaysSprintEnabled = !ModConfig.alwaysSprintEnabled;
                    button.setMessage(getAlwaysSprintText());
                    ModConfig.save();
                }).bounds(leftX, y + 48, colW, 20).build()
        );

        this.addRenderableWidget(
                Button.builder(getNoHungerText(), button -> {
                    ModConfig.noHungerEnabled = !ModConfig.noHungerEnabled;
                    button.setMessage(getNoHungerText());
                    ModConfig.save();
                }).bounds(rightX, y + 48, colW, 20).build()
        );

        // Ряд 4: Нет коллизии и Переключатель скорости ракет
        this.addRenderableWidget(
                Button.builder(getNoCollisionText(), button -> {
                    ModConfig.noCollisionEnabled = !ModConfig.noCollisionEnabled;
                    button.setMessage(getNoCollisionText());
                    ModConfig.save();
                }).bounds(leftX, y + 72, colW, 20).build()
        );

        this.addRenderableWidget(
                Button.builder(getFireworkToggleText(), button -> {
                    ModConfig.uncapFireworkSpeed = !ModConfig.uncapFireworkSpeed;
                    button.setMessage(getFireworkToggleText());
                    if (this.speedSlider != null) {
                        this.speedSlider.active = ModConfig.uncapFireworkSpeed;
                    }
                    ModConfig.save();
                }).bounds(rightX, y + 72, colW, 20).build()
        );

        // Ряд 5: Ползунок скорости фейерверков на всю ширину
        this.speedSlider = this.addRenderableWidget(
                new FireworkSpeedSlider(leftX, y + 98, fullW, 20)
        );
        this.speedSlider.active = ModConfig.uncapFireworkSpeed;

        // Ряд 6: Готово
        this.addRenderableWidget(
                Button.builder(CommonComponents.GUI_DONE, button -> this.onClose())
                        .bounds(centerX - 100, y + 128, 200, 20)
                        .build()
        );
    }

    @Override
    public void onClose() {
        ModConfig.save();
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        }
    }

    private static Component getLavaSpoofText() {
        return Component.literal("Взлёт в лаве: " + onOff(ModConfig.lavaSpoofEnabled));
    }

    private static Component getSurfaceTakeoffText() {
        return Component.literal("С воды/лавы: " + onOff(ModConfig.surfaceTakeoffEnabled));
    }

    private static Component getHoldTicksText() {
        return Component.literal("Задержка: " + ModConfig.holdTicks + " тик(а)");
    }

    private static Component getNoJumpDelayText() {
        return Component.literal("Прыжок без кд: " + onOff(ModConfig.noJumpDelayEnabled));
    }

    private static Component getAlwaysSprintText() {
        return Component.literal("Всегда спринт: " + onOff(ModConfig.alwaysSprintEnabled));
    }

    private static Component getNoHungerText() {
        return Component.literal("Нет голода: " + onOff(ModConfig.noHungerEnabled));
    }

    private static Component getNoCollisionText() {
        return Component.literal("Нет коллизии: " + onOff(ModConfig.noCollisionEnabled));
    }

    private static Component getFireworkToggleText() {
        return Component.literal("Скорость ракет: " + onOff(ModConfig.uncapFireworkSpeed));
    }

    private static String onOff(boolean enabled) {
        return enabled ? "ВКЛ" : "ВЫКЛ";
    }

    private static final class FireworkSpeedSlider extends AbstractSliderButton {
        private static final int MIN = ModConfig.MIN_FIREWORK_BPS;
        private static final int MAX = ModConfig.MAX_FIREWORK_BPS;
        private static final int STEPS = MAX - MIN + 1;

        FireworkSpeedSlider(int x, int y, int width, int height) {
            super(x, y, width, height, Component.empty(), speedToSlider(ModConfig.maxFireworkSpeedBps));
            this.updateMessage();
        }

        @Override
        protected void updateMessage() {
            int bps = ModConfig.maxFireworkSpeedBps;
            String label;
            if (bps <= 0) {
                label = "Скорость ракет: Без лимита";
            } else if (bps == 33) {
                label = "Скорость ракет: 33 бл/с (стандарт)";
            } else {
                label = "Скорость ракет: " + bps + " бл/с";
            }
            this.setMessage(Component.literal(label));
        }

        @Override
        protected void applyValue() {
            ModConfig.maxFireworkSpeedBps = sliderToSpeed(this.value);
        }

        private static double speedToSlider(int bps) {
            if (bps <= 0) {
                return 1.0;
            }
            int clamped = Math.max(MIN, Math.min(MAX, bps));
            return (double) (clamped - MIN) / (double) STEPS;
        }

        private static int sliderToSpeed(double sliderValue) {
            int raw = MIN + (int) Math.round(sliderValue * STEPS);
            return raw > MAX ? 0 : Math.max(MIN, raw);
        }
    }
}
