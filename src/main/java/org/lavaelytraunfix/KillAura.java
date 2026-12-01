package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.piglin.PiglinBrute;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ShulkerBullet;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.PostRotationExecutor;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;
import org.lavaelytraunfix.core.SlotManager;
import org.lavaelytraunfix.core.SprintController;
import org.lavaelytraunfix.core.TickManager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * KillAura 4.7.1 (Meteor 26.3 + LiquidBounce 26.3 + Epsilon):
 * - Post-Travel дорасчёт угла от финальных координат глаз (убирает промахи при стрейфе и прыжках)
 * - Строгий Raycast по реальному хитбоксу цели перед ударом (никаких взмахов в пустоту)
 * - Динамическое окно пре-поворота в режиме Silent (успевает довернуться даже на 180°)
 * - Нативная поддержка 26.3 DataComponents.PIERCING_WEAPON (копьё) и getAttackAnimation()
 * - Мульти-цель 1..5, фильтры нейтралов/питомцев/имён/детёнышей/невидимых/щита, FOV, WallRange, OnHit, Auto-Unblock
 */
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

        // Автопаузы: элитры / открытый GUI
        if ((ModConfig.auraPauseElytra && player.isFallFlying())
                || (ModConfig.auraPauseGui && mc.gui != null && mc.gui.screen() != null)) {
            currentTarget = null;
            RotationManager.clearOwner(ROT_OWNER);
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

        boolean usingShieldForUnblock = ModConfig.auraAutoUnblock && player.isBlocking();
        if (!usingShieldForUnblock) {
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
        }

        ItemStack held = player.getMainHandItem();
        if (ModConfig.auraSwapMode == 1 && !isWeapon(held)) {
            currentTarget = null;
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        double range = ModConfig.clamp(ModConfig.auraRangeTenths, 10, 60) / 10.0;
        double wallRange = ModConfig.clamp(ModConfig.auraWallRangeTenths, 0, 45) / 10.0;
        int maxTargets = ModConfig.clamp(ModConfig.auraMaxTargets, 1, 5);

        List<Candidate> targets = findBestTargets(player, range, wallRange, maxTargets);
        if (targets.isEmpty()) {
            currentTarget = null;
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        Candidate primary = targets.get(0);
        currentTarget = primary.entity;

        boolean skipCooldown = primary.entity instanceof ShulkerBullet;
        float requiredCharge = ModConfig.clamp(ModConfig.auraDelayPercent, 0, 100) / 100.0F;
        float baseDelayTicks = Math.max(1.0F, player.getCurrentItemAttackStrengthDelay());
        float currentCharge = player.getAttackStrengthScale(0.5F);
        if (ModConfig.auraTpsSync && TickManager.hasData()) {
            float tps = Mth.clamp(TickManager.getTps(), 5.0F, 20.0F);
            float syncedDelay = baseDelayTicks * (20.0F / tps);
            float syncedCharge = Mth.clamp((ticksSinceAttack + 0.5F) / syncedDelay, 0.0F, 1.0F);
            currentCharge = Math.min(currentCharge, syncedCharge);
        }

        boolean chargeReady = skipCooldown || currentCharge >= requiredCharge;

        // Smart Crits: если игрок в прыжке и ещё набирает высоту — ждём до 6 тиков до спада для крита
        boolean waitingSmartCrit = false;
        if (chargeReady
                && ModConfig.auraSmartCrits
                && !skipCooldown
                && !player.onGround()
                && !player.isInWater()
                && !player.isInLava()
                && !player.onClimbable()
                && !player.isFallFlying()
                && !player.hasEffect(MobEffects.BLINDNESS)) {
            boolean risingOrApex = player.fallDistance <= 0.0F && player.getDeltaMovement().y > -0.05;
            if (risingOrApex && smartCritWaitTicks < 6) {
                smartCritWaitTicks++;
                waitingSmartCrit = true;
            }
        }
        if (!waitingSmartCrit) {
            smartCritWaitTicks = 0;
        }

        int rotMode = ModConfig.clamp(ModConfig.auraRotateMode, 0, 3); // 0=Silent, 1=Hold, 2=None, 3=OnHit
        boolean willAttackThisTick = chargeReady && !waitingSmartCrit;

        float rawYaw = RotationManager.getYawTo(primary.eye, primary.aimPoint);
        float rawPitch = RotationManager.getPitchTo(primary.eye, primary.aimPoint);

        // Динамическое окно пре-поворота для Silent: начинаем поворачиваться заранее, чтобы успеть до удара
        boolean silentPreRotate = false;
        if (rotMode == 0) {
            float yawNeed = Math.abs(Mth.wrapDegrees(rawYaw - RotationManager.getLastSentYaw()));
            float pitchNeed = Math.abs(rawPitch - RotationManager.getLastSentPitch());
            float maxStep = Math.max(12.0F, RotationManager.getEffectiveMaxStep());
            int ticksToTurn = (int) Math.ceil(Math.max(yawNeed, pitchNeed) / maxStep);
            float ticksUntilReady = Math.max(0.0F, (requiredCharge - currentCharge) * baseDelayTicks);
            silentPreRotate = skipCooldown || willAttackThisTick || ticksUntilReady <= Math.max(2, ticksToTurn + 1);
        }

        boolean readyToRotate = switch (rotMode) {
            case 1 -> true; // Hold: держим прицел постоянно
            case 2 -> false; // None: без поворотов
            case 3 -> willAttackThisTick; // OnHit: поворачиваемся строго в тик удара
            default -> silentPreRotate; // Silent (динамический пре-поворот)
        };

        final Entity primaryEntity = primary.entity;
        final double attackRange = range;
        final double attackWallRange = wallRange;

        if (readyToRotate) {
            float aimYaw;
            float aimPitch;
            if (RotationManager.isDeadzoneHolding(player, primary.eye, primary.realBox, attackRange, attackWallRange)) {
                aimYaw = RotationManager.getLastSentYaw();
                aimPitch = RotationManager.getLastSentPitch();
            } else {
                aimYaw = rawYaw;
                aimPitch = rawPitch;
            }
            int hold = (rotMode == 1) ? 4 : (rotMode == 3 ? 1 : 2);

            // Post-Travel дорасчёт угла от финальных координат глаз ПОСЛЕ travel() и ПЕРЕД sendPosition()
            RotationManager.request(ROT_OWNER, RotationManager.PRIO_AURA, aimYaw, aimPitch, hold, false, lp -> {
                if (!primaryEntity.isAlive() || primaryEntity.isRemoved()) return null;
                Vec3 postEye = getBestEyePos(lp, primaryEntity);
                AABB realBox = primaryEntity.getBoundingBox();
                if (RotationManager.isDeadzoneHolding(lp, postEye, realBox, attackRange, attackWallRange)) {
                    return new float[]{RotationManager.getLastSentYaw(), RotationManager.getLastSentPitch()};
                }
                Vec3 postAim = computeAimPointForEntity(lp, postEye, primaryEntity, attackRange, attackWallRange);
                if (postAim == null) return null;
                return new float[]{
                        RotationManager.getYawTo(postEye, postAim),
                        RotationManager.getPitchTo(postEye, postAim)
                };
            });
        } else if (rotMode == 3) {
            RotationManager.clearOwner(ROT_OWNER);
        }

        if (!willAttackThisTick) {
            return;
        }

        List<Entity> attackList = new ArrayList<>(targets.size());
        for (Candidate c : targets) {
            attackList.add(c.entity);
        }

        if (rotMode == 2) {
            executeMultiAttack(player, mc.gameMode, attackList, attackRange, attackWallRange);
            return;
        }

        // PostRotationExecutor: атакуем в ЭТОМ же тике сразу ПОСЛЕ отправки пакета с точным post-travel углом
        PostRotationExecutor.schedulePriority(() -> {
            Minecraft m = Minecraft.getInstance();
            LocalPlayer lp = m.player;
            MultiPlayerGameMode gm = m.gameMode;
            if (!ModConfig.auraEnabled || lp == null || gm == null || !lp.isAlive()) {
                return;
            }
            if (!primaryEntity.isAlive() || primaryEntity.isRemoved()) {
                return;
            }
            Vec3 postEye = getBestEyePos(lp, primaryEntity);
            // Строгий Raycast по РЕАЛЬНОМУ хитбоксу главной цели (никаких взмахов в пустоту!)
            if (!RotationManager.isServerAimedAtEntity(lp, postEye, primaryEntity, attackRange, attackWallRange)) {
                return;
            }
            executeMultiAttack(lp, gm, attackList, attackRange, attackWallRange);
        });
    }

    private static void executeMultiAttack(
            LocalPlayer player, MultiPlayerGameMode gm, List<Entity> targets, double range, double wallRange
    ) {
        if (targets.isEmpty()) return;

        // Auto-Unblock: в 26.3 с поднятым щитом атака не проходит — опускаем его ровно на тик удара
        if (ModConfig.auraAutoUnblock && player.isBlocking()) {
            gm.releaseUsingItem(player);
        }

        boolean needAxeBreak = false;
        if (ModConfig.auraShieldMode == 2) {
            for (Entity t : targets) {
                if (t instanceof Player tp && tp.isBlocking()) {
                    needAxeBreak = true;
                    break;
                }
            }
        }

        boolean wasSprinting = player.isSprinting();
        boolean acquiredSilent = false;
        try {
            if (needAxeBreak && !player.getMainHandItem().is(ItemTags.AXES)) {
                int axeSlot = findBestAxeSlot(player);
                if (axeSlot != -1) {
                    acquiredSilent = SlotManager.acquireSilent(player, ROT_OWNER, axeSlot);
                }
            } else if (ModConfig.auraSwapMode == 2 || ModConfig.auraSwapMode == 3) {
                int weaponSlot = findBestWeaponSlot(player);
                if (weaponSlot != -1) {
                    if (ModConfig.auraSwapMode == 3) {
                        acquiredSilent = SlotManager.acquireSilent(player, ROT_OWNER, weaponSlot);
                    } else {
                        SlotManager.selectNormal(player, ROT_OWNER, weaponSlot);
                    }
                }
            }

            ItemStack activeWeapon = player.getMainHandItem();
            var piercingWeapon = activeWeapon.get(DataComponents.PIERCING_WEAPON);
            boolean hitAny = false;

            if (piercingWeapon != null && !player.isSpectator()) {
                // Нативная 26.3 атака для копья (DataComponents.PIERCING_WEAPON)
                gm.piercingAttack(activeWeapon.getAttackAnimation(), piercingWeapon);
                hitAny = true;
            } else {
                for (Entity target : targets) {
                    if (target == null || !target.isAlive() || target.isRemoved()) continue;
                    // Пост-проверка реальной дистанции для каждой цели в списке (актуально при maxTargets > 1)
                    Vec3 eye = getBestEyePos(player, target);
                    Vec3 closest = RotationManager.clampPointToBox(eye, target.getBoundingBox());
                    if (eye.distanceTo(closest) > range + 0.02) continue;
                    if (wallRange <= 0.0 && !RotationManager.canSeePoint(player, eye, closest)
                            && RotationManager.findBestAimPoint(player, eye, target.getBoundingBox(), range, 0.0) == null) {
                        continue;
                    }
                    gm.attack(player, target);
                    hitAny = true;
                    if (ModConfig.auraSwing) {
                        player.swing(InteractionHand.MAIN_HAND, activeWeapon.getAttackAnimation(), false);
                    }
                }
            }

            if (hitAny) {
                ticksSinceAttack = 0;
                // Легитный W-tap ПОСЛЕ удара: текущий удар проходит со спринт-откидом, а спринт сбрасывается для комбо
                if (ModConfig.auraSprintMode == 1 && wasSprinting) {
                    SprintController.requestAttackSprintStop(player, true);
                }
            }
        } finally {
            if (acquiredSilent) {
                SlotManager.release(player);
            }
        }
    }

    /**
     * Выбирает точку наведения: проверяет реальный хитбокс на reach и видимость,
     * затем (при включённом Lead Aim) мягко смещает прицел по вектору движения цели в пределах хитбокса.
     */
    private static Vec3 computeAimPointForEntity(
            LocalPlayer player, Vec3 eye, Entity target, double range, double wallRange
    ) {
        AABB realBox = target.getBoundingBox();
        Vec3 baseAim = RotationManager.findBestAimPoint(player, eye, realBox, range, wallRange);
        if (baseAim == null) {
            return null;
        }
        if (ModConfig.rotLeadAim) {
            AABB predBox = RotationManager.predictTargetBox(target, true);
            if (predBox != realBox) {
                Vec3 predAim = RotationManager.findBestAimPoint(player, eye, predBox, range, wallRange);
                // Применяем упреждение только если оно не уводит прицел за пределы реального хитбокса
                if (predAim != null && realBox.inflate(0.05).contains(predAim)) {
                    return predAim;
                }
            }
        }
        return baseAim;
    }

    private static List<Candidate> findBestTargets(
            LocalPlayer player, double range, double wallRange, int maxTargets
    ) {
        List<Candidate> list = new ArrayList<>();
        AABB searchBox = player.getBoundingBox().inflate(range + 1.5);
        int fov = ModConfig.clamp(ModConfig.auraFov, 30, 360);

        for (Entity e : player.level().getEntities(player, searchBox,
                ent -> ent != null && ent.isAlive() && !ent.isSpectator())) {
            if (!isAllowedTarget(player, e)) {
                continue;
            }
            Vec3 eye = getBestEyePos(player, e);
            AABB realBox = e.getBoundingBox();
            // Строгий фильтр дистанции строго по РЕАЛЬНОМУ хитбоксу (никакого фантомного reach от Lead Aim!)
            if (eye.distanceTo(RotationManager.clampPointToBox(eye, realBox)) > range) {
                continue;
            }

            Vec3 aimPoint = computeAimPointForEntity(player, eye, e, range, wallRange);
            if (aimPoint == null) {
                continue;
            }

            if (fov < 360 && !RotationManager.isWithinFov(player, eye, aimPoint, fov)) {
                continue;
            }

            double dSq = eye.distanceToSqr(aimPoint);
            double score = switch (ModConfig.auraSortMode) {
                case 1 -> (e instanceof LivingEntity le) ? (le.getHealth() + le.getAbsorptionAmount()) : 0.0;
                case 2 -> {
                    float yawDiff = Math.abs(Mth.wrapDegrees(RotationManager.getYawTo(eye, aimPoint) - player.getYRot()));
                    float pitchDiff = Math.abs(RotationManager.getPitchTo(eye, aimPoint) - player.getXRot());
                    yield yawDiff + pitchDiff;
                }
                default -> Math.sqrt(dSq);
            };

            // Target Hysteresis: небольшой бонус удержания текущей цели
            if (e == currentTarget) {
                score -= (ModConfig.auraSortMode == 2 ? 6.0 : 0.35);
            }

            list.add(new Candidate(e, eye, realBox, aimPoint, score));
        }

        if (list.size() > 1) {
            list.sort(Comparator.comparingDouble(c -> c.score));
        }
        if (list.size() > maxTargets) {
            return list.subList(0, maxTargets);
        }
        return list;
    }

    private static boolean isAllowedTarget(LocalPlayer self, Entity e) {
        if (e == self) return false;
        if (e instanceof ShulkerBullet) {
            return true;
        }
        if (!(e instanceof LivingEntity living) || living.isDeadOrDying()) {
            return false;
        }

        if (ModConfig.auraIgnoreNamed && e.hasCustomName()) {
            return false;
        }
        if (ModConfig.auraIgnoreInvisible && e.isInvisible()) {
            return false;
        }
        if (ModConfig.auraIgnoreBabies && living.isBaby()) {
            return false;
        }
        if (ModConfig.auraIgnoreTamed && e instanceof OwnableEntity tameable) {
            if (tameable.getOwner() != null) {
                return false;
            }
        }

        if (e instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) return false;
            if (ModConfig.friendProtectEnabled && ModConfig.isFriend(p.getScoreboardName())) {
                return false;
            }
            if (ModConfig.auraShieldMode == 1 && p.isBlocking()) {
                return false;
            }
            return ModConfig.auraTargetMode != 2;
        }

        // Умный фильтр нейтральных мобов без агрессии на игрока
        boolean neutralCalm = false;
        if (ModConfig.auraIgnorePassive) {
            if (e instanceof Enderman enderman) {
                if (!enderman.isCreepy()) return false;
            } else if (e instanceof PiglinBrute) {
                // Пиглин-брут всегда враждебен
            } else if (e instanceof Piglin || e instanceof ZombifiedPiglin || e instanceof Wolf) {
                if (!((Mob) e).isAggressive()) return false;
            } else if (e instanceof NeutralMob) {
                boolean aggro = (e instanceof Mob mob && mob.isAggressive());
                if (!aggro) {
                    neutralCalm = true;
                }
            }
        }

        if (neutralCalm) {
            return false;
        }

        boolean hostile = e instanceof Enemy;
        return switch (ModConfig.auraTargetMode) {
            case 1 -> false; // Только игроки
            case 2 -> hostile; // Только враждебные мобы
            case 3 -> true; // Все (с учётом фильтров выше)
            default -> hostile; // Игроки + враждебные мобы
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
                || st.is(ItemTags.SPEARS)
                || st.has(DataComponents.PIERCING_WEAPON)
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

    private static int findBestAxeSlot(LocalPlayer player) {
        int best = -1;
        int bestScore = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.getInventory().getItem(i);
            if (!st.is(ItemTags.AXES)) continue;
            int sc = st.is(Items.NETHERITE_AXE) ? 100 : (st.is(Items.DIAMOND_AXE) ? 90 : 50);
            if (sc > bestScore) {
                bestScore = sc;
                best = i;
            }
        }
        return best;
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
        if (st.is(ItemTags.SPEARS) || st.has(DataComponents.PIERCING_WEAPON)) return 45;
        if (st.is(ItemTags.AXES)) return 40;
        return 0;
    }

    private record Candidate(Entity entity, Vec3 eye, AABB realBox, Vec3 aimPoint, double score) {}
}
