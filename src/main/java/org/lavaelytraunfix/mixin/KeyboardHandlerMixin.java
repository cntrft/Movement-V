package org.lavaelytraunfix.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.lavaelytraunfix.core.BindManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {

    @Inject(method = "keyPress", at = @At("HEAD"), require = 0)
    private void onKeyPressEvent(long window, int action, KeyEvent keyEvent, CallbackInfo ci) {
        if (keyEvent == null) return;
        if (action == InputConstants.PRESS) {
            InputConstants.Key key = InputConstants.getKey(keyEvent);
            BindManager.onKeyPress(key, action);
        }
    }
}
