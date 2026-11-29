package org.lavaelytraunfix.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.BlinkState;
import org.lavaelytraunfix.LavaSpoofState;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.MovementFeatures;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Locale;

@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {

    @Unique
    private int mv$silentSwapPrevSlot = -1;

    @Unique
    private boolean mv$stoppedSprintForCrit = false;

    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void beforeAttack(Player player, Entity target, CallbackInfo ci) {
        this.mv$silentSwapPrevSlot = -1;
        this.mv$stoppedSprintForCrit = false;

        if (ModConfig.friendProtectEnabled
                && target instanceof Player targetPlayer
                && targetPlayer != player
                && ModConfig.isFriend(targetPlayer.getScoreboardName())) {
            ci.cancel();
            return;
        }

        if (!(player instanceof LocalPlayer localPlayer)
                || !(target instanceof LivingEntity livingTarget)
                || target == localPlayer
                || !localPlayer.isAlive()) {
            return;
        }

        // 1. Silent Swap: Ломатель щитов -> Авто-добыча -> Свап на Breach/Огонь
        int currentSlot = localPlayer.getInventory().getSelectedSlot();
        int swapSlot = chooseSilentSwapSlot(localPlayer, livingTarget, currentSlot);
        if (swapSlot != -1 && swapSlot != currentSlot) {
            this.mv$silentSwapPrevSlot = currentSlot;
            localPlayer.getInventory().setSelectedSlot(swapSlot);
        }

        if (LavaSpoofState.isActive() || BlinkState.active) {
            return;
        }

        // 2. Mace Smash (пакетный удар булавой с ровной земли)
        boolean didMaceSmash = false;
        if (ModConfig.maceSmashEnabled
                && !ModConfig.antiMovedWronglyEnabled
                && localPlayer.getMainHandItem().is(Items.MACE)
                && !localPlayer.isFallFlying()
                && !localPlayer.isInWater()
                && !localPlayer.isInLava()
                && !localPlayer.onClimbable()
                && !localPlayer.isPassenger()
                && !localPlayer.getAbilities().flying) {
            didMaceSmash = performMaceSmashBurst(localPlayer);
        }

        // 3. Packet Criticals (криты с места без прыжка)
        if (!didMaceSmash
                && ModConfig.packetCriticalsEnabled
                && localPlayer.onGround()
                && localPlayer.getAttackStrengthScale(0.5F) > 0.9F
                && !localPlayer.isInWater()
                && !localPlayer.isInLava()
                && !localPlayer.onClimbable()
                && !localPlayer.isPassenger()
                && !localPlayer.getAbilities().flying
                && !localPlayer.isFallFlying()
                && !localPlayer.hasEffect(MobEffects.BLINDNESS)) {
            LavaSpoofState.sendingInternalPacket = true;
            try {
                if (localPlayer.isSprinting()) {
                    localPlayer.connection.send(new ServerboundPlayerCommandPacket(
                            localPlayer, ServerboundPlayerCommandPacket.Action.STOP_SPRINTING
                    ));
                    this.mv$stoppedSprintForCrit = true;
                }
                double x = localPlayer.getX();
                double y = localPlayer.getY();
                double z = localPlayer.getZ();
                localPlayer.connection.send(new ServerboundMovePlayerPacket.Pos(x, y + 0.0625, z, false, false));
                localPlayer.connection.send(new ServerboundMovePlayerPacket.Pos(x, y, z, false, false));
            } finally {
                LavaSpoofState.sendingInternalPacket = false;
            }
        }
    }

    @Inject(method = "attack", at = @At("TAIL"))
    private void afterAttack(Player player, Entity target, CallbackInfo ci) {
        if (!(player instanceof LocalPlayer localPlayer)) {
            this.mv$silentSwapPrevSlot = -1;
            this.mv$stoppedSprintForCrit = false;
            return;
        }

        if (this.mv$stoppedSprintForCrit) {
            this.mv$stoppedSprintForCrit = false;
            if (localPlayer.isSprinting() && !ModConfig.noHungerEnabled) {
                LavaSpoofState.sendingInternalPacket = true;
                try {
                    localPlayer.connection.send(new ServerboundPlayerCommandPacket(
                            localPlayer, ServerboundPlayerCommandPacket.Action.START_SPRINTING
                    ));
                } finally {
                    LavaSpoofState.sendingInternalPacket = false;
                }
            }
        }

        if (this.mv$silentSwapPrevSlot != -1) {
            int restore = this.mv$silentSwapPrevSlot;
            this.mv$silentSwapPrevSlot = -1;
            localPlayer.getInventory().setSelectedSlot(restore);
            localPlayer.connection.send(new ServerboundSetCarriedItemPacket(restore));
        }
    }

    @Unique
    private static boolean performMaceSmashBurst(LocalPlayer player) {
        int maxH = ModConfig.clamp(ModConfig.maceSmashHeight, 5, 19);
        AABB box = player.getBoundingBox();
        double clearH = 0.0;
        for (int h = 1; h <= maxH; h++) {
            if (!player.level().noCollision(player, box.move(0.0, h, 0.0))) {
                break;
            }
            clearH = h;
        }
        if (clearH < 3.0) {
            return false;
        }

        LavaSpoofState.sendingInternalPacket = true;
        try {
            int statusCount = clearH > 10.0 ? 3 : 1;
            for (int i = 0; i < statusCount; i++) {
                player.connection.send(new ServerboundMovePlayerPacket.StatusOnly(false, false));
            }
            double x = player.getX();
            double y = player.getY();
            double z = player.getZ();
            player.connection.send(new ServerboundMovePlayerPacket.Pos(x, y + clearH, z, false, false));
            player.connection.send(new ServerboundMovePlayerPacket.Pos(x, y, z, false, false));
            return true;
        } finally {
            LavaSpoofState.sendingInternalPacket = false;
        }
    }

    @Unique
    private static int chooseSilentSwapSlot(LocalPlayer player, LivingEntity target, int currentSlot) {
        ItemStack held = player.getMainHandItem();

        // 1. Ломатель щитов (приоритет, если цель блокирует щитом)
        if (ModConfig.shieldBreakerEnabled && target instanceof Player tp && tp.isBlocking()) {
            if (!held.is(ItemTags.AXES)) {
                for (int i = 0; i < 9; i++) {
                    if (player.getInventory().getItem(i).is(ItemTags.AXES)) {
                        return i;
                    }
                }
            }
            return -1;
        }

        // 2. Авто-добыча (при добивании мобов, если в руке не булава для Mace Smash)
        if (ModConfig.autoLootingEnabled
                && !(target instanceof Player)
                && !(ModConfig.maceSmashEnabled && held.is(Items.MACE))
                && target.getHealth() <= 14.0F) {
            int heldLooting = getEnchantLevel(held, "looting");
            int bestSlot = -1;
            int bestLvl = heldLooting;
            for (int i = 0; i < 9; i++) {
                int lvl = getEnchantLevel(player.getInventory().getItem(i), "looting");
                if (lvl > bestLvl) {
                    bestLvl = lvl;
                    bestSlot = i;
                }
            }
            if (bestSlot != -1) {
                return bestSlot;
            }
        }

        // 3. Свап на удар (Булава на Пробивание или меч на Заговор огня)
        if (ModConfig.breachSwapEnabled) {
            int heldBreach = held.is(Items.MACE) ? getEnchantLevel(held, "breach") : 0;
            int bestBreachSlot = -1;
            int bestBreachLvl = heldBreach;
            for (int i = 0; i < 9; i++) {
                ItemStack st = player.getInventory().getItem(i);
                if (st.is(Items.MACE)) {
                    int lvl = getEnchantLevel(st, "breach");
                    if (lvl > bestBreachLvl) {
                        bestBreachLvl = lvl;
                        bestBreachSlot = i;
                    }
                }
            }
            if (bestBreachSlot != -1) {
                return bestBreachSlot;
            }

            if (heldBreach == 0 && getEnchantLevel(held, "fire_aspect") == 0) {
                int bestFireSlot = -1;
                int bestFireLvl = 0;
                for (int i = 0; i < 9; i++) {
                    int lvl = getEnchantLevel(player.getInventory().getItem(i), "fire_aspect");
                    if (lvl > bestFireLvl) {
                        bestFireLvl = lvl;
                        bestFireSlot = i;
                    }
                }
                if (bestFireSlot != -1) {
                    return bestFireSlot;
                }
            }
        }

        return -1;
    }

    @Unique
    private static int getEnchantLevel(ItemStack stack, String enchantKeyword) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        ItemEnchantments enchants = stack.get(DataComponents.ENCHANTMENTS);
        if (enchants == null || enchants.isEmpty()) {
            return 0;
        }
        for (var entry : enchants.entrySet()) {
            if (entry.getKey().toString().toLowerCase(Locale.ROOT).contains(enchantKeyword)) {
                return entry.getIntValue();
            }
        }
        return 0;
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
