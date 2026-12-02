package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.item.component.KineticWeapon;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Optional;

/**
 * SpearKill / SpearBoost (из LiquidBounce 26.3 ModuleSpearKill + Nurik SpearBoost):
 * Использует нативную механику копья Minecraft 26.3 (DataComponents.KINETIC_WEAPON).
 * - При зарядке копья (ПКМ) и нажатии ЛКМ делает серию рывков к цели под прицелом и обратно.
 * - Режим SpearBoost: ускоряет игрока вперёд по взгляду при активном окне урона копья.
 */
public final class SpearKill {
    private static final ArrayDeque<Vec3> ATTACK_MOVEMENTS = new ArrayDeque<>();
    private static LivingEntity previewTarget = null;

    private SpearKill() {}

    public static void reset() {
        previewTarget = null;
        if (!ATTACK_MOVEMENTS.isEmpty()) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.player != null) {
                mc.player.setDeltaMovement(Vec3.ZERO);
            }
            ATTACK_MOVEMENTS.clear();
        }
    }

    public static void toggle() {
        ModConfig.spearKillEnabled = !ModConfig.spearKillEnabled;
        if (!ModConfig.spearKillEnabled) {
            reset();
        }
        ModConfig.save();
        ChatCommands.sendChat("§b[VVVariousTweaks] §fSpearKill: " + (ModConfig.spearKillEnabled ? "§aВКЛ" : "§7ВЫКЛ"));
    }

    public static boolean isSpear(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.has(DataComponents.KINETIC_WEAPON);
    }

    public static void tick(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.spearKillEnabled
                || ModConfig.antiMovedWronglyEnabled
                || player == null
                || mc.level == null
                || mc.gameMode == null
                || mc.options == null
                || !player.isAlive()
                || player.isSpectator()
                || LavaSpoofState.isActive()) {
            reset();
            return;
        }

        if (!player.isUsingItem() || !isSpear(player.getUseItem())) {
            reset();
            return;
        }

        KineticWeapon spear = player.getUseItem().get(DataComponents.KINETIC_WEAPON);
        if (spear == null) {
            reset();
            return;
        }

        int useTicks = player.getTicksUsingItem();
        int delayTicks = spear.delayTicks();
        int maxDuration = spear.computeDamageUseDuration();

        // Автоперезарядка, когда окно урона копья истекло
        if (mc.options.keyUse.isDown() && useTicks > maxDuration && ATTACK_MOVEMENTS.isEmpty()) {
            InteractionHand hand = player.getUsedItemHand();
            mc.gameMode.releaseUsingItem(player);
            mc.gameMode.useItem(player, hand);
            return;
        }

        if (useTicks < delayTicks) {
            ATTACK_MOVEMENTS.clear();
            return;
        }

        if (!ATTACK_MOVEMENTS.isEmpty()) {
            Vec3 next = ATTACK_MOVEMENTS.pollFirst();
            if (next != null) {
                player.setDeltaMovement(next);
            }
            return;
        }

        if (useTicks >= maxDuration) {
            return;
        }

        // Режим SpearBoost: плавный разгон вперёд по взгляду во время окна урона копья
        if (ModConfig.spearBoostMode && mc.options.keyAttack.isDown()) {
            double boostSpeed = ModConfig.clamp(ModConfig.spearMaxSpeedTenths, 20, 100) / 10.0 * 0.28;
            Vec3 look = player.getLookAngle().normalize();
            player.setDeltaMovement(look.scale(boostSpeed));
            return;
        }

        if (!mc.options.keyAttack.isDown()) {
            return;
        }

        double maxDist = ModConfig.clamp(ModConfig.spearMaxRange, 6, 120);
        TargetCandidate cand = findTarget(player, maxDist);
        if (cand == null) {
            previewTarget = null;
            return;
        }

        previewTarget = cand.entity;
        createAttackMovement(player, cand.entity, cand.distanceToDamage);
    }

    private static void createAttackMovement(LocalPlayer player, LivingEntity target, double distance) {
        double maxAllowedSpeed = ModConfig.clamp(ModConfig.spearMaxSpeedTenths, 20, 100) / 10.0;
        int ticks = Math.max(1, (int) Math.ceil(distance / maxAllowedSpeed));
        double velocity = distance / ticks;

        Vec3 targetVel = new Vec3(target.getX() - target.xo, target.getY() - target.yo, target.getZ() - target.zo);
        Vec3 predicted = target.position().add(targetVel.scale(ticks)).add(0.0, target.getBbHeight() * 0.5, 0.0);
        Vec3 delta = predicted.subtract(player.getEyePosition());
        Vec3 dir = delta.lengthSqr() > 1.0e-4 ? delta.normalize() : player.getLookAngle().normalize();

        Vec3 movement = dir.scale(velocity);
        Vec3 reverse = new Vec3(-movement.x, -movement.y + (player.onGround() ? 0.0 : 0.04), -movement.z);

        for (int i = 0; i < ticks; i++) {
            ATTACK_MOVEMENTS.addLast(movement);
        }
        for (int i = 0; i < ticks; i++) {
            ATTACK_MOVEMENTS.addLast(reverse);
        }
        ATTACK_MOVEMENTS.addLast(Vec3.ZERO);
    }

    private static TargetCandidate findTarget(LocalPlayer player, double maxDist) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 lookEnd = eye.add(look.scale(maxDist));

        double lungeTarget = 2.0;
        try {
            AttackRange ar = player.getAttackRangeWith(player.getUseItem());
            double maxR = ar.effectiveMaxRange(player) + Math.max(0.0, player.getDeltaMovement().dot(look));
            lungeTarget = (ar.effectiveMinRange(player) + maxR) * 0.5;
        } catch (Throwable ignored) {
        }

        AABB search = player.getBoundingBox().expandTowards(look.scale(maxDist)).inflate(player.getBbWidth() * 0.5 + 0.5);
        TargetCandidate best = null;
        double bestDistSq = Double.MAX_VALUE;

        for (Entity e : player.level().getEntities(player, search, ent -> ent instanceof LivingEntity && ent.isAlive() && !ent.isSpectator())) {
            LivingEntity le = (LivingEntity) e;
            if (le instanceof Player p && ModConfig.friendProtectEnabled && ModConfig.isFriend(p.getScoreboardName())) {
                continue;
            }
            Optional<Vec3> hitOpt = le.getBoundingBox().clip(eye, lookEnd);
            if (hitOpt.isEmpty()) continue;

            Vec3 hitPos = hitOpt.get();
            HitResult los = player.level().clip(new ClipContext(
                    eye, hitPos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
            ));
            if (los.getType() != HitResult.Type.MISS && los.getLocation().distanceToSqr(eye) < hitPos.distanceToSqr(eye) - 0.25) {
                continue;
            }

            double distToTarget = hitPos.distanceTo(eye);
            double distToDamage = Math.max(0.0, distToTarget - lungeTarget);
            if (distToDamage <= 0.1) continue;

            double dSq = distToDamage * distToDamage;
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = new TargetCandidate(le, distToDamage);
            }
        }
        return best;
    }

    private record TargetCandidate(LivingEntity entity, double distanceToDamage) {}
}
