package org.lavaelytraunfix.mixin;

import net.minecraft.client.renderer.SubmitNodeCollection;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(SubmitNodeCollection.class)
public abstract class NameTagFeatureRendererMixin {

    // В 26.3 прозрачный цвет ника сквозь стены (0x20FFFFFF = 553648127) задаётся в SubmitNodeCollection#submitNameTag
    @ModifyConstant(method = "submitNameTag", constant = @Constant(intValue = 553648127), require = 0)
    private int brightenSeeThroughNameTag(int originalColor) {
        return ModConfig.playerNamesEnabled ? -1 : originalColor;
    }
}
