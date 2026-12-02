package org.lavaelytraunfix.mixin;

import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;
import org.lavaelytraunfix.BetterTooltips;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

@Mixin(BundleItem.class)
public abstract class BundleItemMixin {

    @Inject(method = "getTooltipImage", at = @At("HEAD"), cancellable = true, require = 0)
    private void provideBundleTooltipImage(ItemStack stack, CallbackInfoReturnable<Optional<TooltipComponent>> cir) {
        Optional<TooltipComponent> custom = BetterTooltips.getCustomTooltipImage(stack);
        if (custom.isPresent()) {
            cir.setReturnValue(custom);
        }
    }
}
