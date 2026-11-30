package org.lavaelytraunfix.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.lavaelytraunfix.core.BindManager;
import org.lavaelytraunfix.gui.GuiDraw;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {

    @Inject(method = "onButton", at = @At("HEAD"), require = 0)
    private void onMouseButtonEvent(long window, MouseButtonInfo buttonInfo, int action, CallbackInfo ci) {
        if (buttonInfo == null) return;
        int button = buttonInfo.button();
        if (action == InputConstants.PRESS) {
            GuiDraw.onMouseButton(button, true);
            BindManager.onMouseButton(button, action);
        } else if (action == InputConstants.RELEASE) {
            GuiDraw.onMouseButton(button, false);
        }
    }
}
