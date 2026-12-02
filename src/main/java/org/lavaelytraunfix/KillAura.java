package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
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
import net.minecraft.world.item.component.AttackRange;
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
 * KillAura 4.7.3 (Meteor 26.3 + LiquidBounce 26.3 + CheatUtils 26.3):
 * - ScanRange отключён при активном MoveFix в режиме Silent (+ 1-тиковый поворот без удержания),
 *   что полностью убирает уводы/«плавание» движения игрока к мобам при беге
 * - Атака без поворота (Поворот: Выкл) перенесена на PostRotationExecutor после sendPosition()
 *   — сервер всегда получает актуальную позицию игрока ДО пакета удара
 * - Нативная проверка player.cannotAttackWithItem(stack, 0) + корректный пред-свап для auraSwapMode=2
 *   и проверка AttackRange для копья (PIERCING_WEAPON)
 * - Учёт движения цели на границе дистанции (компенсация интерполяции и пинга) + строгий reach
 *   всегда от реальной высоты глаз (StanceAbuse не завышает дистанцию удара)
 */
public final class KillAura {
    public static final String ROT_OWNER = "KillAura";
    private static final double SCAN_RANGE_BONUS = 1.8;
    private static final double VANILLA_SERVER_HARD_CAP = 5.95;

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
            if ((ModConfig.moveFixEnabled || !ModConfig.auraMultitask) && player.isUsingItem()) {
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
        // Под GrimAC 2.3.75 MultiInteractA при MoveFix ограничиваем число целей до 1 за тик
        int maxTargets = ModConfig.moveFixEnabled ? 1 : ModConfig.clamp(ModConfig.auraMaxTargets, 1, 5);
        int rotMode = ModConfig.clamp(ModConfig.auraRotateMode, 0, 3); // 0=Silent, 1=Hold, 2=None, 3=OnHit

        float requiredCharge = ModConfig.clamp(ModConfig.auraDelayPercent, 0, 100) / 100.0F;
        float baseDelayTicks = Math.max(1.0F, player.getCurrentItemAttackStrengthDelay());
        float currentCharge = player.getAttackStrengthScale(0.5F);
        if (ModConfig.auraTpsSync && TickManager.hasData()) {
            float tps = Mth.clamp(TickManager.getTps(), 5.0F, 20.0F);
            float syncedDelay = baseDelayTicks * (20.0F / tps);
            float syncedCharge = Mth.clamp((ticksSinceAttack + 0.5F) / syncedDelay, 0.0F, 1.0F);
            currentCharge = Math.min(currentCharge, syncedCharge);
        }

        List<Candidate> targets = findBestTargets(player, range, wallRange, maxTargets);
        if (targets.isEmpty()) {
            // ScanRange (+1.8 бл.): ОТКЛЮЧЁН в Silent при активном MoveFix, чтобы не уводить движение игрока к мобам
            boolean allowScan = (rotMode == 1)
                    || (rotMode == 0 && !ModConfig.moveFixEnabled
                    && currentCharge >= Math.max(0.0F, requiredCharge - 0.30F));
            if (allowScan) {
                double scanRange = range + SCAN_RANGE_BONUS;
                List<Candidate> scanTargets = findBestTargets(player, scanRange, 0.0, 1);
                if (!scanTargets.isEmpty()) {
                    Candidate scan = scanTargets.get(0);
                    currentTarget = scan.entity;
                    requestAimRotation(player, scan.entity, scan.aimPoint, scanRange, 0.0, 2);
                    return;
                }
            }
            currentTarget = null;
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        Candidate primary = targets.get(0);
        currentTarget = primary.entity;

        // Режим «Оружие: Обычный» (auraSwapMode == 2): переключаем слот ДО проверки заряда,
        // чтобы не бить мечом с обнулённым серверным кулдауном в тик смены слота.
        if (ModConfig.auraSwapMode == 2 && !SlotManager.isLocked()) {
            int weaponSlot = findBestWeaponSlot(player);
            if (weaponSlot != -1 && weaponSlot != player.getInventory().getSelectedSlot()) {
                SlotManager.selectNormal(player, ROT_OWNER, weaponSlot);
                lastTrackedSlot = weaponSlot;
                ticksSinceAttack = 0;
                held = player.getMainHandItem();
                baseDelayTicks = Math.max(1.0F, player.getCurrentItemAttackStrengthDelay());
                currentCharge = 0.0F;
            }
        }

        boolean skipCooldown = primary.entity instanceof ShulkerBullet;
        boolean itemAllowsAttack = (ModConfig.auraSwapMode == 3)
                || !player.cannotAttackWithItem(held, 0);
        boolean chargeReady = skipCooldown || (itemAllowsAttack && currentCharge >= requiredCharge);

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

        boolean willAttackThisTick = chargeReady && !waitingSmartCrit;

        Vec3 predEye = getPredictedEyePos(player, primary.entity);
        float rawYaw = RotationManager.getYawTo(predEye, primary.aimPoint);
        float rawPitch = RotationManager.getPitchTo(predEye, primary.aimPoint);

        // В Silent при активном MoveFix без гуманизации поворачиваемся строго на 1 тик удара (не держим MoveFix на бегу)
        boolean silentSingleTickMoveFix = (rotMode == 0 && ModConfig.moveFixEnabled && !ModConfig.rotHumanizeEnabled);
        boolean silentPreRotate = false;
        if (rotMode == 0) {
            if (silentSingleTickMoveFix) {
                silentPreRotate = willAttackThisTick;
            } else {
                float baseYaw = RotationManager.isRotating() ? RotationManager.getLastSentYaw() : player.getYRot();
                float basePitch = RotationManager.isRotating() ? RotationManager.getLastSentPitch() : player.getXRot();
                float yawNeed = Math.abs(Mth.wrapDegrees(rawYaw - baseYaw));
                float pitchNeed = Math.abs(rawPitch - basePitch);
                float maxStep = Math.max(12.0F, RotationManager.getEffectiveMaxStep());
                int ticksToTurn = (int) Math.ceil(Math.max(yawNeed, pitchNeed) / maxStep);
                float ticksUntilReady = Math.max(0.0F, (requiredCharge - currentCharge) * baseDelayTicks);
                silentPreRotate = skipCooldown || willAttackThisTick || ticksUntilReady <= Math.max(1, ticksToTurn);
            }
        }

        boolean readyToRotate = switch (rotMode) {
            case 1 -> true; // Hold: держим прицел постоянно
            case 2 -> false; // None: без поворотов
            case 3 -> willAttackThisTick; // OnHit: поворачиваемся строго в тик удара
            default -> silentPreRotate; // Silent
        };

        final Entity primaryEntity = primary.entity;
        final double attackRange = range;
        final double attackWallRange = wallRange;

        if (readyToRotate) {
            int hold = (rotMode == 1) ? 4 : ((rotMode == 3 || silentSingleTickMoveFix) ? 1 : 2);
            requestAimRotation(player, primaryEntity, primary.aimPoint, attackRange, attackWallRange, hold);
        } else if (rotMode == 3 || silentSingleTickMoveFix) {
            RotationManager.clearOwner(ROT_OWNER);
        }

        if (!willAttackThisTick) {
            return;
        }

        List<Entity> attackList = new ArrayList<>(targets.size());
        for (Candidate c : targets) {
            attackList.add(c.entity);
        }

        final boolean requireServerRaycast = (rotMode != 2);

        // PostRotationExecutor: атакуем (в том числе при Поворот: Выкл!) ПОСЛЕ sendPosition(),
        // чтобы сервер уже получил актуальные координаты игрока и (если включено) поворот.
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
            if (ModConfig.moveFixEnabled && PostRotationExecutor.hasBlockActionThisTick()) {
                return;
            }
            Vec3 realEye = lp.getEyePosition();
            if (!isWithinSafeReach(lp, realEye, primaryEntity, attackRange)) {
                return;
            }
            if (requireServerRaycast) {
                // Проверяем серверный луч всегда от реальной высоты глаз (StanceAbuse не должен давать промахов/флагов)
                if (!RotationManager.isServerAimedAtEntity(lp, realEye, primaryEntity, attackRange, attackWallRange)) {
                    return;
                }
            }
            executeMultiAttack(lp, gm, attackList, attackRange, attackWallRange);
        });
    }

    private static void requestAimRotation(
            LocalPlayer player, Entity target, Vec3 fallbackAimPoint,
            double range, double wallRange, int holdTicks
    ) {
        Vec3 predEye = getPredictedEyePos(player, target);
        AABB realBox = target.getBoundingBox();
        Vec3 preAim = computeAimPointForEntity(player, predEye, target, range + 0.45, wallRange);
        if (preAim == null) {
            preAim = fallbackAimPoint;
        }

        float aimYaw;
        float aimPitch;
        if (RotationManager.isDeadzoneHolding(player, predEye, realBox, range, wallRange)) {
            aimYaw = RotationManager.getLastSentYaw();
            aimPitch = RotationManager.getLastSentPitch();
        } else {
            aimYaw = RotationManager.getYawTo(predEye, preAim);
            aimPitch = RotationManager.getPitchTo(predEye, preAim);
        }

        RotationManager.request(ROT_OWNER, RotationManager.PRIO_AURA, aimYaw, aimPitch, holdTicks, false, lp -> {
            if (!target.isAlive() || target.isRemoved()) return null;
            Vec3 postEye = getBestEyePos(lp, target);
            AABB rBox = target.getBoundingBox();
            if (RotationManager.isDeadzoneHolding(lp, postEye, rBox, range, wallRange)) {
                return new float[]{RotationManager.getLastSentYaw(), RotationManager.getLastSentPitch()};
            }
            Vec3 postAim = computeAimPointForEntity(lp, postEye, target, range, wallRange);
            if (postAim == null) return null;
            return new float[]{
                    RotationManager.getYawTo(postEye, postAim),
                    RotationManager.getPitchTo(postEye, postAim)
            };
        });
    }

    private static void executeMultiAttack(
            LocalPlayer player, MultiPlayerGameMode gm, List<Entity> targets, double range, double wallRange
    ) {
        if (targets.isEmpty()) return;

        // Auto-Unblock: при MoveFix отпускаем щит в этот тик, а удар наносим на следующем (защита от GrimAC PacketOrderI)
        if (ModConfig.auraAutoUnblock && player.isBlocking()) {
            gm.releaseUsingItem(player);
            if (ModConfig.moveFixEnabled) {
                return;
            }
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
            } else if (ModConfig.auraSwapMode == 3) {
                int weaponSlot = findBestWeaponSlot(player);
                if (weaponSlot != -1) {
                    acquiredSilent = SlotManager.acquireSilent(player, ROT_OWNER, weaponSlot);
                }
            }

            ItemStack activeWeapon = player.getMainHandItem();
            boolean firstIsShulkerBullet = targets.get(0) instanceof ShulkerBullet;
            if (!firstIsShulkerBullet && player.cannotAttackWithItem(activeWeapon, 0)) {
                return;
            }

            var piercingWeapon = activeWeapon.get(DataComponents.PIERCING_WEAPON);
            boolean hitAny = false;

            if (piercingWeapon != null && !player.isSpectator()) {
                // Для копья (26.3 DataComponents.PIERCING_WEAPON) проверяем реальный AttackRange копья
                Entity primary = targets.get(0);
                boolean spearInRange = true;
                try {
                    AttackRange ar = player.getAttackRangeWith(activeWeapon);
                    double maxR = ar.effectiveMaxRange(player);
                    double minR = ar.effectiveMinRange(player);
                    Vec3 realEye = player.getEyePosition();
                    double d = realEye.distanceTo(RotationManager.clampPointToBox(realEye, primary.getBoundingBox()));
                    spearInRange = d <= maxR && d >= minR;
                } catch (Throwable ignored) {
                }
                if (spearInRange) {
                    gm.piercingAttack(activeWeapon.getAttackAnimation(), piercingWeapon);
                    hitAny = true;
                }
            } else {
                Vec3 realEye = player.getEyePosition();
                for (Entity target : targets) {
                    if (target == null || !target.isAlive() || target.isRemoved()) continue;
                    if (!isWithinSafeReach(player, realEye, target, range)) continue;
                    Vec3 closest = RotationManager.clampPointToBox(realEye, target.getBoundingBox());
                    if (wallRange <= 0.0 && !RotationManager.canSeePoint(player, realEye, closest)
                            && RotationManager.findBestAimPoint(player, realEye, target.getBoundingBox(), range, 0.0) == null) {
                        continue;
                    }
                    gm.attack(player, target);
                    hitAny = true;
                    if (ModConfig.auraSwing) {
                        player.swing(InteractionHand.MAIN_HAND, activeWeapon.getAttackAnimation(), false);
                        if (player.connection != null) {
                            player.connection.send(ServerboundPunchPacket.INSTANCE);
                        }
                    }
                }
            }

            if (hitAny) {
                PostRotationExecutor.markEntityAction();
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
     * Точная проверка досягаемости цели на сервере с учётом движения моба и сетевой задержки:
     * 1. Всегда считает от РЕАЛЬНОЙ высоты глаз player.getEyePosition() (StanceAbuse не раздувает reach).
     * 2. Если моб движется от игрока / по касательной, прогнозирует его смещение за время прихода пакета
     *    (2–3 тика в зависимости от пинга), отсекая холостые взмахи на границе дистанции.
     * 3. Вблизи жёсткого потолка сервера 6.0 бл. (range >= 5.5) требует запас по внутреннему ядру хитбокса
     *    и строгое < 5.95, чтобы 3-тиковая клиентская интерполяция не давала промахов при входе моба в радиус.
     */
    private static boolean isWithinSafeReach(LocalPlayer player, Vec3 realEye, Entity target, double range) {
        AABB realBox = target.getBoundingBox();
        double curDist = realEye.distanceTo(RotationManager.clampPointToBox(realEye, realBox));
        double effectiveCap = range >= 5.95 ? VANILLA_SERVER_HARD_CAP : range;
        if (curDist >= effectiveCap) {
            return false;
        }

        double vx = target.getX() - target.xo;
        double vy = target.getY() - target.yo;
        double vz = target.getZ() - target.zo;
        double velSq = vx * vx + vy * vy + vz * vz;

        if (velSq > 1.0e-5) {
            double leadTicks = 2.0;
            if (player.connection != null) {
                PlayerInfo info = player.connection.getPlayerInfo(player.getUUID());
                if (info != null && info.getLatency() > 75) {
                    leadTicks = Math.min(3.5, 1.5 + info.getLatency() / 55.0);
                }
            }
            AABB futureBox = realBox.move(
                    Mth.clamp(vx * leadTicks, -0.85, 0.85),
                    Mth.clamp(vy * Math.min(1.5, leadTicks), -0.50, 0.50),
                    Mth.clamp(vz * leadTicks, -0.85, 0.85)
            );
            double futureDist = realEye.distanceTo(RotationManager.clampPointToBox(realEye, futureBox));
            if (futureDist > curDist && futureDist >= effectiveCap) {
                return false;
            }
        }

        // Защита от 3-тиковой интерполяции у жёсткого серверного потолка 6.0 бл. (Folia / Vanilla)
        if (range >= 5.4 && curDist > 5.35) {
            AABB innerBox = RotationManager.shrinkBox(realBox, 0.14);
            double innerDist = realEye.distanceTo(RotationManager.clampPointToBox(realEye, innerBox));
            if (innerDist >= VANILLA_SERVER_HARD_CAP) {
                return false;
            }
            // Если моб активно движется на самой границе потолка 6.0 — учитываем 1 тик лага интерполяции
            if (velSq > 1.0e-4) {
                AABB lagBox = realBox.move(
                        Mth.clamp(-vx * 1.5, -0.45, 0.45),
                        Mth.clamp(-vy, -0.35, 0.35),
                        Mth.clamp(-vz * 1.5, -0.45, 0.45)
                );
                double lagDist = realEye.distanceTo(RotationManager.clampPointToBox(realEye, lagBox));
                if (lagDist >= VANILLA_SERVER_HARD_CAP) {
                    return false;
                }
            }
        }

        return true;
    }

    /**
     * Выбирает точку наведения: проверяет реальный хитбокс на reach и видимость,
     * а при включённом Lead Aim смещает точку строго ВНУТРИ shrinkBox(realBox, 0.05).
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
                if (predAim != null) {
                    AABB safeInner = RotationManager.shrinkBox(realBox, 0.05);
                    Vec3 clamped = RotationManager.clampPointToBox(predAim, safeInner);
                    if (eye.distanceTo(clamped) <= range
                            && (RotationManager.canSeePoint(player, eye, clamped)
                            || (wallRange > 0.0 && eye.distanceTo(clamped) <= Math.min(range, wallRange)))) {
                        return clamped;
                    }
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
        Vec3 realEye = player.getEyePosition();

        for (Entity e : player.level().getEntities(player, searchBox,
                ent -> ent != null && ent.isAlive() && !ent.isSpectator())) {
            if (!isAllowedTarget(player, e)) {
                continue;
            }
            // Строгий фильтр дистанции всегда от РЕАЛЬНОЙ высоты глаз + учёт движения моба на границе
            if (!isWithinSafeReach(player, realEye, e, range)) {
                continue;
            }

            Vec3 aimEye = getBestEyePos(player, e);
            AABB realBox = e.getBoundingBox();
            Vec3 aimPoint = computeAimPointForEntity(player, aimEye, e, range + 0.15, wallRange);
            if (aimPoint == null) {
                continue;
            }

            if (fov < 360 && !RotationManager.isWithinFov(player, realEye, aimPoint, fov)) {
                continue;
            }

            double dSq = realEye.distanceToSqr(aimPoint);
            double score = switch (ModConfig.auraSortMode) {
                case 1 -> (e instanceof LivingEntity le) ? (le.getHealth() + le.getAbsorptionAmount()) : 0.0;
                case 2 -> {
                    float yawDiff = Math.abs(Mth.wrapDegrees(RotationManager.getYawTo(realEye, aimPoint) - player.getYRot()));
                    float pitchDiff = Math.abs(RotationManager.getPitchTo(realEye, aimPoint) - player.getXRot());
                    yield yawDiff + pitchDiff;
                }
                default -> Math.sqrt(dSq);
            };

            if (e == currentTarget) {
                score -= (ModConfig.auraSortMode == 2 ? 6.0 : 0.35);
            }

            list.add(new Candidate(e, aimEye, realBox, aimPoint, score));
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
        if (!ModConfig.auraStanceAbuse || ModConfig.moveFixEnabled) {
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

    private static Vec3 getPredictedEyePos(LocalPlayer player, Entity target) {
        Vec3 baseEye = getBestEyePos(player, target);
        Vec3 delta = RotationManager.predictSelfEyePos(player).subtract(player.getEyePosition());
        return baseEye.add(delta);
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
