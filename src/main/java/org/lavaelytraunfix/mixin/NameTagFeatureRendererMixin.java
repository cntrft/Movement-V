package org.lavaelytraunfix.mixin;

import net.minecraft.client.renderer.feature.NameTagFeatureRenderer;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(NameTagFeatureRenderer.class)
public abstract class NameTagFeatureRendererMixin {

    // Заменяем тёмный полупрозрачный цвет (0x20FFFFFF = 553648127) на яркий белый (-1)
    @ModifyConstant(method = "render", constant = @Constant(intValue = 553648127), require = 0)
    private int brightenSeeThroughNameTag(int originalColor) {
        return ModConfig.playerNamesEnabled ? -1 : originalColor;
    }
}
