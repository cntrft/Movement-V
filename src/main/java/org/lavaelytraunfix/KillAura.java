package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ShulkerBullet;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.PostRotationExecutor;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;
import org.lavaelytraunfix.core.SlotManager;
import org.lavaelytraunfix.core.SprintController;
import org.lavaelytraunfix.core.TickManager;

public final class KillAura {
    public static final String ROT_OWNER = "KillAura";
    public static Entity currentTarget = null;
    private static int ticksSinceAttack = 100;
    private static int smartCritWaitTicks = 0;
    private static int lastTrackedSlot = -1;

    private KillAura() {}

    public static void reset() {
        currentTarget = null;
        ticksSinceAttack = 100;
        smartCritWaitTicks = 0;
        lastTrackedSlot = -1;
        RotationManager.clearOwner(ROT_OWNER);
    }

    public static void toggle() {
        ModConfig.auraEnabled = !ModConfig.auraEnabled;
        if (!ModConfig.auraEnabled) {
            reset();
        }
        ModConfig.save();
        ChatCommands.sendChat("§b[VVVariousTweaks] §fKillAura: " + (ModConfig.auraEnabled ? "§aВКЛ" : "§7ВЫКЛ"));
    }

    public static void tick(LocalPlayer player) {
        if (player != null) {
            int curSlot = player.getInventory().getSelectedSlot();
            if (curSlot != lastTrackedSlot) {
                lastTrackedSlot = curSlot;
                ticksSinceAttack = 0;
            } else if (ticksSinceAttack < 1000) {
                ticksSinceAttack++;
            }
        }
        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.auraEnabled
                || player == null
                || mc.level == null
                || mc.gameMode == null
                || !player.isAlive()
                || player.isSpectator()
                || LavaSpoofState.isActive()) {
            reset();
            return;
        }

        if (!SetbackTracker.hasPassed(220L)) {
            currentTarget = null;
            return;
        }
        if (AutoEat.isEatingNow()) {
            currentTarget = null;
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }
        if (BedrockBreaker.isActive() || AutoXP.isActiveNow() || CrystalAura.isActiveThisTick()) {
            currentTarget = null;
            return;
        }

