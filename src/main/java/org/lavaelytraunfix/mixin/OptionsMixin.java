package org.lavaelytraunfix.mixin;

import net.minecraft.client.CameraType;
import net.minecraft.client.Options;
import org.lavaelytraunfix.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Options.class)
public abstract class OptionsMixin {

    @ModifyVariable(method = "setCameraType", at = @At("HEAD"), argsOnly = true)
    private CameraType skipFrontThirdPerson(CameraType type) {
        if (ModConfig.skipFrontThirdPersonEnabled && type == CameraType.THIRD_PERSON_FRONT) {
            return CameraType.FIRST_PERSON;
        }
        return type;
    }
}
