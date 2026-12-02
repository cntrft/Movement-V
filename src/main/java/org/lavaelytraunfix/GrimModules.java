package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSpectatorActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.IncomingPacketQueue;
import org.lavaelytraunfix.core.InventoryActionManager;
import org.lavaelytraunfix.core.PostRotationExecutor;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;
import org.lavaelytraunfix.core.SlotManager;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class GrimModules {
    public static final String SCAFFOLD_OWNER = "GrimScaffold";

    private static final Map<UUID, String> SEEN_PLAYERS = new HashMap<>();
    private static Level lastVisualLevel = null;

    // NoSlow state (Grim 2.3.71 / DutyCycle / Mio Grim / 2b2t Swap)
    private static int noSlowDutyTick = 0;
    public static boolean noSlowAllowThisTick = false;

    // Grim Velocity GRIM_SKIP freeze ticks
    public static int grimVelocityFreezeTicks = 0;

    // Mio Grim Velocity compensation pending (Open-Zio GrimVelocityHandler)
    private static boolean mioGrimCompPending = false;

    // JumpReset cooldown (LiquidBounce VelocityJumpReset)
    private static int jumpResetTicks = 0;

    // Grim Velocity 2.3.71 state (LiquidBounce VelocityGrim2371)
    private static volatile boolean vel2371CancelNext = false;
    private static volatile boolean vel2371Delay = false;
    private static volatile boolean vel2371NeedClick = false;
    private static volatile boolean vel2371WaitForUpdate = false;
    private static volatile boolean vel2371WaitForPing = false;
    private static volatile boolean vel2371ShouldSkip = false;
    private static volatile int vel2371FreezeTicks = 0;
    private static volatile boolean vel2371SentRotThisTick = false;
    private static volatile BlockPos vel2371LastHitPos = null;
    private static final int VEL2371_MAX_FREEZE = 6;

    // Grim NoFall 2.3.71 state (LiquidBounce NoFallGrim2371MC19)
    private static boolean grimNoFallArmed = false;
    private static boolean grimNoFallNeedJump = false;

    private static int airPlaceCooldown = 0;
    private static int scaffoldCooldown = 0;

    private static boolean seqLookupDone = false;
    private static Method getPredictionMethod = null;
    private static Method startUpdateMethod = null;
    private static Method currentSequenceMethod = null;

    private GrimModules() {}

    public static void reset() {
        SEEN_PLAYERS.clear();
        lastVisualLevel = null;
        noSlowDutyTick = 0;
        noSlowAllowThisTick = false;
        grimVelocityFreezeTicks = 0;
        mioGrimCompPending = false;
        jumpResetTicks = 0;
        resetVelocity2371(false);
        grimNoFallArmed = false;
        grimNoFallNeedJump = false;
        airPlaceCooldown = 0;
        scaffoldCooldown = 0;
        RotationManager.clearOwner(SCAFFOLD_OWNER);
    }

    public static void resetVelocity2371(boolean flushIncoming) {
        vel2371CancelNext = false;
        vel2371Delay = false;
        vel2371NeedClick = false;
        vel2371WaitForUpdate = false;
        vel2371WaitForPing = false;
        vel2371ShouldSkip = false;
        vel2371FreezeTicks = 0;
        vel2371SentRotThisTick = false;
        vel2371LastHitPos = null;
        if (flushIncoming) {
            IncomingPacketQueue.flushAllOnMainThread();
        }
    }

    /**
     * Пре-тиковая фаза (вызывается в onAiStepHead ДО KeyboardInput/SprintController/travel/RotationManager.tick):
     * синхронизирует NoSlow с moveRelative и SprintController, а GrimScaffold — с MoveFix.
     */
    public static void tickPreTravel(LocalPlayer player) {
        if (scaffoldCooldown > 0) scaffoldCooldown--;
        if (player == null || !player.isAlive()) {
            noSlowDutyTick = 0;
            noSlowAllowThisTick = false;
            RotationManager.clearOwner(SCAFFOLD_OWNER);
            return;
        }
        tickGrimNoSlow(player);
        tickGrimScaffold(player);
    }

    public static void tick(LocalPlayer player) {
        if (airPlaceCooldown > 0) airPlaceCooldown--;
        if (jumpResetTicks < 100) jumpResetTicks++;

        if (player == null || !player.isAlive()) {
            reset();
            return;
        }

        tickGrimVelocity(player);
        tickGrimNoFall(player);
        tickVisualRange(player);
    }

    // === 0. NoServerSlot (LiquidBounce ModuleNoSlotSet + Open-Zio AntiCheat) ===

    public static boolean onServerSetHeldSlot(ClientboundSetHeldSlotPacket packet) {
        if (!ModConfig.noServerSlotEnabled || packet == null) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc != null ? mc.player : null;
        if (player == null || !player.isAlive()) {
            return false;
        }
        int serverSlot = packet.slot();
        int clientSlot = player.getInventory().getSelectedSlot();
        if (serverSlot < 0 || serverSlot > 8 || serverSlot == clientSlot) {
            return false;
        }
        final int fServerSlot = serverSlot;
        Runnable resync = () -> {
            Minecraft m = Minecraft.getInstance();
            LocalPlayer lp = m != null ? m.player : null;
            if (lp == null || lp.connection == null || !lp.isAlive() || SlotManager.isLocked()) return;
            int slot = lp.getInventory().getSelectedSlot();
            if (slot < 0 || slot > 8 || slot == fServerSlot) return;
            // GrimAC 2.3.75 BadPacketsA: подтверждаем serverSlot и возвращаем clientSlot без дубликата lastSlot
            LavaSpoofState.sendingInternalPacket = true;
            try {
                lp.connection.send(new ServerboundSetCarriedItemPacket(fServerSlot));
                lp.connection.send(new ServerboundSetCarriedItemPacket(slot));
            } finally {
                LavaSpoofState.sendingInternalPacket = false;
            }
        };
        if (mc.isSameThread()) {
            resync.run();
        } else {
            mc.execute(resync);
        }
        return true;
    }

    // === 1. NoSlow (0=Обычный, 1=Grim 2.3.71, 2=DutyCycle, 3=Mio Grim, 4=2b2t Swap) ===

    private static void tickGrimNoSlow(LocalPlayer player) {
        if (!ModConfig.noSlowEnabled) {
            noSlowDutyTick = 0;
            noSlowAllowThisTick = false;
            return;
        }

        int mode = ModConfig.clamp(ModConfig.noSlowMode, 0, 4);
        if (mode == 0) {
            noSlowAllowThisTick = true;
        } else if (player.isUsingItem() && !player.isFallFlying()) {
            if (mode == 1 || mode == 2) {
                // GrimAC 2.3.75 NoSlow (1:1 DutyCycle): 1 тик без замедления, 1 тик с ванильным замедлением
                // (сбрасывает flaggedLastTick в Grim NoSlow.java -> 0 флагов и 0 откатов)
                noSlowAllowThisTick = (noSlowDutyTick == 0);
                noSlowDutyTick = (noSlowDutyTick + 1) % 2;
            } else if (mode == 3) {
                if (ModConfig.moveFixEnabled) {
                    // В GrimAC 2.3.75 офхэнд USE_ITEM не сбрасывает замедление -> используем безопасный цикл 1:1
                    noSlowAllowThisTick = (noSlowDutyTick == 0);
                    noSlowDutyTick = (noSlowDutyTick + 1) % 2;
                } else {
                    // Mio Grim Offhand-Trick (для старых версий Grim вне режима MoveFix)
                    noSlowAllowThisTick = true;
                    handleMioGrimNoSlow(player);
                }
            } else if (mode == 4) {
                // 2b2t Swap (Open-Zio NoSlowModule): атомарная пара SWAP туда-обратно (безопасно с MoveFix)
                noSlowAllowThisTick = true;
                if (noSlowDutyTick == 0 && InventoryActionManager.canOperateInventory(player)) {
                    int swapSlot = find2b2tSwapSlot(player);
                    int sel = player.getInventory().getSelectedSlot();
                    if (swapSlot != -1) {
                        int menuSlot = 36 + sel;
                        InventoryActionManager.swapHotbarAndBack(player, menuSlot, swapSlot, InventoryActionManager.PRIO_REPLENISH);
                    }
                }
                noSlowDutyTick = (noSlowDutyTick >= 2) ? 0 : (noSlowDutyTick + 1);
            }
        } else {
            noSlowDutyTick = 0;
            noSlowAllowThisTick = false;
        }

        // Grim Web Bypass (NoWebGrim2365 / BepHax): строго при включённой опции «Слизь/Мёд/Снег/Паутина»
        if (ModConfig.noSlowBlocksEnabled && player.level() != null && player.connection != null) {
            AABB bb = player.getBoundingBox();
            int minX = (int) Math.floor(bb.minX);
            int minY = (int) Math.floor(bb.minY);
            int minZ = (int) Math.floor(bb.minZ);
            int maxX = (int) Math.ceil(bb.maxX);
            int maxY = (int) Math.ceil(bb.maxY);
            int maxZ = (int) Math.ceil(bb.maxZ);
            for (int x = minX; x < maxX; x++) {
                for (int y = minY; y < maxY; y++) {
                    for (int z = minZ; z < maxZ; z++) {
                        BlockPos bp = new BlockPos(x, y, z);
                        if (player.level().getBlockState(bp).getBlock() instanceof WebBlock) {
                            player.connection.send(new ServerboundPlayerActionPacket(
                                    ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK,
                                    bp,
                                    Direction.DOWN
                            ));
                        }
                    }
                }
            }
        }
    }

    private static void handleMioGrimNoSlow(LocalPlayer player) {
        if (player.connection == null) return;
        PostRotationExecutor.schedule(() -> {
            Minecraft m = Minecraft.getInstance();
            LocalPlayer lp = m.player;
            if (lp == null || lp.connection == null || !lp.isAlive() || !lp.isUsingItem()) return;
            InteractionHand usedHand = lp.getUsedItemHand();
            InteractionHand otherHand = (usedHand == InteractionHand.MAIN_HAND)
                    ? InteractionHand.OFF_HAND
                    : InteractionHand.MAIN_HAND;
            ItemStack otherStack = lp.getItemInHand(otherHand);
            int seq = nextPredictionSequence(lp.level());
            float yaw = RotationManager.getEffectiveYaw();
            float pitch = RotationManager.getEffectivePitch();

            LavaSpoofState.sendingInternalPacket = true;
            try {
                if (!isUsableSlowItem(otherStack)) {
                    lp.connection.send(new ServerboundUseItemPacket(otherHand, seq, yaw, pitch));
                } else if (otherHand == InteractionHand.MAIN_HAND && !ModConfig.moveFixEnabled) {
                    int safeSlot = find2b2tSwapSlot(lp);
                    if (safeSlot != -1) {
                        int sel = lp.getInventory().getSelectedSlot();
                        lp.connection.send(new ServerboundSetCarriedItemPacket(safeSlot));
                        lp.connection.send(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, seq, yaw, pitch));
                        lp.connection.send(new ServerboundSetCarriedItemPacket(sel));
                    }
                }
            } finally {
                LavaSpoofState.sendingInternalPacket = false;
            }
        });
    }

    private static boolean isUsableSlowItem(ItemStack st) {
        if (st == null || st.isEmpty()) return false;
        if (st.getItem() instanceof BucketItem || st.getItem() instanceof BlockItem) return true;
        return st.has(DataComponents.FOOD)
                || st.is(Items.BOW)
                || st.is(Items.CROSSBOW)
                || st.is(Items.SHIELD)
                || st.is(Items.ENDER_PEARL)
                || st.is(Items.TRIDENT)
                || st.is(Items.POTION)
                || st.is(Items.SPLASH_POTION)
                || st.is(Items.LINGERING_POTION)
                || st.is(Items.WIND_CHARGE)
                || st.is(Items.FIREWORK_ROCKET)
                || st.is(Items.END_CRYSTAL)
                || st.is(Items.EXPERIENCE_BOTTLE)
                || st.is(Items.SNOWBALL)
                || st.is(Items.EGG)
                || st.is(Items.FLINT_AND_STEEL)
                || st.is(Items.FIRE_CHARGE);
    }

    private static int find2b2tSwapSlot(LocalPlayer player) {
        int sel = player.getInventory().getSelectedSlot();
        for (int i = 0; i < 9; i++) {
            if (i == sel) continue;
            ItemStack st = player.getInventory().getItem(i);
            if (!st.isEmpty() && !isUsableSlowItem(st)) {
                return i;
            }
        }
        return -1;
    }

    // === 2. AntiVelocity (0=Обычный %, 1=Grim 2.3.71, 2=GRIM_SKIP, 3=Mio Grim, 4=JumpReset) ===

    public static boolean isVelocity2371Active() {
        return ModConfig.antiVelocityEnabled && ModConfig.velocityMode == 1;
    }

    public static boolean isVelocityGrimSkipActive() {
        return ModConfig.antiVelocityEnabled && ModConfig.velocityMode == 2;
    }

    public static boolean isVelocityMioGrimActive() {
        return ModConfig.antiVelocityEnabled && ModConfig.velocityMode == 3;
    }

    public static boolean isVelocityJumpResetActive() {
        return ModConfig.antiVelocityEnabled && ModConfig.velocityMode == 4;
    }

    public static boolean isVelocity2371OwningQueue() {
        return isVelocity2371Active() && (vel2371Delay || vel2371WaitForUpdate);
    }

    public static boolean isVelocity2371HoldingPosition() {
        return isVelocity2371Active() && vel2371WaitForUpdate;
    }

    public static void markVel2371RotSentThisTick() {
        vel2371SentRotThisTick = true;
    }

    public static boolean consumeVel2371SentRotThisTick() {
        if (!vel2371SentRotThisTick) {
            return false;
        }
        vel2371SentRotThisTick = false;
        return true;
    }

    /**
     * Mio Grim Velocity (Open-Zio GrimVelocityHandler):
     * проверяет, можно ли безопасно отменить нокбэк и отправить STOP_DESTROY_BLOCK компенсацию.
     */
    public static boolean tryMioGrimCancelKnockback(LocalPlayer player) {
        if (!isVelocityMioGrimActive() || player == null || player.level() == null) {
            return false;
        }
        if (player.isFallFlying() || !SetbackTracker.hasPassed(150L) || isInCobweb(player)) {
            return false;
        }
        if (findMioCompensationBlock(player) == null) {
            return false;
        }
        mioGrimCompPending = true;
        return true;
    }

    private static BlockPos findMioCompensationBlock(LocalPlayer player) {
        Level level = player.level();
        if (level == null) return null;
        AABB bounds = player.getBoundingBox();
        int minX = (int) Math.floor(bounds.minX);
        int minY = (int) Math.floor(bounds.minY);
        int minZ = (int) Math.floor(bounds.minZ);
        int maxX = (int) Math.floor(bounds.maxX);
        int maxY = (int) Math.floor(bounds.maxY);
        int maxZ = (int) Math.floor(bounds.maxZ);

        BlockPos best = null;
        double bestVol = 0.0;
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos bp = new BlockPos(x, y, z);
                    AABB blockBox = new AABB(bp);
                    if (!bounds.intersects(blockBox)) continue;
                    BlockState st = level.getBlockState(bp);
                    if (st.isAir() || !level.getFluidState(bp).isEmpty()) {
                        AABB ix = bounds.intersect(blockBox);
                        double vol = Math.max(0.0, ix.maxX - ix.minX)
                                * Math.max(0.0, ix.maxY - ix.minY)
                                * Math.max(0.0, ix.maxZ - ix.minZ);
                        if (vol > bestVol) {
                            bestVol = vol;
                            best = bp;
                        }
                    }
                }
            }
        }
        return best;
    }

    private static boolean isInCobweb(LocalPlayer player) {
        Level level = player.level();
        if (level == null) return false;
        AABB bb = player.getBoundingBox();
        for (int x = (int) Math.floor(bb.minX); x <= (int) Math.floor(bb.maxX); x++) {
            for (int y = (int) Math.floor(bb.minY); y <= (int) Math.floor(bb.maxY); y++) {
                for (int z = (int) Math.floor(bb.minZ); z <= (int) Math.floor(bb.maxZ); z++) {
                    if (level.getBlockState(new BlockPos(x, y, z)).getBlock() instanceof WebBlock) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Легитный JumpReset (LiquidBounce 26.3 VelocityJumpReset):
     * вызывается из KeyboardInputMixin.tick().
     */
    public static boolean consumeJumpReset(LocalPlayer player) {
        if (!isVelocityJumpResetActive() || player == null || !player.isAlive()) {
            return false;
        }
        if (player.hurtTime != 9 || !player.onGround() || !player.isSprinting()
                || player.isInWater() || player.isInLava() || player.isFallFlying()) {
            return false;
        }
        if (jumpResetTicks < 2) {
            return false;
        }
        int chance = ModConfig.clamp(ModConfig.velocityJumpChance, 10, 100);
        if (chance < 100 && ThreadLocalRandom.current().nextInt(100) >= chance) {
            return false;
        }
        jumpResetTicks = 0;
        return true;
    }

    /**
     * Вызывается из ConnectionMixin (может быть Netty-поток).
     */
    public static boolean onVelocity2371Incoming(Packet<?> packet) {
        if (!isVelocity2371Active()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc != null ? mc.player : null;
        if (player == null || !player.isAlive()) {
            return false;
        }

        if (packet instanceof ClientboundDisconnectPacket
                || packet instanceof ClientboundRespawnPacket
                || packet instanceof ClientboundLoginPacket
                || packet instanceof ClientboundPlayerPositionPacket) {
            resetVelocity2371(true);
            return false;
        }

        if (packet instanceof ClientboundBlockUpdatePacket blk && vel2371WaitForUpdate) {
            BlockPos hitPos = vel2371LastHitPos;
            if (blk.getPos().equals(player.blockPosition()) || (hitPos != null && blk.getPos().equals(hitPos))) {
                vel2371WaitForPing = true;
                vel2371NeedClick = false;
            }
            return false;
        }

        if (vel2371Delay && !vel2371WaitForUpdate) {
            return IncomingPacketQueue.enqueue(packet);
        }

        if (vel2371WaitForUpdate) {
            return false;
        }

        if (packet instanceof ClientboundDamageEventPacket dmg && dmg.entityId() == player.getId()) {
            vel2371CancelNext = true;
            return false;
        }

        boolean isOwnVelocity = (packet instanceof ClientboundSetEntityMotionPacket mot && mot.id() == player.getId())
                || (packet instanceof ClientboundExplodePacket exp && exp.playerKnockback().isPresent());

        if (vel2371CancelNext && isOwnVelocity) {
            vel2371CancelNext = false;
            if (!SetbackTracker.hasPassed(300L)) {
                return false;
            }
            vel2371Delay = true;
            vel2371NeedClick = true;
            return true;
        }
        return false;
    }

    public static boolean onVelocity2371Outgoing(Packet<?> packet) {
        if (!isVelocity2371Active()) {
            return false;
        }
        if (packet instanceof ServerboundInteractPacket
                || packet instanceof ServerboundAttackPacket
                || packet instanceof ServerboundSpectatorActionPacket
                || packet instanceof ServerboundUseItemOnPacket) {
            vel2371ShouldSkip = true;
            return false;
        }
        if (packet instanceof ServerboundMovePlayerPacket move && vel2371WaitForUpdate) {
            if (move.hasPosition()) {
                return true;
            }
            if (packet instanceof ServerboundMovePlayerPacket.Rot) {
                vel2371SentRotThisTick = true;
            }
            return false;
        }
        if (packet instanceof ServerboundPongPacket && vel2371WaitForPing) {
            vel2371WaitForPing = false;
            vel2371WaitForUpdate = false;
            return false;
        }
        return false;
    }

    public static boolean canGrimSkipVelocity(LocalPlayer player) {
        if (!isVelocityGrimSkipActive()) {
            return false;
        }
        if (player == null || player.level() == null || !SetbackTracker.hasPassed(300L)) {
            return false;
        }
        if (player.onClimbable() || player.isFallFlying()) {
            return true;
        }
        return isInsideSolidBlock(player);
    }

    private static boolean isInsideSolidBlock(LocalPlayer player) {
        AABB bb = player.getBoundingBox().deflate(0.01);
        int minX = (int) Math.floor(bb.minX);
        int minY = (int) Math.floor(bb.minY);
        int minZ = (int) Math.floor(bb.minZ);
        int maxX = (int) Math.ceil(bb.maxX);
        int maxY = (int) Math.ceil(bb.maxY);
        int maxZ = (int) Math.ceil(bb.maxZ);
        Level level = player.level();
        for (int x = minX; x < maxX; x++) {
            for (int y = minY; y < maxY; y++) {
                for (int z = minZ; z < maxZ; z++) {
                    BlockPos bp = new BlockPos(x, y, z);
                    BlockState st = level.getBlockState(bp);
                    if (!st.isAir() && st.isSuffocating(level, bp)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isSafeVelocityClickItem(ItemStack st) {
        if (st == null || st.isEmpty()) return true;
        if (st.getItem() instanceof BucketItem) return false;
        return !st.is(Items.FLINT_AND_STEEL)
                && !st.is(Items.FIRE_CHARGE)
                && !st.is(Items.END_CRYSTAL)
                && !st.is(Items.ENDER_PEARL)
                && !st.is(Items.FIREWORK_ROCKET)
                && !st.is(Items.WIND_CHARGE);
    }

    private static void tickGrimVelocity(LocalPlayer player) {
        // Mio Grim STOP_DESTROY_BLOCK компенсация (без дублирующего PosRot — защита от GrimAC 2.3.75 TickTimer + BadPacketsV)
        if (isVelocityMioGrimActive()) {
            if (mioGrimCompPending) {
                mioGrimCompPending = false;
                BlockPos target = findMioCompensationBlock(player);
                if (target != null && player.connection != null) {
                    final BlockPos fTarget = target.immutable();
                    PostRotationExecutor.schedulePriority(() -> {
                        Minecraft m = Minecraft.getInstance();
                        LocalPlayer lp = m.player;
                        if (lp == null || lp.connection == null || !lp.isAlive()) return;
                        LavaSpoofState.sendingInternalPacket = true;
                        try {
                            lp.connection.send(new ServerboundPlayerActionPacket(
                                    ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK,
                                    fTarget,
                                    Direction.DOWN,
                                    nextPredictionSequence(lp.level())
                            ));
                        } finally {
                            LavaSpoofState.sendingInternalPacket = false;
                        }
                    });
                }
            }
            return;
        }
        mioGrimCompPending = false;

        if (isVelocity2371Active()) {
            if (!SetbackTracker.hasPassed(250L)) {
                resetVelocity2371(true);
                return;
            }
            if (vel2371NeedClick) {
                if (vel2371ShouldSkip || player.isUsingItem() || !isSafeVelocityClickItem(player.getMainHandItem())) {
                    resetVelocity2371(true);
                    return;
                }
                Minecraft mc = Minecraft.getInstance();
                MultiPlayerGameMode gm = mc.gameMode;
                if (gm != null && mc.level != null && player.connection != null) {
                    Vec3 eye = player.getEyePosition();
                    Vec3 downEnd = eye.add(0.0, -4.5, 0.0);
                    BlockHitResult hit = mc.level.clip(new ClipContext(
                            eye, downEnd, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player
                    ));
                    if (hit.getType() == HitResult.Type.BLOCK
                            && hit.getBlockPos().relative(hit.getDirection()).equals(player.blockPosition())) {
                        vel2371Delay = false;
                        vel2371LastHitPos = hit.getBlockPos();
                        IncomingPacketQueue.flushAllOnMainThread();
                        // Без дублирующих Rot/StatusOnly пакетов (GrimAC 2.3.75 TickTimer):
                        // запрашиваем pitch=90° в RotationManager, клик выполняем в PreSend ДО штатного MovePlayerPacket,
                        // и только ПОСЛЕ клика переводим vel2371WaitForUpdate=true (иначе LocalPlayerMixin сбросит задачу!)
                        RotationManager.request("Vel2371", RotationManager.PRIO_PEARL_PHASE, player.getYRot(), 90.0F, 2, false);
                        final BlockHitResult fHit = hit;
                        PostRotationExecutor.schedulePriority(() -> {
                            Minecraft m = Minecraft.getInstance();
                            LocalPlayer lp = m.player;
                            MultiPlayerGameMode mgm = m.gameMode;
                            if (lp == null || mgm == null || !lp.isAlive()) {
                                resetVelocity2371(false);
                                return;
                            }
                            InteractionResult res = mgm.useItemOn(lp, InteractionHand.MAIN_HAND, fHit);
                            if (res instanceof InteractionResult.Success) {
                                lp.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
                            }
                            PostRotationExecutor.markBlockAction();
                            vel2371FreezeTicks = 0;
                            vel2371WaitForUpdate = true;
                        });
                        vel2371FreezeTicks = 0;
                        vel2371NeedClick = false;
                    } else {
                        vel2371FreezeTicks++;
                        if (vel2371FreezeTicks > 4) {
                            resetVelocity2371(true);
                        }
                    }
                } else {
                    resetVelocity2371(true);
                }
            } else if (vel2371Delay && !vel2371WaitForUpdate) {
                vel2371FreezeTicks++;
                if (vel2371FreezeTicks > 4) {
                    resetVelocity2371(true);
                }
            }

            if (vel2371WaitForUpdate) {
                vel2371FreezeTicks++;
                player.setDeltaMovement(Vec3.ZERO);
                if (vel2371FreezeTicks > VEL2371_MAX_FREEZE) {
                    resetVelocity2371(true);
                }
            }
            vel2371ShouldSkip = false;
            return;
        }

        // Режим GRIM_SKIP (BepHax)
        if (grimVelocityFreezeTicks > 0) {
            if (!SetbackTracker.hasPassed(250L)) {
                grimVelocityFreezeTicks = 0;
                return;
            }
            grimVelocityFreezeTicks--;
            player.setDeltaMovement(Vec3.ZERO);
        }
    }

    // === 3. Grim NoFall 2.3.71 (LiquidBounce NoFallGrim2371MC19) ===

    private static void tickGrimNoFall(LocalPlayer player) {
        if (!ModConfig.noFallEnabled || ModConfig.noFallMode != 1
                || player.isFallFlying() || player.isInWater() || player.isInLava()
                || player.onClimbable() || player.isPassenger() || player.getAbilities().flying) {
            grimNoFallArmed = false;
            grimNoFallNeedJump = false;
            return;
        }
        if (!player.onGround() && player.fallDistance >= 2.5F) {
            grimNoFallArmed = true;
        }
    }

    public static boolean handleGrimNoFallPreSendPosition(LocalPlayer player) {
        if (!ModConfig.noFallEnabled || ModConfig.noFallMode != 1 || !grimNoFallArmed) {
            return false;
        }
        if (player == null || !player.onGround() || player.connection == null) {
            return false;
        }
        grimNoFallArmed = false;
        grimNoFallNeedJump = true;
        LavaSpoofState.sendingInternalPacket = true;
        try {
            player.connection.send(new ServerboundMovePlayerPacket.StatusOnly(true, player.horizontalCollision));
        } finally {
            LavaSpoofState.sendingInternalPacket = false;
        }
        return true;
    }

    public static boolean consumeGrimNoFallJump() {
        if (!grimNoFallNeedJump) {
            return false;
        }
        grimNoFallNeedJump = false;
        return true;
    }

    // === 5. GrimAirPlace ===

    public static boolean tryGrimAirPlace(Minecraft mc) {
        if (!ModConfig.grimAirPlaceEnabled || airPlaceCooldown > 0) {
            return false;
        }
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.gui.screen() != null || !player.isAlive()) {
            return false;
        }
        if (mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK) {
            return false;
        }
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty() || !(held.getItem() instanceof BlockItem)) {
            return false;
        }

        double range = 4.2;
        Vec3 targetVec = player.getEyePosition().add(player.getLookAngle().scale(range));
        BlockPos placePos = BlockPos.containing(targetVec);
        if (!mc.level.getBlockState(placePos).canBeReplaced()) {
            return false;
        }
        if (player.getBoundingBox().intersects(new AABB(placePos))) {
            return false;
        }

        sendGrimAirPlacePackets(player, placePos, Direction.UP);
        airPlaceCooldown = 4;
        return true;
    }

    public static void sendGrimAirPlacePackets(LocalPlayer player, BlockPos placePos, Direction face) {
        if (player == null || player.connection == null) {
            return;
        }
        BlockHitResult wireHit = new BlockHitResult(Vec3.atCenterOf(placePos), face, placePos, false);
        int seq = nextPredictionSequence(player.level());
        LavaSpoofState.sendingInternalPacket = true;
        try {
            player.connection.send(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN
            ));
            player.connection.send(new ServerboundUseItemOnPacket(InteractionHand.OFF_HAND, wireHit, seq));
            player.swing(InteractionHand.OFF_HAND, SwingAnimation.DEFAULT, false);
            player.connection.send(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN
            ));
        } finally {
            LavaSpoofState.sendingInternalPacket = false;
        }
    }

    public static int nextPredictionSequence(Level level) {
        if (level == null) return 0;
        try {
            if (!seqLookupDone) {
                seqLookupDone = true;
                try {
                    getPredictionMethod = level.getClass().getMethod("getBlockStatePredictionHandler");
                } catch (NoSuchMethodException ignored) {
                    for (Method m : level.getClass().getMethods()) {
                        if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().contains("Prediction")) {
                            getPredictionMethod = m;
                            break;
                        }
                    }
                }
                if (getPredictionMethod != null) {
                    Class<?> predCls = getPredictionMethod.getReturnType();
                    try {
                        startUpdateMethod = predCls.getMethod("startUpdating");
                    } catch (NoSuchMethodException ignored) {
                        for (Method pm : predCls.getMethods()) {
                            if (pm.getDeclaringClass() != Object.class
                                    && pm.getParameterCount() == 0
                                    && pm.getReturnType() == predCls) {
                                startUpdateMethod = pm;
                                break;
                            }
                        }
                    }
                    try {
                        currentSequenceMethod = predCls.getMethod("currentSequence");
                    } catch (NoSuchMethodException ignored) {
                        for (Method pm : predCls.getMethods()) {
                            if (pm.getDeclaringClass() != Object.class
                                    && !"hashCode".equals(pm.getName())
                                    && pm.getParameterCount() == 0
                                    && pm.getReturnType() == int.class) {
                                currentSequenceMethod = pm;
                                break;
                            }
                        }
                    }
                }
            }
            if (getPredictionMethod != null && currentSequenceMethod != null) {
                Object handler = getPredictionMethod.invoke(level);
                if (handler != null) {
                    if (startUpdateMethod != null) {
                        Object started = startUpdateMethod.invoke(handler);
                        int seq = (Integer) currentSequenceMethod.invoke(started);
                        if (started instanceof AutoCloseable closeable) {
                            closeable.close();
                        }
                        return seq;
                    }
                    return (Integer) currentSequenceMethod.invoke(handler);
                }
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    // === 6. GrimScaffold ===

    private static void tickGrimScaffold(LocalPlayer player) {
        if (!ModConfig.grimScaffoldEnabled || scaffoldCooldown > 0) {
            if (!ModConfig.grimScaffoldEnabled) {
                RotationManager.clearOwner(SCAFFOLD_OWNER);
            }
            return;
        }
        if (!SetbackTracker.hasPassed(220L)) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        MultiPlayerGameMode gm = mc.gameMode;
        if (gm == null || mc.level == null || mc.gui.screen() != null
                || player.isFallFlying() || player.isPassenger() || AutoEat.isEatingNow() || BedrockBreaker.isActive()) {
            return;
        }

        BlockPos below = BlockPos.containing(player.getX(), player.getY() - 0.5, player.getZ());
        if (!mc.level.getBlockState(below).canBeReplaced()) {
            return;
        }

        int blockSlot = findHotbarBlockSlot(player);
        if (blockSlot == -1) {
            return;
        }

        BlockHitResult neighborHit = findNeighborHit(mc.level, below);
        Vec3 aimPoint = neighborHit != null ? neighborHit.getLocation() : Vec3.atCenterOf(below);

        Vec3 predEye = RotationManager.predictSelfEyePos(player);
        float yaw = RotationManager.getYawTo(predEye, aimPoint);
        float pitch = RotationManager.getPitchTo(predEye, aimPoint);
        final BlockHitResult fNeighborHit = neighborHit;
        final BlockPos fBelow = below.immutable();
        final Vec3 fAim = aimPoint;
        final int fBlockSlot = blockSlot;
        boolean granted = RotationManager.request(SCAFFOLD_OWNER, RotationManager.PRIO_SCAFFOLD, yaw, pitch, 3, false, lp -> {
            Vec3 postEye = lp.getEyePosition();
            return new float[]{
                    RotationManager.getYawTo(postEye, fAim),
                    RotationManager.getPitchTo(postEye, fAim)
            };
        });
        if (!granted) {
            return;
        }

        PostRotationExecutor.schedule(() -> {
            Minecraft m = Minecraft.getInstance();
            LocalPlayer lp = m.player;
            MultiPlayerGameMode mgm = m.gameMode;
            if (!ModConfig.grimScaffoldEnabled || lp == null || mgm == null || !lp.isAlive()) {
                return;
            }
            if (ModConfig.moveFixEnabled && (PostRotationExecutor.hasBlockActionThisTick() || PostRotationExecutor.hasEntityActionThisTick())) {
                return;
            }
            if (ModConfig.moveFixEnabled && fNeighborHit != null
                    && !RotationManager.isServerAimedAtBlock(lp, lp.getEyePosition(), fNeighborHit.getBlockPos(), 4.8, true)) {
                return;
            }
            boolean swapped = SlotManager.acquireSilent(lp, SCAFFOLD_OWNER, fBlockSlot);
            if (!swapped) {
                return;
            }
            try {
                if (fNeighborHit != null) {
                    mgm.useItemOn(lp, InteractionHand.MAIN_HAND, fNeighborHit);
                } else {
                    sendGrimAirPlacePackets(lp, fBelow, Direction.UP);
                }
                PostRotationExecutor.markBlockAction();
                scaffoldCooldown = 1;
            } finally {
                SlotManager.release(lp);
            }
        });
    }

    private static BlockHitResult findNeighborHit(Level level, BlockPos target) {
        for (Direction dir : Direction.values()) {
            BlockPos neighbor = target.relative(dir);
            if (!level.getBlockState(neighbor).canBeReplaced()) {
                Direction placeFace = dir.getOpposite();
                Vec3 hitVec = Vec3.atCenterOf(neighbor).add(
                        placeFace.getStepX() * 0.5,
                        placeFace.getStepY() * 0.5,
                        placeFace.getStepZ() * 0.5
                );
                return new BlockHitResult(hitVec, placeFace, neighbor, false);
            }
        }
        return null;
    }

    private static int findHotbarBlockSlot(LocalPlayer player) {
        ItemStack held = player.getMainHandItem();
        if (!held.isEmpty() && held.getItem() instanceof BlockItem) {
            return player.getInventory().getSelectedSlot();
        }
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.getInventory().getItem(i);
            if (!st.isEmpty() && st.getItem() instanceof BlockItem) {
                return i;
            }
        }
        return -1;
    }

    // === 8. VisualRangeNotifier ===

    private static void tickVisualRange(LocalPlayer player) {
        if (!ModConfig.visualRangeNotifierEnabled) {
            SEEN_PLAYERS.clear();
            lastVisualLevel = null;
            return;
        }
        Level level = player.level();
        if (level == null) {
            return;
        }
        if (lastVisualLevel != level) {
            lastVisualLevel = level;
            SEEN_PLAYERS.clear();
            for (Player other : level.players()) {
                if (other != player && !other.isSpectator()) {
                    SEEN_PLAYERS.put(other.getUUID(), other.getScoreboardName());
                }
            }
            return;
        }

        Set<UUID> currentIds = new HashSet<>();
        for (Player other : level.players()) {
            if (other == player || other.isSpectator()) {
                continue;
            }
            UUID id = other.getUUID();
            currentIds.add(id);
            if (!SEEN_PLAYERS.containsKey(id)) {
                String name = other.getScoreboardName();
                SEEN_PLAYERS.put(id, name);
                boolean isFriend = ModConfig.isFriend(name);
                int dist = (int) Math.round(player.distanceTo(other));
                int x = (int) Math.floor(other.getX());
                int y = (int) Math.floor(other.getY());
                int z = (int) Math.floor(other.getZ());
                String prefix = isFriend ? "§b★ Друг " : "§c⚠ Игрок ";
                ChatCommands.sendChat(
                        "§b[Радар] " + prefix + "§f" + name
                                + " §7вошёл в зону §f(" + x + ", " + y + ", " + z + " | " + dist + "м)"
                );
                if (!isFriend) {
                    player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.8F, 1.2F);
                }
            }
        }

        SEEN_PLAYERS.entrySet().removeIf(entry -> {
            if (!currentIds.contains(entry.getKey())) {
                ChatCommands.sendChat("§b[Радар] §7Игрок §f" + entry.getValue() + " §7вышел из зоны видимости.");
                return true;
            }
            return false;
        });
    }
}
