package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.PostRotationExecutor;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;
import org.lavaelytraunfix.core.SlotManager;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Surround (обновлённый по Open-Zio FeetPlace + Meteor 26.3):
 * - Extend: учитывает реальный AABB игрока (если вы стоите на стыке 2–4 блоков).
 * - BreakCrystals: сбивает кристаллы, мешающие постановке обсидиана (с проверкой NoSelfPop).
 * - Sequential / Pre-Replace: мгновенно заменяет сломанный блок в тот же тик по ClientboundBlockUpdatePacket.
 * - DoubleHeight: опциональный второй уровень защиты от FacePlace.
 */
public final class Surround {
    public static final String ROT_OWNER = "Surround";
    private static int startY = Integer.MIN_VALUE;
    private static boolean centered = false;
    private static int placeDelay = 0;
    private static BlockPos lastPlacedPos = null;
    private static long lastPlacedMs = 0L;

    private Surround() {}

    public static void reset() {
        startY = Integer.MIN_VALUE;
        centered = false;
        placeDelay = 0;
        lastPlacedPos = null;
        lastPlacedMs = 0L;
        RotationManager.clearOwner(ROT_OWNER);
    }

    public static boolean isPlacingAt(BlockPos pos) {
        if (pos == null || lastPlacedPos == null) return false;
        if (System.currentTimeMillis() - lastPlacedMs > 250L) {
            lastPlacedPos = null;
            return false;
        }
        return lastPlacedPos.equals(pos) || lastPlacedPos.equals(pos.above());
    }

    public static void toggle() {
        ModConfig.surroundEnabled = !ModConfig.surroundEnabled;
        if (!ModConfig.surroundEnabled) {
            reset();
        } else {
            centered = false;
            startY = Integer.MIN_VALUE;
        }
        ModConfig.save();
        ChatCommands.sendChat("§b[VVVariousTweaks] §fSurround: " + (ModConfig.surroundEnabled ? "§aВКЛ" : "§7ВЫКЛ"));
    }

    /**
     * Sequential / Pre-Replace: реакция на пакет обновления блока в тот же тик.
     */
    public static void onBlockUpdate(BlockPos pos, BlockState newState) {
        if (!ModConfig.surroundEnabled || !ModConfig.surroundSequential || pos == null || !newState.canBeReplaced()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.gameMode == null || !player.isAlive()
                || !player.onGround() || player.isPassenger() || LavaSpoofState.isActive()
                || BedrockBreaker.isActive() || !SetbackTracker.hasPassed(200L)) {
            return;
        }
        List<BlockPos> targets = collectSurroundPositions(player, false);
        if (!targets.contains(pos)) {
            return;
        }
        int obiSlot = findBlastResistantSlot(player);
        if (obiSlot == -1) return;

        tryPlaceSingle(player, mc.gameMode, mc.level, pos, obiSlot, true);
    }

    public static void onSectionBlocksUpdate(ClientboundSectionBlocksUpdatePacket packet) {
        if (!ModConfig.surroundEnabled || !ModConfig.surroundSequential || packet == null) {
            return;
        }
        packet.runUpdates((pos, state) -> {
            if (state.canBeReplaced()) {
                onBlockUpdate(pos, state);
            }
        });
    }

    public static void tick(LocalPlayer player) {
        if (placeDelay > 0) placeDelay--;

        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.surroundEnabled
                || player == null
                || mc.level == null
                || mc.gameMode == null
                || !player.isAlive()
                || player.isPassenger()
                || LavaSpoofState.isActive()) {
            reset();
            return;
        }

        if (BedrockBreaker.isActive() || !SetbackTracker.hasPassed(200L)) {
            return;
        }

        int curY = (int) Math.floor(player.getY());
        if (startY == Integer.MIN_VALUE) {
            startY = curY;
        } else if (ModConfig.surroundAutoDisableJump && curY > startY) {
            ModConfig.surroundEnabled = false;
            reset();
            return;
        }

        if (!player.onGround()) {
            return;
        }

        if (ModConfig.surroundAutoCenter && !centered) {
            centered = true;
            double cx = Math.floor(player.getX()) + 0.5;
            double cz = Math.floor(player.getZ()) + 0.5;
            if (Math.hypot(player.getX() - cx, player.getZ() - cz) > 0.08) {
                if (ModConfig.moveFixEnabled) {
                    Vec3 dir = new Vec3(cx - player.getX(), 0.0, cz - player.getZ());
                    double len = dir.length();
                    if (len > 0.01) {
                        double step = Math.min(0.18, len);
                        player.setDeltaMovement(dir.x / len * step, player.getDeltaMovement().y, dir.z / len * step);
                    }
                } else {
                    player.setPos(cx, player.getY(), cz);
                    player.setDeltaMovement(0.0, player.getDeltaMovement().y, 0.0);
                }
            }
        }

