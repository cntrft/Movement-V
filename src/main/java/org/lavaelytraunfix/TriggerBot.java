package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.lavaelytraunfix.core.PostRotationExecutor;
import org.lavaelytraunfix.core.TickManager;

/**
 * TriggerBot (LiquidBounce 26.3 + Nurik):
 * Легитная автоатака строго по цели под прицелом игрока без изменения ротаций.
 * Поддерживает TPS-синк, режим «Только криты», проверку оружия и фильтр друзей.
 */
public final class TriggerBot {
    private static int ticksSinceAttack = 100;
    private static int lastSlot = -1;

    private TriggerBot() {}

    public static void reset() {
        ticksSinceAttack = 100;
        lastSlot = -1;
    }

    public static void toggle() {
        ModConfig.triggerBotEnabled = !ModConfig.triggerBotEnabled;
        if (!ModConfig.triggerBotEnabled) {
            reset();
        }
        ModConfig.save();
        ChatCommands.sendChat("§b[VVVariousTweaks] §fTriggerBot: " + (ModConfig.triggerBotEnabled ? "§aВКЛ" : "§7ВЫКЛ"));
    }

    public static void tick(LocalPlayer player) {
        if (player != null) {
            int curSlot = player.getInventory().getSelectedSlot();
            if (curSlot != lastSlot) {
                lastSlot = curSlot;
                ticksSinceAttack = 0;
            } else if (ticksSinceAttack < 1000) {
                ticksSinceAttack++;
            }
        }

        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.triggerBotEnabled
                || player == null
                || mc.level == null
                || mc.gameMode == null
                || mc.gui.screen() != null
                || !player.isAlive()
                || player.isSpectator()
                || LavaSpoofState.isActive()
                || AutoEat.isEatingNow()
                || BedrockBreaker.isActive()
                || CrystalAura.isActiveThisTick()
                || KillAura.currentTarget != null) {
            return;
        }

        if ((ModConfig.moveFixEnabled || !ModConfig.triggerBotMultitask) && player.isUsingItem()) {
            return;
        }
        if (ModConfig.triggerBotOnlyWeapon && !KillAura.isWeapon(player.getMainHandItem())) {
            return;
        }

        HitResult hr = mc.hitResult;
        if (!(hr instanceof EntityHitResult ehr)) {
            return;
        }
        Entity target = ehr.getEntity();
        if (!isValidTarget(player, target)) {
            return;
        }

        float reqCharge = ModConfig.clamp(ModConfig.triggerBotDelayPercent, 50, 100) / 100.0F;
        float charge = player.getAttackStrengthScale(0.5F);
        if (ModConfig.auraTpsSync && TickManager.hasData()) {
            float tps = Mth.clamp(TickManager.getTps(), 5.0F, 20.0F);
            float baseDelay = Math.max(1.0F, player.getCurrentItemAttackStrengthDelay());
            float synced = Mth.clamp((ticksSinceAttack + 0.5F) / (baseDelay * (20.0F / tps)), 0.0F, 1.0F);
            charge = Math.min(charge, synced);
        }
        if (charge < reqCharge) {
            return;
        }

        // Режим «Только криты»: если в прыжке/падении или на земле с возможностью прыгнуть — бьём на спаде
        if (ModConfig.triggerBotCritsOnly) {
            boolean inFluidOrLadder = player.isInWater() || player.isInLava() || player.onClimbable() || player.isFallFlying();
            if (!inFluidOrLadder) {
                boolean canCrit = !player.onGround() && player.fallDistance > 0.0F && player.getDeltaMovement().y < -0.05;
                if (!canCrit) {
                    return;
                }
            }
        }

        final Entity fTarget = target;
        PostRotationExecutor.schedule(() -> {
            Minecraft m = Minecraft.getInstance();
            LocalPlayer lp = m.player;
            MultiPlayerGameMode mgm = m.gameMode;
            if (!ModConfig.triggerBotEnabled || lp == null || mgm == null || !lp.isAlive()
                    || !fTarget.isAlive() || fTarget.isRemoved()) {
                return;
            }
            if (ModConfig.moveFixEnabled && (PostRotationExecutor.hasBlockActionThisTick() || PostRotationExecutor.hasEntityActionThisTick())) {
                return;
            }
            mgm.attack(lp, fTarget);
            lp.swing(InteractionHand.MAIN_HAND, lp.getMainHandItem().getAttackAnimation(), false);
            if (lp.connection != null) {
                lp.connection.send(ServerboundPunchPacket.INSTANCE);
            }
            PostRotationExecutor.markEntityAction();
            ticksSinceAttack = 0;
        });
    }

    private static boolean isValidTarget(LocalPlayer self, Entity e) {
        if (e == null || e == self || !e.isAlive() || e.isSpectator() || !(e instanceof LivingEntity)) {
            return false;
        }
        if (e instanceof Player p) {
            if (p.isCreative()) return false;
            if (ModConfig.friendProtectEnabled && ModConfig.isFriend(p.getScoreboardName())) {
                return false;
            }
            return ModConfig.triggerBotTargetMode != 2;
        }
        boolean hostile = e instanceof Enemy;
        return switch (ModConfig.triggerBotTargetMode) {
            case 1 -> false;      // Только игроки
            case 2 -> hostile;    // Только мобы
            case 3 -> true;       // Все
            default -> hostile;   // Игроки + враждебные мобы
        };
    }
}