        if (player.isUsingItem() && player.getUseItem() == player.getMainHandItem()) {
            currentTarget = null;
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }
        if (!ModConfig.auraMultitask && player.isUsingItem()) {
            currentTarget = null;
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        ItemStack held = player.getMainHandItem();
        if (ModConfig.auraSwapMode == 1 && !isWeapon(held)) {
            currentTarget = null;
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        double range = ModConfig.clamp(ModConfig.auraRangeTenths, 10, 60) / 10.0;

        Entity target = findBestTarget(player, range);
        if (target == null) {
            currentTarget = null;
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }
        currentTarget = target;

        boolean skipCooldown = target instanceof ShulkerBullet;
        float requiredCharge = ModConfig.clamp(ModConfig.auraDelayPercent, 0, 100) / 100.0F;
        float currentCharge = player.getAttackStrengthScale(0.5F);
        if (ModConfig.auraTpsSync && TickManager.hasData()) {
            float tps = Mth.clamp(TickManager.getTps(), 5.0F, 20.0F);
            float baseDelay = Math.max(1.0F, player.getCurrentItemAttackStrengthDelay());
            float syncedDelay = baseDelay * (20.0F / tps);
            float syncedCharge = Mth.clamp((ticksSinceAttack + 0.5F) / syncedDelay, 0.0F, 1.0F);
            currentCharge = Math.min(currentCharge, syncedCharge);
        }

        Vec3 eyePos = getBestEyePos(player, target);
        Vec3 aimPoint = RotationManager.clampPointToBox(eyePos, target.getBoundingBox());
        if (eyePos.distanceTo(aimPoint) > range) {
            currentTarget = null;
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        float targetYaw = RotationManager.getYawTo(eyePos, aimPoint);
        float targetPitch = RotationManager.getPitchTo(eyePos, aimPoint);

        int rotMode = ModConfig.auraRotateMode; // 0=Silent, 1=Hold, 2=None
        boolean readyToRotate = skipCooldown
                || rotMode == 1
                || currentCharge >= Math.max(0.0F, requiredCharge - 0.18F);

        if (rotMode != 2 && readyToRotate) {
            int hold = (rotMode == 1) ? 4 : 2;
            RotationManager.request(ROT_OWNER, RotationManager.PRIO_AURA, targetYaw, targetPitch, hold, false);
        }

        if (!skipCooldown && currentCharge < requiredCharge) {
            smartCritWaitTicks = 0;
            return;
        }

        // Smart Crits: если игрок в прыжке и ещё набирает высоту — ждём до 6 тиков до спада для крита
        if (ModConfig.auraSmartCrits && !skipCooldown && !player.onGround()
                && !player.isInWater() && !player.isInLava()
                && !player.onClimbable() && !player.isFallFlying()
                && !player.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS)) {
            boolean risingOrApex = player.fallDistance <= 0.0F && player.getDeltaMovement().y > -0.05;
            if (risingOrApex && smartCritWaitTicks < 6) {
                smartCritWaitTicks++;
                return;
            }
        }
        smartCritWaitTicks = 0;

        if (rotMode == 2) {
            executeAttack(player, mc.gameMode, target);
            return;
        }

        // PostRotationExecutor: атакуем в ЭТОМ же тике сразу ПОСЛЕ отправки пакета с новым поворотом
        final Entity attackTarget = target;
        final double attackRange = range;
        PostRotationExecutor.schedulePriority(() -> {
            Minecraft m = Minecraft.getInstance();
            LocalPlayer lp = m.player;
            MultiPlayerGameMode gm = m.gameMode;
            if (!ModConfig.auraEnabled || lp == null || gm == null || !lp.isAlive()
                    || !attackTarget.isAlive() || attackTarget.isRemoved()) {
                return;
            }
            Vec3 postEye = getBestEyePos(lp, attackTarget);
            if (postEye.distanceTo(RotationManager.clampPointToBox(postEye, attackTarget.getBoundingBox())) > attackRange + 0.05) {
                return;
            }
            if (!RotationManager.isServerAimedAtBox(postEye, attackTarget.getBoundingBox(), attackRange)) {
                return;
            }
            executeAttack(lp, gm, attackTarget);
        });
    }

    private static void executeAttack(LocalPlayer player, MultiPlayerGameMode gm, Entity target) {
        boolean wasSprinting = player.isSprinting();
        boolean acquiredSilent = false;
        try {
            if (ModConfig.auraSwapMode == 2 || ModConfig.auraSwapMode == 3) {
                int weaponSlot = findBestWeaponSlot(player);
                if (weaponSlot != -1) {
                    if (ModConfig.auraSwapMode == 3) {
                        acquiredSilent = SlotManager.acquireSilent(player, ROT_OWNER, weaponSlot);
                    } else {
                        SlotManager.selectNormal(player, ROT_OWNER, weaponSlot);
                    }
                }
            }

            gm.attack(player, target);
            ticksSinceAttack = 0;
            if (ModConfig.auraSwing) {
                player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
            }
            // Легитный W-tap ПОСЛЕ удара: текущий удар проходит со спринт-откидом, а спринт сбрасывается для следующего комбо-удара
            if (ModConfig.auraSprintMode == 1 && wasSprinting) {
                SprintController.requestAttackSprintStop(player, true);
            }
        } finally {
            if (acquiredSilent) {
                SlotManager.release(player);
            }
        }
    }

    private static Entity findBestTarget(LocalPlayer player, double range) {
        double maxDistSq = (range + 0.4) * (range + 0.4);
        Entity best = null;
        double bestScore = Double.MAX_VALUE;
        Vec3 eye = player.getEyePosition();

        AABB searchBox = player.getBoundingBox().inflate(range + 1.5);
        for (Entity e : player.level().getEntities(player, searchBox, ent -> ent != null && ent.isAlive() && !ent.isSpectator())) {
            if (!isAllowedTarget(e)) {
                continue;
            }
            Vec3 closest = RotationManager.clampPointToBox(eye, e.getBoundingBox());
            double dSq = eye.distanceToSqr(closest);
            if (dSq > maxDistSq) {
                continue;
            }

            if (!ModConfig.auraThroughWalls && !canSeePoint(player, eye, closest)) {
                continue;
            }

            double score = switch (ModConfig.auraSortMode) {
                case 1 -> (e instanceof LivingEntity le) ? (le.getHealth() + le.getAbsorptionAmount()) : 0.0;
                case 2 -> {
                    float yawDiff = Math.abs(Mth.wrapDegrees(RotationManager.getYawTo(eye, closest) - player.getYRot()));
                    float pitchDiff = Math.abs(RotationManager.getPitchTo(eye, closest) - player.getXRot());
                    yield yawDiff + pitchDiff;
                }
                default -> dSq;
            };

            if (score < bestScore) {
                bestScore = score;
                best = e;
            }
        }
        return best;
    }

    private static boolean canSeePoint(LocalPlayer player, Vec3 eye, Vec3 point) {
        HitResult hit = player.level().clip(new ClipContext(
                eye, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
        ));
        return hit.getType() == HitResult.Type.MISS
                || hit.getLocation().distanceToSqr(point) < 0.25;
    }

    private static boolean isAllowedTarget(Entity e) {
        if (e instanceof ShulkerBullet) {
            return true;
        }
        if (!(e instanceof LivingEntity)) {
            return false;
        }
        if (e instanceof Player p) {
            if (ModConfig.friendProtectEnabled && ModConfig.isFriend(p.getScoreboardName())) {
                return false;
            }
            return ModConfig.auraTargetMode != 2;
        }
        boolean hostile = e instanceof Enemy;
        return switch (ModConfig.auraTargetMode) {
            case 1 -> false;
            case 2 -> hostile;
            case 3 -> true;
            default -> hostile;
        };
    }

    private static Vec3 getBestEyePos(LocalPlayer player, Entity target) {
        if (!ModConfig.auraStanceAbuse) {
            return player.getEyePosition();
        }
        double[] heights = {1.62, 1.27, 0.40};
        Vec3 base = player.position();
        Vec3 bestEye = player.getEyePosition();
        double bestDistSq = Double.MAX_VALUE;
        AABB box = target.getBoundingBox();
        for (double h : heights) {
            Vec3 cand = base.add(0.0, h, 0.0);
            double dSq = cand.distanceToSqr(RotationManager.clampPointToBox(cand, box));
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                bestEye = cand;
            }
        }
        return bestEye;
    }

    public static boolean isWeapon(ItemStack st) {
        if (st == null || st.isEmpty()) return false;
        return st.is(ItemTags.SWORDS)
                || st.is(ItemTags.AXES)
                || st.is(Items.MACE)
                || st.is(Items.TRIDENT);
    }

    public static int findBestWeaponSlot(LocalPlayer player) {
        int bestSlot = -1;
        int bestScore = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.getInventory().getItem(i);
            int score = weaponScore(st);
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    private static int weaponScore(ItemStack st) {
        if (st == null || st.isEmpty()) return 0;
        if (st.is(Items.NETHERITE_SWORD)) return 100;
        if (st.is(Items.DIAMOND_SWORD)) return 90;
        if (st.is(Items.MACE)) return 85;
        if (st.is(Items.IRON_SWORD)) return 75;
        if (st.is(Items.NETHERITE_AXE)) return 70;
        if (st.is(Items.DIAMOND_AXE)) return 65;
        if (st.is(Items.TRIDENT)) return 60;
        if (st.is(ItemTags.SWORDS)) return 50;
        if (st.is(ItemTags.AXES)) return 40;
        return 0;
    }
}
