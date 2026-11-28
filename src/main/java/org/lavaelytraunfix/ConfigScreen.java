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
        super(Component.literal("LavaElytraUnfix"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        int y = Math.max(20, this.height / 2 - 90);

        this.addRenderableWidget(
                Button.builder(getLavaSpoofText(), button -> {
                    ModConfig.lavaSpoofEnabled = !ModConfig.lavaSpoofEnabled;
                    button.setMessage(getLavaSpoofText());
                    ModConfig.save();
                }).bounds(centerX - 125, y, 250, 20).build()
        );

        this.addRenderableWidget(
                Button.builder(getSurfaceTakeoffText(), button -> {
                    ModConfig.surfaceTakeoffEnabled = !ModConfig.surfaceTakeoffEnabled;
                    button.setMessage(getSurfaceTakeoffText());
                    ModConfig.save();
                }).bounds(centerX - 125, y + 24, 250, 20).build()
        );

        this.addRenderableWidget(
                Button.builder(getHoldTicksText(), button -> {
                    ModConfig.cycleHoldTicks();
                    button.setMessage(getHoldTicksText());
                    ModConfig.save();
                }).bounds(centerX - 125, y + 48, 250, 20).build()
        );

        this.addRenderableWidget(
                Button.builder(getFireworkToggleText(), button -> {
                    ModConfig.uncapFireworkSpeed = !ModConfig.uncapFireworkSpeed;
                    button.setMessage(getFireworkToggleText());
                    if (this.speedSlider != null) {
                        this.speedSlider.active = ModConfig.uncapFireworkSpeed;
                    }
                    ModConfig.save();
                }).bounds(centerX - 125, y + 76, 250, 20).build()
        );

        this.speedSlider = this.addRenderableWidget(
                new FireworkSpeedSlider(centerX - 125, y + 100, 250, 20)
        );
        this.speedSlider.active = ModConfig.uncapFireworkSpeed;

        this.addRenderableWidget(
                Button.builder(getNoJumpDelayText(), button -> {
                    ModConfig.noJumpDelayEnabled = !ModConfig.noJumpDelayEnabled;
                    button.setMessage(getNoJumpDelayText());
                    ModConfig.save();
                }).bounds(centerX - 125, y + 128, 250, 20).build()
        );

        this.addRenderableWidget(
                Button.builder(CommonComponents.GUI_DONE, button -> this.onClose())
                        .bounds(centerX - 100, y + 158, 200, 20)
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
        return Component.literal("Взлёт в лаве (VClip): " + onOff(ModConfig.lavaSpoofEnabled));
    }

    private static Component getSurfaceTakeoffText() {
        return Component.literal("Лёгкий взлёт с воды/лавы: " + onOff(ModConfig.surfaceTakeoffEnabled));
    }

    private static Component getHoldTicksText() {
        return Component.literal("Задержка подмены: " + ModConfig.holdTicks + " тик(а/ов)");
    }

    private static Component getFireworkToggleText() {
        return Component.literal("Своя скорость ракет: " + onOff(ModConfig.uncapFireworkSpeed));
    }

    private static Component getNoJumpDelayText() {
        return Component.literal("Без задержки прыжка: " + onOff(ModConfig.noJumpDelayEnabled));
    }

    private static String onOff(boolean enabled) {
        return enabled ? "ВКЛ" : "ВЫКЛ";
    }

    private static final class FireworkSpeedSlider extends AbstractSliderButton {
        private static final int MIN = ModConfig.MIN_FIREWORK_BPS;
        private static final int MAX = ModConfig.MAX_FIREWORK_BPS;
        // 5..100 + крайнее правое положение (101) = Без лимита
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
