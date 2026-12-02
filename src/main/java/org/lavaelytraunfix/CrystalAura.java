package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.PostRotationExecutor;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;
import org.lavaelytraunfix.core.SlotManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;

/**
 * CrystalAura 4.7.1:
 * - Post-Travel дорасчёт углов для взрыва, установки и BasePlace (0 промахов на бегу)
 * - Строгий серверный Raycast для взрыва и установки (включая Sequential и onEntitySpawn)
 * - Умный Sequential: при взрыве целится в нижнюю видимую точку кристалла так, чтобы луч
 *   одновременно попадал и в кристалл, и в верхнюю грань обсидиана для легитной перестановки под GrimAC
 * - BasePlace переведён на PostRotationExecutor (больше не ставит обсидиан со старым углом)
 * - StrictDirection проверяет реальную видимость грани через canSeeBlockFace()
 */
public final class CrystalAura {
    public static final String ROT_OWNER = "CrystalAura";

    private static int placeDelayTicks = 0;
    private static int breakDelayTicks = 0;
    private static int basePlaceCooldown = 0;
    private static boolean activeThisTick = false;
    private static boolean brokeCrystalThisTick = false;
    private static int lastBlockUpdatePlaceTick = -1;
    private static Player lastTarget = null;
    private static final Map<Integer, Integer> INHIBIT_MAP = new HashMap<>();

    private CrystalAura() {}

    public static void reset() {
        placeDelayTicks = 0;
        breakDelayTicks = 0;
        basePlaceCooldown = 0;
        activeThisTick = false;
        brokeCrystalThisTick = false;
        lastBlockUpdatePlaceTick = -1;
        lastTarget = null;
        INHIBIT_MAP.clear();
        RotationManager.clearOwner(ROT_OWNER);
    }

    public static void toggle() {
        ModConfig.crystalAuraEnabled = !ModConfig.crystalAuraEnabled;
        if (!ModConfig.crystalAuraEnabled) {
            reset();
        }
        ModConfig.save();
        ChatCommands.sendChat("§b[VVVariousTweaks] §fCrystalAura: " + (ModConfig.crystalAuraEnabled ? "§aВКЛ" : "§7ВЫКЛ"));
    }

    public static boolean isActiveThisTick() {
        return activeThisTick;
    }

    /**
     * Защита друзей от сплеша (NoFriendPop): проверяет, не убьёт ли / не снесёт ли тотем другу.
     */
    public static boolean wouldHarmFriend(Level level, LocalPlayer self, Vec3 boomPos, double scale) {
        if (level == null || self == null || ModConfig.getFriends().isEmpty()) {
            return false;
        }
        for (Player p : level.players()) {
            if (p == self || !p.isAlive() || p.isSpectator() || p.isCreative()) continue;
            if (!ModConfig.isFriend(p.getScoreboardName())) continue;
            if (p.position().distanceToSqr(boomPos) > 144.0) continue;
            double dmg = calcCrystalDamage(level, boomPos, p, false) * scale;
            float friendHp = p.getHealth() + p.getAbsorptionAmount();
            if (dmg >= friendHp - 2.0 || dmg >= 10.0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Instant Spawn Break: вызывается из ClientPacketListenerMixin.handleAddEntity (RETURN).
     */
    public static void onEntitySpawn(ClientboundAddEntityPacket packet) {
        if (!ModConfig.crystalAuraEnabled || !ModConfig.crystalDoBreak || !ModConfig.crystalInstantBreak
                || packet == null || packet.getType() != EntityTypes.END_CRYSTAL) {
            return;
        }
        if (breakDelayTicks > 0) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.gameMode == null || player.connection == null
                || !player.isAlive() || player.isSpectator() || LavaSpoofState.isActive()
                || BedrockBreaker.isActive() || AutoXP.isActiveNow() || AutoEat.isEatingNow()
                || ((ModConfig.moveFixEnabled || !ModConfig.crystalMultitask) && player.isUsingItem())
                || !SetbackTracker.hasPassed(220L)) {
            return;
        }
        if (ModConfig.moveFixEnabled && PostRotationExecutor.hasBlockActionThisTick()) {
            return;
        }

        int entityId = packet.getId();
        if (INHIBIT_MAP.containsKey(entityId)) return;

        Vec3 boomPos = new Vec3(packet.getX(), packet.getY(), packet.getZ());
        double breakRange = ModConfig.clamp(ModConfig.crystalBreakRangeTenths, 20, 60) / 10.0;
        AABB crystalBox = new AABB(boomPos.x - 1.0, boomPos.y, boomPos.z - 1.0, boomPos.x + 1.0, boomPos.y + 2.0, boomPos.z + 1.0);
        Vec3 eye = player.getEyePosition();
        if (eye.distanceTo(RotationManager.clampPointToBox(eye, crystalBox)) > breakRange) {
            return;
        }

        List<Player> enemies = findEnemies(player, 11.5);
        if (enemies.isEmpty()) return;

        float maxSelf = ModConfig.clamp(ModConfig.crystalMaxSelfDmg, 1, 36);
        float selfHp = player.getHealth() + player.getAbsorptionAmount();
        double selfDmg = calcSelfCrystalDamage(mc.level, boomPos, player);
        if (selfDmg > maxSelf) return;
        if (ModConfig.crystalNoSelfPop && selfDmg >= selfHp - 1.0) return;
        if (ModConfig.crystalNoFriendPop && wouldHarmFriend(mc.level, player, boomPos, 1.0)) return;

        boolean valuable = false;
        for (Player target : enemies) {
            float minDmg = resolveMinDamage(target);
            double enemyDmg = calcCrystalDamage(mc.level, boomPos, target, true);
            if ((enemyDmg >= minDmg || enemyDmg >= (target.getHealth() + target.getAbsorptionAmount()))
                    && passesDamageRatio(enemyDmg, selfDmg, target)) {
                valuable = true;
                break;
            }
        }
        if (!valuable) return;

        // Если включены повороты — проверяем, смотрит ли серверный взгляд уже на кристалл (независимо от MoveFix)
        if (ModConfig.crystalRotate && !RotationManager.isServerAimedAtBox(eye, crystalBox, breakRange)) {
            Vec3 aim = pickCrystalAimPoint(player, eye, crystalBox, BlockPos.containing(boomPos.x, boomPos.y - 1.0, boomPos.z), breakRange);
            if (aim != null) {
                RotationManager.request(
                        ROT_OWNER, RotationManager.PRIO_CRYSTAL,
                        RotationManager.getYawTo(eye, aim),
                        RotationManager.getPitchTo(eye, aim),
                        3, false
                );
            }
            return;
        }

        boolean acquiredAntiWeak = false;
        try {
            if (ModConfig.crystalAntiWeak && player.hasEffect(MobEffects.WEAKNESS) && !KillAura.isWeapon(player.getMainHandItem())) {
                int wSlot = KillAura.findBestWeaponSlot(player);
                if (wSlot != -1) {
                    acquiredAntiWeak = SlotManager.acquireSilent(player, ROT_OWNER, wSlot);
                }
            }
            player.connection.send(new ServerboundAttackPacket(entityId));
            if (ModConfig.crystalSwing) {
                player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), false);
                player.connection.send(ServerboundPunchPacket.INSTANCE);
            }
            PostRotationExecutor.markEntityAction();
            INHIBIT_MAP.put(entityId, ModConfig.clamp(ModConfig.crystalInhibitTicks, 1, 15));
            breakDelayTicks = ModConfig.clamp(ModConfig.crystalBreakDelay, 0, 10);
        } finally {
            if (acquiredAntiWeak) {
                SlotManager.release(player);
            }
        }
    }

