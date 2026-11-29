package org.lavaelytraunfix.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import org.lavaelytraunfix.FreeCameraState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Camera.class)
public abstract class CameraMixin {

    @ModifyVariable(method = "setRotation", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private float overrideFreeCameraYaw(float yRot) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options != null && FreeCameraState.isActiveFor(mc.getCameraEntity())) {
            return mc.options.getCameraType() == CameraType.THIRD_PERSON_FRONT
                    ? FreeCameraState.camYaw + 180.0F
                    : FreeCameraState.camYaw;
        }
        return yRot;
    }

    @ModifyVariable(method = "setRotation", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private float overrideFreeCameraPitch(float xRot) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options != null && FreeCameraState.isActiveFor(mc.getCameraEntity())) {
            return mc.options.getCameraType() == CameraType.THIRD_PERSON_FRONT
                    ? -FreeCameraState.camPitch
                    : FreeCameraState.camPitch;
        }
        return xRot;
    }
}