        if (placeDelay > 0) {
            return;
        }

        int obiSlot = findBlastResistantSlot(player);
        if (obiSlot == -1) {
            return;
        }

        List<BlockPos> targets = collectSurroundPositions(player, ModConfig.surroundDoubleHeight);
        int maxPerTick = ModConfig.moveFixEnabled ? 1 : 3;
        int placed = 0;

        MultiPlayerGameMode gm = mc.gameMode;
        for (BlockPos targetPos : targets) {
            if (placed >= maxPerTick) break;
            if (!mc.level.getBlockState(targetPos).canBeReplaced()) {
                continue;
            }
            if (tryPlaceSingle(player, gm, mc.level, targetPos, obiSlot, false)) {
                placed++;
            } else if (ModConfig.surroundRotate && ModConfig.moveFixEnabled) {
                return;
            }
        }

        if (placed > 0) {
            placeDelay = ModConfig.moveFixEnabled ? 1 : 0;
        }
    }

    private static boolean tryPlaceSingle(
            LocalPlayer player, MultiPlayerGameMode gm, Level level,
            BlockPos targetPos, int obiSlot, boolean immediate
    ) {
        if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(targetPos)) > 23.04) {
            return false;
        }

        // Если мешает кристалл — сначала сбиваем его (при MoveFix всегда выходим из тика, чтобы не нарушить MultiActionsF)
        if (ModConfig.surroundBreakCrystals && breakBlockingCrystalIfSafe(player, gm, targetPos)) {
            if (ModConfig.moveFixEnabled) {
                return true;
            }
        }

        if (hasBlockingEntity(level, targetPos)) {
            return false;
        }

        BlockHitResult hit = findSupportHit(level, targetPos);
        if (hit == null) {
            BlockPos belowSupport = targetPos.below();
            if (level.getBlockState(belowSupport).canBeReplaced()) {
                hit = findSupportHit(level, belowSupport);
            }
        }
        if (hit == null) {
            return false;
        }

        if (ModConfig.surroundRotate) {
            Vec3 eye = player.getEyePosition();
            if (immediate && RotationManager.isServerAimedAtBlock(player, eye, hit.getBlockPos(), 4.8, true)) {
                return executePlaceNow(player, gm, hit, targetPos, obiSlot);
            }
            Vec3 predEye = RotationManager.predictSelfEyePos(player);
            final BlockHitResult fHit = hit;
            final BlockPos fTarget = targetPos.immutable();
            final int fObiSlot = obiSlot;
            RotationManager.request(
                    ROT_OWNER, RotationManager.PRIO_SURROUND,
                    RotationManager.getYawTo(predEye, fHit.getLocation()),
                    RotationManager.getPitchTo(predEye, fHit.getLocation()),
                    2, false,
                    lp -> {
                        Vec3 postEye = lp.getEyePosition();
                        return new float[]{
                                RotationManager.getYawTo(postEye, fHit.getLocation()),
                                RotationManager.getPitchTo(postEye, fHit.getLocation())
                        };
                    }
            );
            PostRotationExecutor.schedule(() -> {
                Minecraft m = Minecraft.getInstance();
                LocalPlayer lp = m.player;
                MultiPlayerGameMode mgm = m.gameMode;
                if (!ModConfig.surroundEnabled || lp == null || mgm == null || !lp.isAlive()) return;
                if (ModConfig.moveFixEnabled
                        && (PostRotationExecutor.hasEntityActionThisTick() || PostRotationExecutor.hasBlockActionThisTick())) {
                    return;
                }
                if (ModConfig.moveFixEnabled
                        && !RotationManager.isServerAimedAtBlock(lp, lp.getEyePosition(), fHit.getBlockPos(), 4.8, true)) {
                    return;
                }
                executePlaceNow(lp, mgm, fHit, fTarget, fObiSlot);
            });
            return true;
        }

        return executePlaceNow(player, gm, hit, targetPos, obiSlot);
    }

    private static boolean executePlaceNow(
            LocalPlayer player, MultiPlayerGameMode gm, BlockHitResult hit, BlockPos targetPos, int obiSlot
    ) {
        boolean swapped = SlotManager.acquireSilent(player, ROT_OWNER, obiSlot);
        if (!swapped) return false;
        try {
            gm.useItemOn(player, InteractionHand.MAIN_HAND, hit);
            player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
            PostRotationExecutor.markBlockAction();
            lastPlacedPos = targetPos.immutable();
            lastPlacedMs = System.currentTimeMillis();
            return true;
        } finally {
            SlotManager.release(player);
        }
    }

    public static List<BlockPos> collectSurroundPositions(LocalPlayer player, boolean includeDoubleHeight) {
        Set<BlockPos> occupied = new LinkedHashSet<>();
        int footY = Mth.floor(player.getY() + 0.15);

        if (ModConfig.surroundExtend) {
            AABB bb = player.getBoundingBox().deflate(0.001, 0.0, 0.001);
            int minX = Mth.floor(bb.minX);
            int maxX = Mth.floor(bb.maxX);
            int minZ = Mth.floor(bb.minZ);
            int maxZ = Mth.floor(bb.maxZ);
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    occupied.add(new BlockPos(x, footY, z));
                }
            }
        } else {
            occupied.add(player.blockPosition());
        }

        Set<BlockPos> ring = new LinkedHashSet<>();
        Direction[] cardinals = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        for (BlockPos cell : occupied) {
            for (Direction d : cardinals) {
                BlockPos side = cell.relative(d);
                if (!occupied.contains(side)) {
                    ring.add(side);
                }
            }
        }

        List<BlockPos> result = new ArrayList<>(ring);
        if (includeDoubleHeight) {
            for (BlockPos p : ring) {
                result.add(p.above());
            }
        }
        return result;
    }

    public static boolean breakBlockingCrystalIfSafe(LocalPlayer player, MultiPlayerGameMode gm, BlockPos pos) {
        Level level = player.level();
        if (level == null || player.connection == null) return false;
        AABB box = new AABB(pos).inflate(0.2);
        float selfHp = player.getHealth() + player.getAbsorptionAmount();

        for (Entity e : level.getEntities(player, box, CrystalAura::isEndCrystal)) {
            if (!e.isAlive()) continue;
            double selfDmg = CrystalAura.calcCrystalDamage(level, new Vec3(e.getX(), e.getY(), e.getZ()), player);
            if (selfDmg >= selfHp - 1.5) continue; // Защита NoSelfPop
            if (player.getEyePosition().distanceTo(RotationManager.clampPointToBox(player.getEyePosition(), e.getBoundingBox())) > 4.5) {
                continue;
            }
            if (ModConfig.surroundRotate) {
                Vec3 eye = player.getEyePosition();
                Vec3 aim = RotationManager.clampPointToBox(eye, e.getBoundingBox());
                RotationManager.request(
                        ROT_OWNER, RotationManager.PRIO_SURROUND,
                        RotationManager.getYawTo(eye, aim),
                        RotationManager.getPitchTo(eye, aim),
                        2, false
                );
            }
            player.connection.send(new ServerboundAttackPacket(e.getId()));
            player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), false);
            player.connection.send(ServerboundPunchPacket.INSTANCE);
            PostRotationExecutor.markEntityAction();
            return true;
        }
        return false;
    }

    public static boolean hasBlockingEntity(Level level, BlockPos pos) {
        AABB box = new AABB(pos);
        for (Entity e : level.getEntities((Entity) null, box, ent -> ent != null && ent.isAlive() && !ent.isSpectator())) {
            String path = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();
            if (!path.equals("item") && !path.equals("experience_orb") && !path.equals("arrow")) {
                return true;
            }
        }
        return false;
    }

    public static BlockHitResult findSupportHit(Level level, BlockPos target) {
        for (Direction d : Direction.values()) {
            BlockPos neighbor = target.relative(d);
            if (!level.getBlockState(neighbor).canBeReplaced()) {
                Direction face = d.getOpposite();
                Vec3 hitVec = Vec3.atCenterOf(neighbor).add(
                        face.getStepX() * 0.5,
                        face.getStepY() * 0.5,
                        face.getStepZ() * 0.5
                );
                return new BlockHitResult(hitVec, face, neighbor, false);
            }
        }
        return null;
    }

    public static int findBlastResistantSlot(LocalPlayer player) {
        int echestSlot = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.getInventory().getItem(i);
            if (st.is(Items.OBSIDIAN) || st.is(Items.CRYING_OBSIDIAN)) {
                return i;
            }
            if (echestSlot == -1 && st.is(Items.ENDER_CHEST)) {
                echestSlot = i;
            }
        }
        return echestSlot;
    }
}
