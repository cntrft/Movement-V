package org.lavaelytraunfix;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

public class ConfigScreen extends Screen {
    private final Screen parent;
    private Button speedButton;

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
                    if (this.speedButton != null) {
                        this.speedButton.active = ModConfig.uncapFireworkSpeed;
                    }
                    ModConfig.save();
                }).bounds(centerX - 125, y + 76, 250, 20).build()
        );

        this.speedButton = this.addRenderableWidget(
                Button.builder(getFireworkSpeedText(), button -> {
                    ModConfig.cycleMaxSpeed();
                    button.setMessage(getFireworkSpeedText());
                    ModConfig.save();
                }).bounds(centerX - 125, y + 100, 250, 20).build()
        );
        this.speedButton.active = ModConfig.uncapFireworkSpeed;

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
        return Component.literal("Ускорение фейерверков: " + onOff(ModConfig.uncapFireworkSpeed));
    }

    private static Component getFireworkSpeedText() {
        String value = ModConfig.maxFireworkSpeedBps <= 0
                ? "Без лимита"
                : ModConfig.maxFireworkSpeedBps + " бл/с";
        return Component.literal("Макс. скорость фейерверков: " + value);
    }

    private static Component getNoJumpDelayText() {
        return Component.literal("Без задержки прыжка: " + onOff(ModConfig.noJumpDelayEnabled));
    }

    private static String onOff(boolean enabled) {
        return enabled ? "ВКЛ" : "ВЫКЛ";
    }
}
