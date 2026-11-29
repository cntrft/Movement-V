package org.lavaelytraunfix.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.MovementFeatures;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {

    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void preventAttackingFriends(Player player, Entity target, CallbackInfo ci) {
        if (ModConfig.friendProtectEnabled
                && target instanceof Player targetPlayer
                && targetPlayer != player
                && ModConfig.isFriend(targetPlayer.getScoreboardName())) {
            ci.cancel();
        }
    }

    @Inject(method = "useItem", at = @At("HEAD"), cancellable = true)
    private void onUseFireworkInLiquid(
            Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir
    ) {
        if (LavaSpoofState.sendingInternalUseItem
                || !ModConfig.surfaceTakeoffEnabled
                || ModConfig.antiMovedWronglyEnabled
                || LavaSpoofState.isActive()
                || !(player instanceof LocalPlayer localPlayer)
                || localPlayer.isFallFlying()) {
            return;
        }

        if (!localPlayer.isInWater() && !localPlayer.isInLava()) {
            return;
        }
        if (!localPlayer.getItemInHand(hand).is(Items.FIREWORK_ROCKET)) {
            return;
        }

        if (!LavaSpoofState.hasUsableElytra(localPlayer) && ModConfig.autoElytraSwapEnabled) {
            MovementFeatures.equipElytraNow(localPlayer);
        }
        if (!LavaSpoofState.hasUsableElytra(localPlayer)) {
            return;
        }

        Vec3 surfacePos = LavaSpoofState.findSurfaceTakeoffPos(localPlayer);
        if (surfacePos != null) {
            LavaSpoofState.startSurfaceTakeoff(localPlayer.level(), surfacePos, hand);
            cir.setReturnValue(InteractionResult.CONSUME);
        }
    }
}