    /**
     * Block Update Trigger: если рядом с врагом только что сломался блок — сразу пробуем поставить кристалл.
     */
    public static void onBlockUpdate(BlockPos pos, BlockState newState) {
        if (!ModConfig.crystalAuraEnabled || !ModConfig.crystalDoPlace || !ModConfig.crystalInstantBreak
                || placeDelayTicks > 0 || pos == null || !newState.isAir()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.gameMode == null || !player.isAlive()
                || LavaSpoofState.isActive() || BedrockBreaker.isActive()
                || AutoXP.isActiveNow() || AutoEat.isEatingNow()
                || (!ModConfig.crystalMultitask && player.isUsingItem())
                || !SetbackTracker.hasPassed(220L)) {
            return;
        }
        if (lastBlockUpdatePlaceTick == player.tickCount) {
            return;
        }
        double placeRange = ModConfig.clamp(ModConfig.crystalPlaceRangeTenths, 20, 60) / 10.0;
        if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > (placeRange + 1.5) * (placeRange + 1.5)) {
            return;
        }
        List<Player> enemies = findEnemies(player, 11.5);
        if (!enemies.isEmpty()) {
            lastBlockUpdatePlaceTick = player.tickCount;
            tryPlaceBestCrystal(player, mc.gameMode, enemies, null);
        }
    }

    public static void onSectionBlocksUpdate(ClientboundSectionBlocksUpdatePacket packet) {
        if (!ModConfig.crystalAuraEnabled || !ModConfig.crystalDoPlace || !ModConfig.crystalInstantBreak || packet == null) {
            return;
        }
        packet.runUpdates((pos, state) -> {
            if (state.isAir() && placeDelayTicks <= 0) {
                onBlockUpdate(pos, state);
            }
        });
    }

    public static void tick(LocalPlayer player) {
        activeThisTick = false;
        brokeCrystalThisTick = false;
        if (placeDelayTicks > 0) placeDelayTicks--;
        if (breakDelayTicks > 0) breakDelayTicks--;
        if (basePlaceCooldown > 0) basePlaceCooldown--;
        if (!INHIBIT_MAP.isEmpty()) {
            INHIBIT_MAP.entrySet().removeIf(e -> {
                int v = e.getValue() - 1;
                e.setValue(v);
                return v <= 0;
            });
        }

        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.crystalAuraEnabled
                || player == null
                || mc.level == null
                || mc.gameMode == null
                || !player.isAlive()
                || player.isSpectator()
                || LavaSpoofState.isActive()) {
            lastTarget = null;
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        if (!SetbackTracker.hasPassed(220L)) {
            return;
        }
        if (BedrockBreaker.isActive() || AutoXP.isActiveNow() || AutoEat.isEatingNow()
                || ((ModConfig.moveFixEnabled || !ModConfig.crystalMultitask) && player.isUsingItem())) {
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        List<Player> enemies = findEnemies(player, 11.5);
        if (enemies.isEmpty()) {
            lastTarget = null;
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        BlockPos brokenCrystalBase = null;
        if (ModConfig.crystalDoBreak && breakDelayTicks <= 0) {
            brokenCrystalBase = tryBreakBestCrystal(player, mc.gameMode, enemies);
        }

        boolean didBreak = brokenCrystalBase != null;
        // Под GrimAC 2.3.75 MultiActionsF + PacketOrderJ при MoveFix разносим взрыв и постановку по соседним тикам
        boolean allowSequentialPlace = didBreak && ModConfig.crystalSequential && !ModConfig.moveFixEnabled && placeDelayTicks <= 0;
        if (ModConfig.crystalDoPlace && placeDelayTicks <= 0
                && (!didBreak || allowSequentialPlace || (!ModConfig.moveFixEnabled && !ModConfig.crystalRotate))) {
            boolean placed = tryPlaceBestCrystal(player, mc.gameMode, enemies, allowSequentialPlace ? brokenCrystalBase : null);
            if (!placed && !didBreak && ModConfig.crystalBasePlace && basePlaceCooldown <= 0) {
                tryBasePlaceObsidian(player, mc.gameMode, enemies);
            }
        }
    }

    /**
     * Выбирает устойчивую точку наведения на кристалл.
     * Если включён Sequential и игрок выше опоры — целится в точку над верхней гранью обсидиана,
     * чтобы ОДИН серверный луч прошёл и через кристалл, и попал в опору под ним!
     */
    private static Vec3 pickCrystalAimPoint(
            LocalPlayer player, Vec3 eye, AABB crystalBox, BlockPos basePos, double range
    ) {
        if (ModConfig.crystalSequential && basePos != null && eye.y >= basePos.getY() + 1.05) {
            Vec3 dualPt = new Vec3(basePos.getX() + 0.5, basePos.getY() + 1.02, basePos.getZ() + 0.5);
            if (eye.distanceTo(dualPt) <= range
                    && RotationManager.canSeeBlockFace(player, eye, basePos, dualPt)) {
                return dualPt;
            }
        }
        Vec3 best = RotationManager.findBestAimPoint(player, eye, crystalBox, range, range);
        return best != null ? best : RotationManager.clampPointToBox(eye, RotationManager.shrinkBox(crystalBox, 0.15));
    }

    private static BlockPos tryBreakBestCrystal(LocalPlayer player, MultiPlayerGameMode gm, List<Player> enemies) {
        double breakRange = ModConfig.clamp(ModConfig.crystalBreakRangeTenths, 20, 60) / 10.0;
        Vec3 eye = player.getEyePosition();
        AABB search = player.getBoundingBox().inflate(breakRange + 1.5);
        Entity bestCrystal = null;
        Player bestTarget = null;
        double bestScore = -1.0;

        float maxSelf = ModConfig.clamp(ModConfig.crystalMaxSelfDmg, 1, 36);
        float selfHp = player.getHealth() + player.getAbsorptionAmount();

        for (Entity e : player.level().getEntities(player, search, CrystalAura::isEndCrystal)) {
            if (!e.isAlive() || INHIBIT_MAP.containsKey(e.getId())) continue;

            Vec3 closest = RotationManager.clampPointToBox(eye, e.getBoundingBox());
            if (eye.distanceTo(closest) > breakRange) continue;

            Vec3 boomPos = new Vec3(e.getX(), e.getY(), e.getZ());
            double selfDmg = calcSelfCrystalDamage(player.level(), boomPos, player);
            if (selfDmg > maxSelf) continue;
            if (ModConfig.crystalNoSelfPop && selfDmg >= selfHp - 1.0) continue;
            if (ModConfig.crystalNoFriendPop && wouldHarmFriend(player.level(), player, boomPos, 1.0)) continue;

            for (Player target : enemies) {
                float minDmg = resolveMinDamage(target);
                double enemyDmg = calcCrystalDamage(player.level(), boomPos, target, true);
                if (enemyDmg < minDmg && enemyDmg < (target.getHealth() + target.getAbsorptionAmount())) {
                    continue;
                }
                if (!passesDamageRatio(enemyDmg, selfDmg, target)) {
                    continue;
                }
                double score = enemyDmg - selfDmg * 0.4 + (target == lastTarget ? 1.0 : 0.0);
                if (score > bestScore) {
                    bestScore = score;
                    bestCrystal = e;
                    bestTarget = target;
                }
            }
        }

        if (bestCrystal == null) {
            return null;
        }

        activeThisTick = true;
        lastTarget = bestTarget;
        BlockPos crystalBase = BlockPos.containing(bestCrystal.getX(), bestCrystal.getY() - 1.0, bestCrystal.getZ());
        Vec3 aim = pickCrystalAimPoint(player, eye, bestCrystal.getBoundingBox(), crystalBase, breakRange);

        if (ModConfig.crystalRotate) {
            Vec3 predEye = RotationManager.predictSelfEyePos(player);
            float yaw;
            float pitch;
            if (!ModConfig.crystalSequential
                    && RotationManager.isDeadzoneHolding(player, predEye, bestCrystal.getBoundingBox(), breakRange, breakRange)) {
                yaw = RotationManager.getLastSentYaw();
                pitch = RotationManager.getLastSentPitch();
            } else {
                yaw = RotationManager.getYawTo(predEye, aim);
                pitch = RotationManager.getPitchTo(predEye, aim);
            }

            final Entity crystal = bestCrystal;
            final BlockPos baseRef = crystalBase;
            final double bRange = breakRange;
            RotationManager.request(ROT_OWNER, RotationManager.PRIO_CRYSTAL, yaw, pitch, 4, false, lp -> {
                if (!crystal.isAlive() || crystal.isRemoved()) return null;
                Vec3 postEye = lp.getEyePosition();
                Vec3 postAim = pickCrystalAimPoint(lp, postEye, crystal.getBoundingBox(), baseRef, bRange);
                if (postAim == null) return null;
                return new float[]{
                        RotationManager.getYawTo(postEye, postAim),
                        RotationManager.getPitchTo(postEye, postAim)
                };
            });

            PostRotationExecutor.schedulePriority(() -> {
                Minecraft m = Minecraft.getInstance();
                LocalPlayer lp = m.player;
                MultiPlayerGameMode mgm = m.gameMode;
                if (!ModConfig.crystalAuraEnabled || lp == null || mgm == null || !lp.isAlive()
                        || !crystal.isAlive() || crystal.isRemoved()) {
                    return;
                }
                if (ModConfig.moveFixEnabled && (PostRotationExecutor.hasBlockActionThisTick() || PostRotationExecutor.hasEntityActionThisTick())) {
                    return;
                }
                if (!RotationManager.isServerAimedAtEntity(lp, lp.getEyePosition(), crystal, bRange, bRange)) {
                    return;
                }
                executeBreakCrystal(lp, mgm, crystal);
            });
            return crystalBase;
        }

        executeBreakCrystal(player, gm, bestCrystal);
        return crystalBase;
    }

    private static void executeBreakCrystal(LocalPlayer player, MultiPlayerGameMode gm, Entity crystal) {
        boolean acquiredAntiWeak = false;
        try {
            if (ModConfig.crystalAntiWeak && player.hasEffect(MobEffects.WEAKNESS) && !KillAura.isWeapon(player.getMainHandItem())) {
                int wSlot = KillAura.findBestWeaponSlot(player);
                if (wSlot != -1) {
                    acquiredAntiWeak = SlotManager.acquireSilent(player, ROT_OWNER, wSlot);
                }
            }

            gm.attack(player, crystal);
            if (ModConfig.crystalSwing) {
                player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), false);
                if (player.connection != null) {
                    player.connection.send(ServerboundPunchPacket.INSTANCE);
                }
            }
            PostRotationExecutor.markEntityAction();
            brokeCrystalThisTick = true;
            INHIBIT_MAP.put(crystal.getId(), ModConfig.clamp(ModConfig.crystalInhibitTicks, 1, 15));
            breakDelayTicks = ModConfig.clamp(ModConfig.crystalBreakDelay, 0, 10);
        } finally {
            if (acquiredAntiWeak) {
                SlotManager.release(player);
            }
        }
    }

    private static boolean tryPlaceBestCrystal(
            LocalPlayer player, MultiPlayerGameMode gm, List<Player> enemies, BlockPos sequentialBase
    ) {
        InteractionHand crystalHand = null;
        int crystalSlot = -1;

        if (player.getOffhandItem().is(Items.END_CRYSTAL)) {
            crystalHand = InteractionHand.OFF_HAND;
        } else if (player.getMainHandItem().is(Items.END_CRYSTAL)) {
            crystalHand = InteractionHand.MAIN_HAND;
        } else if (ModConfig.crystalAutoSwap) {
            crystalSlot = findHotbarCrystalSlot(player);
            if (crystalSlot != -1) {
                crystalHand = InteractionHand.MAIN_HAND;
            }
        }
        if (crystalHand == null) {
            return false;
        }

        double placeRange = ModConfig.clamp(ModConfig.crystalPlaceRangeTenths, 20, 60) / 10.0;
        float maxSelf = ModConfig.clamp(ModConfig.crystalMaxSelfDmg, 1, 36);
        float selfHp = player.getHealth() + player.getAbsorptionAmount();

        Level level = player.level();
        Vec3 eye = player.getEyePosition();

        BlockPos bestPos = null;
        Direction bestDir = Direction.UP;
        Player bestTarget = null;
        double bestScore = -1.0;

        // Sequential режим: проверяем мгновенную перестановку на ту же опору
        if (sequentialBase != null) {
            if (!Surround.isPlacingAt(sequentialBase) && !Blocker.isPlacingAt(sequentialBase)
                    && canPlaceCrystalAt(level, sequentialBase, true)) {
                Direction dir = pickPlaceDirection(player, eye, sequentialBase);
                if (dir != null) {
                    Vec3 hitVec = getFaceCenter(sequentialBase, dir);
                    if (eye.distanceTo(hitVec) <= placeRange) {
                        Vec3 boomPos = new Vec3(sequentialBase.getX() + 0.5, sequentialBase.getY() + 1.0, sequentialBase.getZ() + 0.5);
                        double selfDmg = calcSelfCrystalDamage(level, boomPos, player);
                        if (selfDmg <= maxSelf
                                && (!ModConfig.crystalNoSelfPop || selfDmg < selfHp - 1.0)
                                && (!ModConfig.crystalNoFriendPop || !wouldHarmFriend(level, player, boomPos, 1.0))) {
                            for (Player target : enemies) {
                                float minDmg = resolveMinDamage(target);
                                double enemyDmg = calcCrystalDamage(level, boomPos, target, true);
                                if ((enemyDmg >= minDmg || enemyDmg >= (target.getHealth() + target.getAbsorptionAmount()))
                                        && passesDamageRatio(enemyDmg, selfDmg, target)) {
                                    bestPos = sequentialBase;
                                    bestDir = dir;
                                    bestTarget = target;
                                    bestScore = enemyDmg - selfDmg * 0.45;
                                    break;
                                }
                            }
                        }
                    }
                }
            }
        }

        if (bestPos == null && sequentialBase == null) {
            int r = 4;
            Set<BlockPos> checkedBlocks = new HashSet<>();
            for (Player target : enemies) {
                BlockPos center = target.blockPosition();
                for (int dx = -r; dx <= r; dx++) {
                    for (int dy = -2; dy <= 2; dy++) {
                        for (int dz = -r; dz <= r; dz++) {
                            BlockPos bp = center.offset(dx, dy, dz);
                            if (!checkedBlocks.add(bp)) continue;
                            if (Surround.isPlacingAt(bp) || Blocker.isPlacingAt(bp)) continue;
                            if (!canPlaceCrystalAt(level, bp, false)) continue;

                            Direction dir = pickPlaceDirection(player, eye, bp);
                            if (dir == null) continue;

                            Vec3 hitVec = getFaceCenter(bp, dir);
                            if (eye.distanceTo(hitVec) > placeRange) continue;

                            Vec3 boomPos = new Vec3(bp.getX() + 0.5, bp.getY() + 1.0, bp.getZ() + 0.5);
                            double selfDmg = calcSelfCrystalDamage(level, boomPos, player);
                            if (selfDmg > maxSelf) continue;
                            if (ModConfig.crystalNoSelfPop && selfDmg >= selfHp - 1.0) continue;
                            if (ModConfig.crystalNoFriendPop && wouldHarmFriend(level, player, boomPos, 1.0)) continue;

                            for (Player enemy : enemies) {
                                if (enemy.position().distanceToSqr(boomPos) > 144.0) continue;
                                float minDmg = resolveMinDamage(enemy);
                                double enemyDmg = calcCrystalDamage(level, boomPos, enemy, true);
                                if (enemyDmg < minDmg && enemyDmg < (enemy.getHealth() + enemy.getAbsorptionAmount())) {
                                    continue;
                                }
                                if (!passesDamageRatio(enemyDmg, selfDmg, enemy)) {
                                    continue;
                                }
                                double score = enemyDmg - selfDmg * 0.45 + (enemy == lastTarget ? 1.0 : 0.0);
                                if (score > bestScore) {
                                    bestScore = score;
                                    bestPos = bp;
                                    bestDir = dir;
                                    bestTarget = enemy;
                                }
                            }
                        }
                    }
                }
            }
        }

        if (bestPos == null) {
            return false;
        }

        activeThisTick = true;
        if (bestTarget != null) {
            lastTarget = bestTarget;
        }
        Vec3 hitVec = getFaceCenter(bestPos, bestDir);
        if (ModConfig.crystalRotate) {
            final BlockPos pPos = bestPos;
            final Direction pDir = bestDir;
            final Vec3 pHit = hitVec;
            final double pRange = placeRange;
            final InteractionHand pHand = crystalHand;
            final int pSlot = crystalSlot;
            final boolean isSequential = (sequentialBase != null);

            if (sequentialBase == null) {
                Vec3 predEye = RotationManager.predictSelfEyePos(player);
                float yaw = RotationManager.getYawTo(predEye, hitVec);
                float pitch = RotationManager.getPitchTo(predEye, hitVec);
                RotationManager.request(ROT_OWNER, RotationManager.PRIO_CRYSTAL, yaw, pitch, 4, false, lp -> {
                    Vec3 postEye = lp.getEyePosition();
                    if (postEye.distanceTo(pHit) > pRange + 0.08) return null;
                    return new float[]{
                            RotationManager.getYawTo(postEye, pHit),
                            RotationManager.getPitchTo(postEye, pHit)
                    };
                });
            }

            PostRotationExecutor.schedule(() -> {
                Minecraft m = Minecraft.getInstance();
                LocalPlayer lp = m.player;
                MultiPlayerGameMode mgm = m.gameMode;
                if (!ModConfig.crystalAuraEnabled || lp == null || mgm == null || !lp.isAlive()) {
                    return;
                }
                if (isSequential && !brokeCrystalThisTick) {
                    return;
                }
                if (ModConfig.moveFixEnabled && (PostRotationExecutor.hasEntityActionThisTick() || PostRotationExecutor.hasBlockActionThisTick())) {
                    return;
                }
                Vec3 postEye = lp.getEyePosition();
                if (postEye.distanceTo(pHit) > pRange + 0.08) {
                    return;
                }
                // Всегда проверяем строгий Raycast на опору (включая Sequential — благодаря dual-hit лучу он проходит чисто!)
                if (!RotationManager.isServerAimedAtBlock(lp, postEye, pPos, pRange, !ModConfig.crystalStrictDirection)) {
                    return;
                }
                executePlaceCrystal(lp, mgm, pPos, pDir, pHit, pHand, pSlot);
            });
            return true;
        }

        executePlaceCrystal(player, gm, bestPos, bestDir, hitVec, crystalHand, crystalSlot);
        return true;
    }

    /**
     * BasePlace: ставит обсидиан рядом с врагом строго через PostRotationExecutor (после отправки поворота).
     */
    private static void tryBasePlaceObsidian(LocalPlayer player, MultiPlayerGameMode gm, List<Player> enemies) {
        int obiSlot = findHotbarObsidianOnly(player);
        if (obiSlot == -1) return;

        double placeRange = ModConfig.clamp(ModConfig.crystalPlaceRangeTenths, 20, 60) / 10.0;
        float maxSelf = ModConfig.clamp(ModConfig.crystalMaxSelfDmg, 1, 36);
        float selfHp = player.getHealth() + player.getAbsorptionAmount();

        Level level = player.level();
        Vec3 eye = player.getEyePosition();

        BlockPos bestBase = null;
        BlockHitResult bestHit = null;
        double bestScore = -1.0;

        for (Player target : enemies) {
            BlockPos center = target.blockPosition();
            float minDmg = resolveMinDamage(target) + 1.0F;
            for (int dx = -3; dx <= 3; dx++) {
                for (int dy = -2; dy <= 0; dy++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        BlockPos bp = center.offset(dx, dy, dz);
                        if (Surround.isPlacingAt(bp) || Blocker.isPlacingAt(bp)) continue;
                        if (!level.getBlockState(bp).canBeReplaced()) continue;
                        if (!level.getBlockState(bp.above()).isAir()) continue;
                        if (Surround.hasBlockingEntity(level, bp)) continue;

                        BlockHitResult hit = findBaseSupportHit(player, level, eye, bp, placeRange);
                        if (hit == null) continue;

                        Vec3 boomPos = new Vec3(bp.getX() + 0.5, bp.getY() + 1.0, bp.getZ() + 0.5);
                        double selfDmg = calcSelfCrystalDamage(level, boomPos, player);
                        if (selfDmg > maxSelf || (ModConfig.crystalNoSelfPop && selfDmg >= selfHp - 1.0)) continue;
                        if (ModConfig.crystalNoFriendPop && wouldHarmFriend(level, player, boomPos, 1.0)) continue;

                        double enemyDmg = calcCrystalDamage(level, boomPos, target, true);
                        if (enemyDmg < minDmg) continue;
                        if (!passesDamageRatio(enemyDmg, selfDmg, target)) continue;

                        double score = enemyDmg - selfDmg * 0.5 + (target == lastTarget ? 1.0 : 0.0);
                        if (score > bestScore) {
                            bestScore = score;
                            bestBase = bp;
                            bestHit = hit;
                        }
                    }
                }
            }
        }

        if (bestBase == null || bestHit == null) return;

        activeThisTick = true;
        final BlockHitResult fHit = bestHit;
        final int fObiSlot = obiSlot;
        final double fRange = placeRange;

        Runnable placeAction = () -> {
            Minecraft m = Minecraft.getInstance();
            LocalPlayer lp = m.player;
            MultiPlayerGameMode mgm = m.gameMode;
            if (!ModConfig.crystalAuraEnabled || lp == null || mgm == null || !lp.isAlive()) return;
            if (ModConfig.moveFixEnabled && (PostRotationExecutor.hasEntityActionThisTick() || PostRotationExecutor.hasBlockActionThisTick())) return;
            Vec3 postEye = lp.getEyePosition();
            if (postEye.distanceTo(fHit.getLocation()) > fRange + 0.08) return;
            if (ModConfig.crystalRotate
                    && !RotationManager.isServerAimedAtBlock(lp, postEye, fHit.getBlockPos(), fRange, !ModConfig.crystalStrictDirection)) {
                return;
            }
            if (!SlotManager.acquireSilent(lp, ROT_OWNER, fObiSlot)) return;
            try {
                mgm.useItemOn(lp, InteractionHand.MAIN_HAND, fHit);
                if (ModConfig.crystalSwing) {
                    lp.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
                }
                PostRotationExecutor.markBlockAction();
                basePlaceCooldown = 6;
            } finally {
                SlotManager.release(lp);
            }
        };

        if (ModConfig.crystalRotate) {
            Vec3 predEye = RotationManager.predictSelfEyePos(player);
            RotationManager.request(
                    ROT_OWNER, RotationManager.PRIO_CRYSTAL,
                    RotationManager.getYawTo(predEye, fHit.getLocation()),
                    RotationManager.getPitchTo(predEye, fHit.getLocation()),
                    3, false,
                    lp -> {
                        Vec3 postEye = lp.getEyePosition();
                        return new float[]{
                                RotationManager.getYawTo(postEye, fHit.getLocation()),
                                RotationManager.getPitchTo(postEye, fHit.getLocation())
                        };
                    }
            );
            PostRotationExecutor.schedule(placeAction);
        } else {
            placeAction.run();
        }
    }

    private static BlockHitResult findBaseSupportHit(
            LocalPlayer player, Level level, Vec3 eye, BlockPos targetPos, double range
    ) {
        double rangeSq = range * range;
        BlockHitResult best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (Direction d : Direction.values()) {
            BlockPos neighbor = targetPos.relative(d);
            if (level.getBlockState(neighbor).canBeReplaced()) continue;
            Direction face = d.getOpposite();
            Vec3 hitVec = getFaceCenter(neighbor, face);
            double dSq = eye.distanceToSqr(hitVec);
            if (dSq > rangeSq) continue;
            if (ModConfig.crystalStrictDirection
                    && !RotationManager.canSeeBlockFace(player, eye, neighbor, hitVec)) {
                continue;
            }
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = new BlockHitResult(hitVec, face, neighbor, false);
            }
        }
        return best;
    }

    private static void executePlaceCrystal(
            LocalPlayer player, MultiPlayerGameMode gm,
            BlockPos pos, Direction dir, Vec3 hitVec, InteractionHand hand, int slot
    ) {
        boolean swapped = false;
        try {
            if (slot != -1) {
                swapped = SlotManager.acquireSilent(player, ROT_OWNER, slot);
                if (!swapped) return;
            }

            BlockHitResult hit = new BlockHitResult(hitVec, dir, pos, false);
            gm.useItemOn(player, hand, hit);
            if (ModConfig.crystalSwing) {
                player.swing(hand, SwingAnimation.DEFAULT, false);
            }
            PostRotationExecutor.markBlockAction();
            placeDelayTicks = ModConfig.clamp(ModConfig.crystalPlaceDelay, 0, 10);
        } finally {
            if (swapped) {
                SlotManager.release(player);
            }
        }
    }

    private static boolean passesDamageRatio(double enemyDmg, double selfDmg, Player target) {
        if (enemyDmg >= target.getHealth() + target.getAbsorptionAmount()) {
            return true;
        }
        int ratioTenths = ModConfig.clamp(ModConfig.crystalMinRatioTenths, 0, 30);
        if (ratioTenths <= 0 || selfDmg <= 0.5) {
            return true;
        }
        return enemyDmg >= selfDmg * (ratioTenths / 10.0);
    }

    private static float resolveMinDamage(Player target) {
        float hp = target.getHealth() + target.getAbsorptionAmount();
        if (ModConfig.crystalFacePlace && hp <= ModConfig.crystalFacePlaceHp) {
            return 2.0F;
        }
        int armorPct = ModConfig.clamp(ModConfig.crystalArmorBreakPct, 0, 30);
        if (armorPct > 0 && hasLowArmor(target, armorPct)) {
            return 2.0F;
        }
        return ModConfig.clamp(ModConfig.crystalMinDmg, 1, 36);
    }

    private static boolean hasLowArmor(Player target, int thresholdPct) {
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (EquipmentSlot slot : slots) {
            ItemStack st = target.getItemBySlot(slot);
            if (st.isEmpty() || !st.isDamageableItem() || st.getMaxDamage() <= 0) continue;
            int rem = Math.max(0, st.getMaxDamage() - st.getDamageValue());
            if ((rem * 100) / st.getMaxDamage() <= thresholdPct) {
                return true;
            }
        }
        return false;
    }

    private static boolean canPlaceCrystalAt(Level level, BlockPos base, boolean ignoreExistingCrystal) {
        BlockState baseState = level.getBlockState(base);
        if (!baseState.is(Blocks.OBSIDIAN) && !baseState.is(Blocks.BEDROCK)) {
            return false;
        }
        BlockPos above = base.above();
        if (!level.getBlockState(above).isAir()) {
            return false;
        }
        AABB crystalSpace = new AABB(
                above.getX(), above.getY(), above.getZ(),
                above.getX() + 1.0, above.getY() + 2.0, above.getZ() + 1.0
        );
        List<Entity> blocking = level.getEntities((Entity) null, crystalSpace, e -> {
            if (e == null || !e.isAlive()) return false;
            return !ignoreExistingCrystal || !isEndCrystal(e);
        });
        return blocking.isEmpty();
    }

    private static Direction pickPlaceDirection(LocalPlayer player, Vec3 eye, BlockPos bp) {
        if (!ModConfig.crystalStrictDirection) {
            return Direction.UP;
        }
        Direction bestVisible = null;
        double bestVisDist = Double.MAX_VALUE;
        for (Direction d : Direction.values()) {
            if (d == Direction.DOWN && eye.y > bp.getY()) continue;
            if (d == Direction.UP && eye.y < bp.getY() + 1.0) continue;
            if (d == Direction.NORTH && eye.z > bp.getZ()) continue;
            if (d == Direction.SOUTH && eye.z < bp.getZ() + 1.0) continue;
            if (d == Direction.WEST && eye.x > bp.getX()) continue;
            if (d == Direction.EAST && eye.x < bp.getX() + 1.0) continue;

            Vec3 facePt = getFaceCenter(bp, d);
            if (!RotationManager.canSeeBlockFace(player, eye, bp, facePt)) continue;

            double dist = eye.distanceToSqr(facePt);
            // Небольшой приоритет Direction.UP, если верхняя грань открыта
            if (d == Direction.UP) dist *= 0.85;
            if (dist < bestVisDist) {
                bestVisDist = dist;
                bestVisible = d;
            }
        }
        return bestVisible;
    }

    private static Vec3 getFaceCenter(BlockPos bp, Direction dir) {
        return Vec3.atCenterOf(bp).add(
                dir.getStepX() * 0.5,
                dir.getStepY() * 0.5,
                dir.getStepZ() * 0.5
        );
    }

    private static List<Player> findEnemies(LocalPlayer self, double maxRange) {
        double maxSq = maxRange * maxRange;
        List<Player> list = new ArrayList<>();
        for (Player p : self.level().players()) {
            if (p == self || !p.isAlive() || p.isSpectator() || p.isCreative()) continue;
            if (ModConfig.friendProtectEnabled && ModConfig.isFriend(p.getScoreboardName())) continue;
            if (self.distanceToSqr(p) <= maxSq) {
                list.add(p);
            }
        }
        return list;
    }

    public static boolean isEndCrystal(Entity e) {
        if (e == null) return false;
        return "end_crystal".equals(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath());
    }

    private static int findHotbarCrystalSlot(LocalPlayer player) {
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(Items.END_CRYSTAL)) {
                return i;
            }
        }
        return -1;
    }

    private static int findHotbarObsidianOnly(LocalPlayer player) {
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(Items.OBSIDIAN)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Берёт максимум из урона по текущей позиции и по прогнозируемой позиции игрока на 1 тик вперёд (NoSelfPop защита на бегу).
     */
    public static double calcSelfCrystalDamage(Level level, Vec3 explosionPos, LocalPlayer self) {
        double current = calcCrystalDamage(level, explosionPos, self, false);
        Vec3 dm = self.getDeltaMovement();
        if (dm.lengthSqr() < 1.0e-4) {
            return current;
        }
        double predicted = calcCrystalDamage(level, explosionPos, self, true);
        return Math.max(current, predicted);
    }

    public static double calcCrystalDamage(Level level, Vec3 explosionPos, LivingEntity entity) {
        return calcCrystalDamage(level, explosionPos, entity, false);
    }

    public static double calcCrystalDamage(Level level, Vec3 explosionPos, LivingEntity entity, boolean allowExtrapolateAndIgnoreMine) {
        double radius = 12.0;

        AABB targetBox = entity.getBoundingBox();
        Vec3 targetPos = entity.position();

        int extrapTicks = allowExtrapolateAndIgnoreMine ? ModConfig.clamp(ModConfig.crystalExtrapolateTicks, 0, 4) : 0;
        if (entity instanceof LocalPlayer && allowExtrapolateAndIgnoreMine) {
            extrapTicks = Math.min(1, Math.max(1, extrapTicks));
        }
        if (extrapTicks > 0) {
            double vx = entity.getX() - entity.xo;
            double vy = entity.getY() - entity.yo;
            double vz = entity.getZ() - entity.zo;
            if (vx * vx + vy * vy + vz * vz > 1.0e-5) {
                double dx = Mth.clamp(vx * extrapTicks, -2.0, 2.0);
                double dy = Mth.clamp(vy * extrapTicks, -1.5, 1.5);
                double dz = Mth.clamp(vz * extrapTicks, -2.0, 2.0);
                AABB moved = targetBox.move(dx, dy, dz);
                if (level.noCollision(entity, moved)) {
                    targetBox = moved;
                    targetPos = targetPos.add(dx, dy, dz);
                }
            }
        }

        double dist = targetPos.distanceTo(explosionPos);
        if (dist > radius) return 0.0;

        boolean ignoreMining = allowExtrapolateAndIgnoreMine && !(entity instanceof LocalPlayer) && ModConfig.crystalMineIgnore;
        double exposure = estimateExposure(level, explosionPos, entity, targetBox, ignoreMining);
        double impact = (1.0 - dist / radius) * exposure;
        double raw = (impact * impact + impact) / 2.0 * 7.0 * radius + 1.0;

        int diffId = level.getDifficulty().getId();
        if (diffId == 0) return 0.0;
        if (diffId == 1) raw = Math.min(raw / 2.0 + 1.0, raw);
        else if (diffId == 3) raw = raw * 1.5;

        double armor = entity.getArmorValue();
        double toughness = entity.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        double f = 2.0 + toughness / 4.0;
        double armorReduction = Mth.clamp(armor - raw / f, armor * 0.2, 20.0);
        double dmg = raw * (1.0 - armorReduction / 25.0);

        MobEffectInstance res = entity.getEffect(MobEffects.RESISTANCE);
        if (res != null) {
            int amp = (res.getAmplifier() + 1) * 5;
            dmg = Math.max(0.0, dmg * (25 - amp) / 25.0);
        }

        int epf = estimateBlastEpf(entity);
        if (epf > 0) {
            dmg *= (1.0 - Math.min(20, epf) / 25.0);
        }

        return Math.max(0.0, dmg);
    }

    private static double estimateExposure(Level level, Vec3 source, Entity entity, AABB box, boolean ignoreMining) {
        double dx = box.maxX - box.minX;
        double dy = box.maxY - box.minY;
        double dz = box.maxZ - box.minZ;
        if (dx <= 0.0 || dy <= 0.0 || dz <= 0.0) return 0.0;

        int visible = 0;
        int total = 0;
        for (double fx = 0.1; fx <= 0.91; fx += 0.4) {
            for (double fy = 0.1; fy <= 0.91; fy += 0.4) {
                for (double fz = 0.1; fz <= 0.91; fz += 0.4) {
                    Vec3 pt = new Vec3(box.minX + dx * fx, box.minY + dy * fy, box.minZ + dz * fz);
                    BlockHitResult hr = level.clip(new ClipContext(
                            pt, source, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity
                    ));
                    if (hr.getType() == HitResult.Type.MISS) {
                        visible++;
                    } else if (ignoreMining && isBlockAboutToBreak(level, hr.getBlockPos())) {
                        // Проверяем, нет ли за доламываемым блоком второй твёрдой стены
                        Vec3 toSrc = source.subtract(hr.getLocation());
                        double remLen = toSrc.length();
                        if (remLen <= 0.15) {
                            visible++;
                        } else {
                            Vec3 past = hr.getLocation().add(toSrc.scale(Math.min(1.05, remLen * 0.99) / remLen));
                            BlockHitResult hr2 = level.clip(new ClipContext(
                                    past, source, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity
                            ));
                            if (hr2.getType() == HitResult.Type.MISS) {
                                visible++;
                            }
                        }
                    }
                    total++;
                }
            }
        }
        return total == 0 ? 0.0 : (double) visible / (double) total;
    }

    private static boolean isBlockAboutToBreak(Level level, BlockPos pos) {
        if (SpeedMine.isNearCompletion(pos, 0.72)) {
            return true;
        }
        if (level instanceof ClientLevel cl) {
            for (SortedSet<BlockDestructionProgress> set : cl.destructionProgress().values()) {
                if (set == null || set.isEmpty()) continue;
                BlockDestructionProgress info = set.last();
                if (info != null && info.getProgress() >= 6 && info.getPos().equals(pos)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int estimateBlastEpf(LivingEntity entity) {
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        int epf = 0;
        for (EquipmentSlot slot : slots) {
            ItemStack st = entity.getItemBySlot(slot);
            if (st.isEmpty()) continue;
            ItemEnchantments ench = st.get(DataComponents.ENCHANTMENTS);
            if (ench == null || ench.isEmpty()) continue;
            for (var entry : ench.entrySet()) {
                String id = entry.getKey().toString().toLowerCase(Locale.ROOT);
                int lvl = entry.getIntValue();
                if (id.contains("blast_protection")) {
                    epf += lvl * 2;
                } else if (id.contains("protection") && !id.contains("fire_") && !id.contains("projectile_")) {
                    epf += lvl;
                }
            }
        }
        return Math.min(20, epf);
    }
}
