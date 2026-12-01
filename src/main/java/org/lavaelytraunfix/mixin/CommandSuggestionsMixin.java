package org.lavaelytraunfix.mixin;

import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.suggestion.Suggestions;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.commands.SharedSuggestionProvider;
import org.lavaelytraunfix.ChatCommands;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.CompletableFuture;

@Mixin(value = CommandSuggestions.class, priority = 500)
public abstract class CommandSuggestionsMixin {

    @Shadow
    @Final
    private EditBox input;

    @Shadow
    private CompletableFuture<Suggestions> pendingSuggestions;

    @Shadow
    private ParseResults<SharedSuggestionProvider> currentParse;

    @Shadow
    private CommandSuggestions.SuggestionsList suggestions;

    @Shadow
    public abstract void showSuggestions(boolean narrateFirstSuggestion);

    @Inject(
            method = "updateCommandInfo",
            at = @At(value = "INVOKE", target = "Lcom/mojang/brigadier/StringReader;canRead()Z", remap = false),
            cancellable = true,
            require = 0
    )
    private void provideDotCommandSuggestions(CallbackInfo ci) {
        if (this.input == null) return;
        String val = this.input.getValue();
        if (val == null || !val.startsWith(".")) {
            return;
        }
        this.pendingSuggestions = ChatCommands.complete(val, this.input.getCursorPosition());
        this.pendingSuggestions.thenRun(() -> {
            if (this.pendingSuggestions != null && this.pendingSuggestions.isDone() && this.suggestions == null) {
                this.showSuggestions(false);
            }
        });
        this.currentParse = null;
        ci.cancel();
    }
}
