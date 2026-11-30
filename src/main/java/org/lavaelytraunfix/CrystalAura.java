package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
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

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class CrystalAura {
    public static final String ROT_OWNER = "CrystalAura";

    private static int placeDelayTicks = 0;
    private static int breakDelayTicks = 0;
    private static boolean activeThisTick = false;
    private static final Map<Integer, Integer> INHIBIT_MAP = new HashMap<>();

    private CrystalAura() {}

    public static void reset() {
        placeDelayTicks = 0;
        breakDelayTicks = 0;
        activeThisTick = false;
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

    public static void tick(LocalPlayer player) {
        activeThisTick = false;
        if (placeDelayTicks > 0) placeDelayTicks--;
        if (breakDelayTicks > 0) breakDelayTicks--;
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
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        if (ModConfig.grimAcModeEnabled && !SetbackTracker.hasPassed(220L)) {
            return;
        }
        if (AutoEat.isEatingNow() || (!ModConfig.crystalMultitask && player.isUsingItem())) {
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        Player target = findBestEnemy(player, 11.0);
        if (target == null) {
            RotationManager.clearOwner(ROT_OWNER);
            return;
        }

        boolean didBreak = false;
        if (ModConfig.crystalDoBreak && breakDelayTicks <= 0) {
            didBreak = tryBreakBestCrystal(player, mc.gameMode, target);
        }

        if (ModConfig.crystalDoPlace && placeDelayTicks <= 0 && (!didBreak || !ModConfig.grimAcModeEnabled)) {
            tryPlaceBestCrystal(player, mc.gameMode, target);
        }
    }

    private static boolean tryBreakBestCrystal(LocalPlayer player, MultiPlayerGameMode gm, Player target) {
        double breakRange = ModConfig.clamp(ModConfig.crystalBreakRangeTenths, 20, 60) / 10.0;
        if (ModConfig.grimAcModeEnabled && breakRange > 3.05) {
            breakRange = 3.0;
        }

        Vec3 eye = player.getEyePosition();
        AABB search = player.getBoundingBox().inflate(breakRange + 1.5);
        Entity bestCrystal = null;
        double bestDmg = 0.0;

        float minDmg = resolveMinDamage(target);
        float maxSelf = ModConfig.clamp(ModConfig.crystalMaxSelfDmg, 1, 36);
        float selfHp = player.getHealth() + player.getAbsorptionAmount();

        for (Entity e : player.level().getEntities(player, search, CrystalAura::isEndCrystal)) {
            if (!e.isAlive()) continue;
            if (INHIBIT_MAP.containsKey(e.getId())) continue;

            Vec3 closest = RotationManager.clampPointToBox(eye, e.getBoundingBox());
            if (eye.distanceTo(closest) > breakRange) continue;

            Vec3 boomPos = new Vec3(e.getX(), e.getY(), e.getZ());
            double selfDmg = calcCrystalDamage(player.level(), boomPos, player);
            if (selfDmg > maxSelf) continue;
            if (ModConfig.crystalNoSelfPop && selfDmg >= selfHp - 1.0) continue;

            double enemyDmg = calcCrystalDamage(player.level(), boomPos, target);
            if (enemyDmg < minDmg && enemyDmg < (target.getHealth() + target.getAbsorptionAmount())) {
                continue;
            }

            if (enemyDmg > bestDmg) {
                bestDmg = enemyDmg;
                bestCrystal = e;
            }
        }

        if (bestCrystal == null) {
            return false;
        }

        activeThisTick = true;
        Vec3 aim = RotationManager.clampPointToBox(eye, bestCrystal.getBoundingBox());
        if (ModConfig.crystalRotate) {
            float yaw = RotationManager.getYawTo(eye, aim);
            float pitch = RotationManager.getPitchTo(eye, aim);
            RotationManager.request(ROT_OWNER, RotationManager.PRIO_CRYSTAL, yaw, pitch, 4, false);

            final Entity crystal = bestCrystal;
            final double bRange = breakRange;
            PostRotationExecutor.schedulePriority(() -> {
                Minecraft m = Minecraft.getInstance();
                LocalPlayer lp = m.player;
                MultiPlayerGameMode mgm = m.gameMode;
                if (!ModConfig.crystalAuraEnabled || lp == null || mgm == null || !lp.isAlive()
                        || !crystal.isAlive() || crystal.isRemoved()) {
                    return;
                }
                if (!RotationManager.isServerAimedAtBox(lp.getEyePosition(), crystal.getBoundingBox(), bRange)) {
                    return;
                }
                executeBreakCrystal(lp, mgm, crystal);
            });
            return true;
        }

        executeBreakCrystal(player, gm, bestCrystal);
        return true;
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
                player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
            }
            INHIBIT_MAP.put(crystal.getId(), ModConfig.clamp(ModConfig.crystalInhibitTicks, 1, 15));
            breakDelayTicks = ModConfig.clamp(ModConfig.crystalBreakDelay, 0, 10);
        } finally {
            if (acquiredAntiWeak) {
                SlotManager.release(player);
            }
        }
    }

    private static boolean tryPlaceBestCrystal(LocalPlayer player, MultiPlayerGameMode gm, Player target) {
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
        if (ModConfig.grimAcModeEnabled && placeRange > 4.45) {
            placeRange = 4.45;
        }

        float minDmg = resolveMinDamage(target);
        float maxSelf = ModConfig.clamp(ModConfig.crystalMaxSelfDmg, 1, 36);
        float selfHp = player.getHealth() + player.getAbsorptionAmount();

        Level level = player.level();
        Vec3 eye = player.getEyePosition();
        BlockPos center = target.blockPosition();

        BlockPos bestPos = null;
        Direction bestDir = Direction.UP;
        double bestScore = -1.0;

        int r = 4;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos bp = center.offset(dx, dy, dz);
                    if (!canPlaceCrystalAt(level, bp)) continue;

                    Direction dir = pickPlaceDirection(eye, bp);
                    if (dir == null) continue;

                    Vec3 hitVec = getFaceCenter(bp, dir);
                    if (eye.distanceTo(hitVec) > placeRange) continue;

                    Vec3 boomPos = new Vec3(bp.getX() + 0.5, bp.getY() + 1.0, bp.getZ() + 0.5);
                    double selfDmg = calcCrystalDamage(level, boomPos, player);
                    if (selfDmg > maxSelf) continue;
                    if (ModConfig.crystalNoSelfPop && selfDmg >= selfHp - 1.0) continue;

                    double enemyDmg = calcCrystalDamage(level, boomPos, target);
                    if (enemyDmg < minDmg && enemyDmg < (target.getHealth() + target.getAbsorptionAmount())) {
                        continue;
                    }

                    double score = enemyDmg - selfDmg * 0.45;
                    if (score > bestScore) {
                        bestScore = score;
                        bestPos = bp;
                        bestDir = dir;
                    }
                }
            }
        }

        if (bestPos == null) {
            return false;
        }

        activeThisTick = true;
        Vec3 hitVec = getFaceCenter(bestPos, bestDir);
        if (ModConfig.crystalRotate) {
            float yaw = RotationManager.getYawTo(eye, hitVec);
            float pitch = RotationManager.getPitchTo(eye, hitVec);
            RotationManager.request(ROT_OWNER, RotationManager.PRIO_CRYSTAL, yaw, pitch, 4, false);

            final BlockPos pPos = bestPos;
            final Direction pDir = bestDir;
            final Vec3 pHit = hitVec;
            final double pRange = placeRange;
            final InteractionHand pHand = crystalHand;
            final int pSlot = crystalSlot;
            PostRotationExecutor.schedule(() -> {
                Minecraft m = Minecraft.getInstance();
                LocalPlayer lp = m.player;
                MultiPlayerGameMode mgm = m.gameMode;
                if (!ModConfig.crystalAuraEnabled || lp == null || mgm == null || !lp.isAlive()) {
                    return;
                }
                if (!RotationManager.isServerAimedAtBox(lp.getEyePosition(), new AABB(pPos), pRange + 0.35)) {
                    return;
                }
                executePlaceCrystal(lp, mgm, pPos, pDir, pHit, pHand, pSlot);
            });
            return true;
        }

        executePlaceCrystal(player, gm, bestPos, bestDir, hitVec, crystalHand, crystalSlot);
        return true;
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
            placeDelayTicks = ModConfig.clamp(ModConfig.crystalPlaceDelay, 0, 10);
        } finally {
            if (swapped) {
                SlotManager.release(player);
            }
        }
    }

    private static float resolveMinDamage(Player target) {
        float hp = target.getHealth() + target.getAbsorptionAmount();
        if (ModConfig.crystalFacePlace && hp <= ModConfig.crystalFacePlaceHp) {
            return 2.0F;
        }
        return ModConfig.clamp(ModConfig.crystalMinDmg, 1, 36);
    }

    private static boolean canPlaceCrystalAt(Level level, BlockPos base) {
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
        List<Entity> blocking = level.getEntities((Entity) null, crystalSpace, e -> e != null && e.isAlive());
        return blocking.isEmpty();
    }

    private static Direction pickPlaceDirection(Vec3 eye, BlockPos bp) {
        if (!ModConfig.crystalStrictDirection && !ModConfig.grimAcModeEnabled) {
            return Direction.UP;
        }
        if (eye.y >= bp.getY() + 1.0) return Direction.UP;
        Direction best = null;
        double bestDist = Double.MAX_VALUE;
        for (Direction d : Direction.values()) {
            if (d == Direction.DOWN && eye.y > bp.getY()) continue;
            if (d == Direction.UP && eye.y < bp.getY() + 1.0) continue;
            if (d == Direction.NORTH && eye.z > bp.getZ()) continue;
            if (d == Direction.SOUTH && eye.z < bp.getZ() + 1.0) continue;
            if (d == Direction.WEST && eye.x > bp.getX()) continue;
            if (d == Direction.EAST && eye.x < bp.getX() + 1.0) continue;
            double dist = eye.distanceToSqr(getFaceCenter(bp, d));
            if (dist < bestDist) {
                bestDist = dist;
                best = d;
            }
        }
        return best;
    }

    private static Vec3 getFaceCenter(BlockPos bp, Direction dir) {
        return Vec3.atCenterOf(bp).add(
                dir.getStepX() * 0.5,
                dir.getStepY() * 0.5,
                dir.getStepZ() * 0.5
        );
    }

    private static Player findBestEnemy(LocalPlayer self, double maxRange) {
        double bestDistSq = maxRange * maxRange;
        Player best = null;
        for (Player p : self.level().players()) {
            if (p == self || !p.isAlive() || p.isSpectator() || p.isCreative()) continue;
            if (ModConfig.friendProtectEnabled && ModConfig.isFriend(p.getScoreboardName())) continue;
            double dSq = self.distanceToSqr(p);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = p;
            }
        }
        return best;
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

    public static double calcCrystalDamage(Level level, Vec3 explosionPos, LivingEntity entity) {
        double radius = 12.0;
        double dist = entity.position().distanceTo(explosionPos);
        if (dist > radius) return 0.0;

        double exposure = estimateExposure(level, explosionPos, entity);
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

    private static double estimateExposure(Level level, Vec3 source, Entity entity) {
        AABB box = entity.getBoundingBox();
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
                    HitResult hr = level.clip(new ClipContext(
                            pt, source, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity
                    ));
                    if (hr.getType() == HitResult.Type.MISS) {
                        visible++;
                    }
                    total++;
                }
            }
        }
        return total == 0 ? 0.0 : (double) visible / (double) total;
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
