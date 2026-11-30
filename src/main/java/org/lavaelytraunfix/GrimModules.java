package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundSpectatorActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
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
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;
import org.lavaelytraunfix.core.SlotManager;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class GrimModules {
    public static final String SCAFFOLD_OWNER = "GrimScaffold";

    private static final Map<UUID, String> SEEN_PLAYERS = new HashMap<>();
    private static Level lastVisualLevel = null;

    // Grim NoSlow state (Grim-2.3.71 / DutyCycle)
    private static int noSlowDutyTick = 0;
    public static boolean noSlowAllowThisTick = false;

    // Grim Velocity GRIM_SKIP freeze ticks
    public static int grimVelocityFreezeTicks = 0;

    // Grim Velocity 2.3.71 state (LiquidBounce VelocityGrim2371)
    private static volatile boolean vel2371CancelNext = false;
    private static volatile boolean vel2371Delay = false;
    private static volatile boolean vel2371NeedClick = false;
    private static volatile boolean vel2371WaitForUpdate = false;
    private static volatile boolean vel2371WaitForPing = false;
    private static volatile boolean vel2371ShouldSkip = false;
    private static int vel2371FreezeTicks = 0;
    private static final int VEL2371_MAX_FREEZE = 15;

    // Grim NoFall 2.3.71 state (LiquidBounce NoFallGrim2371MC19)
    private static boolean grimNoFallArmed = false;
    private static boolean grimNoFallNeedJump = false;

    private static int airPlaceCooldown = 0;
    private static int scaffoldCooldown = 0;
    private static int recastCooldown = 0;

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
        resetVelocity2371(false);
        grimNoFallArmed = false;
        grimNoFallNeedJump = false;
        airPlaceCooldown = 0;
        scaffoldCooldown = 0;
        recastCooldown = 0;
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
        if (flushIncoming) {
            IncomingPacketQueue.flushAllOnMainThread();
        }
    }

    public static void tick(LocalPlayer player) {
        if (airPlaceCooldown > 0) airPlaceCooldown--;
        if (scaffoldCooldown > 0) scaffoldCooldown--;
        if (recastCooldown > 0) recastCooldown--;

        if (player == null || !player.isAlive()) {
            reset();
            return;
        }

        tickGrimNoSlow(player);
        tickGrimVelocity(player);
        tickGrimNoFall(player);
        tickGrimCollideSpeed(player);
        tickGrimScaffold(player);
        tickElytraRecast(player);
        tickVisualRange(player);
    }

    // === 1. Grim NoSlow (Grim-2.3.71 / DutyCycle + Web Bypass) ===

    private static void tickGrimNoSlow(LocalPlayer player) {
        if (!ModConfig.noSlowEnabled) {
            noSlowDutyTick = 0;
            noSlowAllowThisTick = false;
            return;
        }

        if (ModConfig.noSlowMode == 0) {
            noSlowAllowThisTick = true;
            return;
        }

        if (player.isUsingItem() && !player.isFallFlying()) {
            if (ModConfig.noSlowMode == 1) {
                // Grim 2.3.71 (LiquidBounce NoSlowSharedGrim2371):
                // 2 тика без замедления с отправкой UseItemPacket(sequence), 1 тик с ванильным замедлением
                noSlowAllowThisTick = noSlowDutyTick < 2;
                if (noSlowAllowThisTick && player.connection != null) {
                    int seq = nextPredictionSequence(player.level());
                    LavaSpoofState.sendingInternalPacket = true;
                    try {
                        player.connection.send(new ServerboundUseItemPacket(
                                player.getUsedItemHand(),
                                seq,
                                RotationManager.getLastSentYaw(),
                                RotationManager.getLastSentPitch()
                        ));
                    } finally {
                        LavaSpoofState.sendingInternalPacket = false;
                    }
                }
                noSlowDutyTick = (noSlowDutyTick >= 2) ? 0 : (noSlowDutyTick + 1);
            } else {
                // DutyCycle (BepHax): 2 тика без замедления, 1 тик с ванильным замедлением
                noSlowAllowThisTick = noSlowDutyTick < 2;
                noSlowDutyTick = (noSlowDutyTick >= 2) ? 0 : (noSlowDutyTick + 1);
            }
        } else {
            noSlowDutyTick = 0;
            noSlowAllowThisTick = false;
        }

        // Grim Web Bypass (NoWebGrim2365 / BepHax): ABORT_DESTROY_BLOCK по паутине в хитбоксе
        if (player.level() != null && player.connection != null) {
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

    // === 2. Grim Velocity (Режим 0: Grim-2.3.71 из LiquidBounce | Режим 1: GRIM_SKIP из BepHax) ===

    public static boolean isVelocity2371Active() {
        return ModConfig.antiVelocityEnabled && ModConfig.velocityMode == 1;
    }

    public static boolean isVelocityGrimSkipActive() {
        return ModConfig.antiVelocityEnabled && ModConfig.velocityMode == 2;
    }

    public static boolean isVelocity2371OwningQueue() {
        return isVelocity2371Active() && (vel2371Delay || vel2371WaitForUpdate);
    }

    /**
     * Вызывается из ConnectionMixin (может быть Netty-поток).
     * Возвращает true, если пакет обработан/отложен модулем Velocity Grim-2.3.71.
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
            if (blk.getPos().equals(player.blockPosition())) {
                vel2371WaitForPing = true;
                vel2371NeedClick = false;
            }
            return false;
        }

        if (vel2371Delay && !vel2371WaitForUpdate) {
            IncomingPacketQueue.enqueue(packet);
            return true;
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
            return true; // Отменяем входящий пакет откидывания
        }
        return false;
    }

    /**
     * Вызывается из ClientCommonPacketListenerMixin.onSendPacket.
     * Возвращает true, если исходящий пакет нужно отменить.
     */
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
        if (packet instanceof ServerboundMovePlayerPacket move && move.hasPosition() && vel2371WaitForUpdate) {
            return true;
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

    private static void tickGrimVelocity(LocalPlayer player) {
        if (isVelocity2371Active()) {
            if (!SetbackTracker.hasPassed(250L)) {
                resetVelocity2371(true);
                return;
            }
            if (vel2371NeedClick && !vel2371ShouldSkip && !player.isUsingItem()) {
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
                        IncomingPacketQueue.flushAllOnMainThread();
                        InteractionResult res = gm.useItemOn(player, InteractionHand.MAIN_HAND, hit);
                        if (res instanceof InteractionResult.Success) {
                            player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
                        }
                        LavaSpoofState.sendingInternalPacket = true;
                        try {
                            if (Math.abs(RotationManager.getLastSentPitch() - 90.0F) > 0.5F) {
                                player.connection.send(new ServerboundMovePlayerPacket.Rot(
                                        player.getYRot(), 90.0F, player.onGround(), player.horizontalCollision
                                ));
                            } else {
                                player.connection.send(new ServerboundMovePlayerPacket.StatusOnly(
                                        player.onGround(), player.horizontalCollision
                                ));
                            }
                        } finally {
                            LavaSpoofState.sendingInternalPacket = false;
                        }
                        vel2371FreezeTicks = 0;
                        vel2371WaitForUpdate = true;
                        vel2371NeedClick = false;
                    } else {
                        // Под ногами нет опоры (в воздухе) — мягко сбрасываем, чтобы не зависнуть
                        vel2371FreezeTicks++;
                        if (vel2371FreezeTicks > 6) {
                            resetVelocity2371(true);
                        }
                    }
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

    /**
     * Вызывается из LocalPlayerMixin.handlePacketEngine перед sendPosition().
     * В момент приземления под GrimAC отправляет StatusOnly(true) и запрашивает легитный микро-прыжок.
     */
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

    // === 4. GrimCollide Speed (LiquidBounce SpeedGrim2373) ===

    private static void tickGrimCollideSpeed(LocalPlayer player) {
        if (!ModConfig.grimCollideSpeedEnabled
                || player.input == null
                || player.isFallFlying()
                || player.isPassenger()
                || player.isInWater()
                || player.isInLava()
                || player.getAbilities().flying) {
            return;
        }
        if (!SetbackTracker.hasPassed(250L)) {
            return;
        }
        boolean moving = player.input.keyPresses.forward()
                || player.input.keyPresses.backward()
                || player.input.keyPresses.left()
                || player.input.keyPresses.right();
        if (!moving) {
            return;
        }

        double boxExpand = ModConfig.clamp(ModConfig.grimCollideBoxTenths, 2, 15) / 10.0;
        AABB box = player.getBoundingBox().inflate(boxExpand);
        int collisions = 0;
        for (Entity e : player.level().getEntities(player, box, ent -> ent instanceof LivingEntity && !(ent instanceof ArmorStand) && ent.isAlive())) {
            if (box.intersects(e.getBoundingBox())) {
                collisions++;
            }
        }
        if (collisions <= 0) {
            return;
        }

        double speedPerEntity = ModConfig.clamp(ModConfig.grimCollideBoostHundredths, 1, 8) / 100.0;
        double boost = speedPerEntity * Math.min(collisions, 4);
        double yawRad = Math.toRadians(player.getYRot());
        player.push(-Math.sin(yawRad) * boost, 0.0, Math.cos(yawRad) * boost);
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
                for (Method m : level.getClass().getMethods()) {
                    if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().contains("Prediction")) {
                        getPredictionMethod = m;
                        Class<?> predCls = m.getReturnType();
                        for (Method pm : predCls.getMethods()) {
                            if (pm.getParameterCount() == 0 && pm.getReturnType() == predCls) {
                                startUpdateMethod = pm;
                            }
                            if (pm.getParameterCount() == 0 && pm.getReturnType() == int.class) {
                                currentSequenceMethod = pm;
                            }
                        }
                        break;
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
                || player.isFallFlying() || player.isPassenger() || AutoEat.isEatingNow()) {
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

        Vec3 eye = player.getEyePosition();
        float yaw = RotationManager.getYawTo(eye, aimPoint);
        float pitch = RotationManager.getPitchTo(eye, aimPoint);
        boolean granted = RotationManager.request(SCAFFOLD_OWNER, RotationManager.PRIO_SCAFFOLD, yaw, pitch, 3, false);
        if (!granted) {
            return;
        }
        if (ModConfig.moveFixEnabled && neighborHit != null
                && !RotationManager.isServerAimedAtBox(eye, new AABB(neighborHit.getBlockPos()), 4.8)) {
            return;
        }

        boolean swapped = SlotManager.acquireSilent(player, SCAFFOLD_OWNER, blockSlot);
        if (!swapped) {
            return;
        }
        try {
            if (neighborHit != null) {
                gm.useItemOn(player, InteractionHand.MAIN_HAND, neighborHit);
            } else {
                sendGrimAirPlacePackets(player, below, Direction.UP);
            }
            scaffoldCooldown = 1;
        } finally {
            SlotManager.release(player);
        }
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

    // === 7. ElytraRecast ===

    private static void tickElytraRecast(LocalPlayer player) {
        if (!ModConfig.elytraRecastEnabled || recastCooldown > 0) {
            return;
        }
        if (!SetbackTracker.hasPassed(350L)) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null
                || player.isPassenger()
                || player.getAbilities().flying
                || player.isInWater()
                || player.isInLava()
                || player.onClimbable()) {
            return;
        }

        if (!LavaSpoofState.hasUsableElytra(player)) {
            return;
        }

        boolean jumpDown = player.input != null && player.input.keyPresses.jump();
        if (!jumpDown) {
            return;
        }

        if (player.onGround()) {
            if (player.input.keyPresses.forward()) {
                player.setSprinting(true);
            }
            MovementFeatures.triggerJump(player, false);
            recastCooldown = 1;
        } else if (!player.isFallFlying()) {
            player.connection.send(new ServerboundPlayerCommandPacket(
                    player,
                    ServerboundPlayerCommandPacket.Action.START_FALL_FLYING
            ));
            player.startFallFlying();
            recastCooldown = 2;
        }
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
