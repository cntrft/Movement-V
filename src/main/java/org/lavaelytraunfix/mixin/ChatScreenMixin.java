package org.lavaelytraunfix.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import org.lavaelytraunfix.ChatCommands;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ChatScreen.class, priority = 500)
public abstract class ChatScreenMixin {

    @Inject(method = "handleChatInput", at = @At("HEAD"), cancellable = true, require = 0)
    private void interceptDotCommands(String chatText, boolean addToHistory, CallbackInfo ci) {
        if (chatText != null && ChatCommands.handle(chatText)) {
            if (addToHistory) {
                Minecraft mc = Minecraft.getInstance();
                if (mc != null && mc.gui != null && mc.gui.hud != null) {
                    mc.gui.hud.getChat().addRecentChat(chatText);
                }
            }
            ci.cancel();
        }
    }
}
