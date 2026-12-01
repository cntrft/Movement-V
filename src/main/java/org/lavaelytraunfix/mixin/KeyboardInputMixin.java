package org.lavaelytraunfix.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import org.lavaelytraunfix.AutoWindCharge;
import org.lavaelytraunfix.GrimModules;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.SnapTap;
import org.lavaelytraunfix.core.SprintController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin {

    @ModifyExpressionValue(
            method = "tick",
            at = @At(value = "NEW", target = "(ZZZZZZZ)Lnet/minecraft/world/entity/player/Input;"),
            require = 0
    )
    private Input modifyKeyboardInput(Input original) {
        Input res = SnapTap.apply(original);
        res = SprintController.modifyInput(res);
        if (res != null && ModConfig.autoWalkEnabled && Minecraft.getInstance().gui.screen() == null && !res.forward() && !res.backward()) {
            res = new Input(true, res.backward(), res.left(), res.right(), res.jump(), res.shift(), res.sprint());
        }
        if (res != null) {
            boolean forceJump = GrimModules.consumeGrimNoFallJump()
                    || GrimModules.consumeJumpReset(Minecraft.getInstance().player);
            if (AutoWindCharge.shouldHoldJump() && res.jump()) {
                res = new Input(
                        res.forward(), res.backward(), res.left(), res.right(),
                        false, res.shift(), res.sprint()
                );
            } else if (forceJump && !res.jump()) {
                res = new Input(
                        res.forward(), res.backward(), res.left(), res.right(),
                        true, res.shift(), res.sprint()
                );
            }
        }
        return res;
    }
}
