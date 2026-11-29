package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class GrimModules {
    // VisualRangeNotifier state
    private static final Map<UUID, String> SEEN_PLAYERS = new HashMap<>();
    private static Level lastVisualLevel = null;

    // Grim NoSlow DutyCycle state (2 unslowed ticks, 1 slowed tick)
    private static int noSlowDutyTick = 0;
    public static boolean noSlowAllowThisTick = false;

    // Grim Velocity GRIM_SKIP freeze ticks
    public static int grimVelocityFreezeTicks = 0;

    // GrimAirPlace cooldown
    private static int airPlaceCooldown = 0;

    // GrimScaffold cooldown
    private static int scaffoldCooldown = 0;

    // ElytraRecast cooldown
    private static int recastCooldown = 0;

    private GrimModules() {}

    public static void reset() {
        SEEN_PLAYERS.clear();
        lastVisualLevel = null;
        noSlowDutyTick = 0;
        noSlowAllowThisTick = false;
        grimVelocityFreezeTicks = 0;
        airPlaceCooldown = 0;
        scaffoldCooldown = 0;
        recastCooldown = 0;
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
        tickGrimScaffold(player);
        tickElytraRecast(player);
        tickVisualRange(player);
    }

    // === 1. Grim NoSlow (DutyCycle + Grim Web Bypass) ===

    private static void tickGrimNoSlow(LocalPlayer player) {
        if (!ModConfig.noSlowEnabled) {
            noSlowDutyTick = 0;
            noSlowAllowThisTick = false;
            return;
        }

        if (!ModConfig.grimAcModeEnabled) {
            noSlowAllowThisTick = true;
            return;
        }

        // DutyCycle: 2 тика без замедления, 1 тик с ванильным замедлением (обход GrimAC NoSlow)
        if (player.isUsingItem() && !player.isFallFlying()) {
            noSlowAllowThisTick = noSlowDutyTick < 2;
            noSlowDutyTick = (noSlowDutyTick >= 2) ? 0 : (noSlowDutyTick + 1);
        } else {
            noSlowDutyTick = 0;
            noSlowAllowThisTick = false;
        }

        // Grim Web Bypass: отправка ABORT_DESTROY_BLOCK по паутине внутри хитбокса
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

    // === 2. Grim Velocity (GRIM_SKIP) ===

    public static boolean canGrimSkipVelocity(LocalPlayer player) {
        if (player == null || player.level() == null) {
            return false;
        }
        // GrimAC освобождает от проверки откидывания, если игрок на лестнице, летит на элитрах или зажат в блоке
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
        if (grimVelocityFreezeTicks > 0) {
            grimVelocityFreezeTicks--;
            player.setDeltaMovement(Vec3.ZERO);
        }
    }

    // === 3. GrimAirPlace (установка блоков в воздухе через Offhand Swap) ===

    public static boolean tryGrimAirPlace(Minecraft mc) {
        if (!ModConfig.grimAirPlaceEnabled || airPlaceCooldown > 0) {
            return false;
        }
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.gui.screen() != null || !player.isAlive()) {
            return false;
        }
        // Если смотрим на реальный блок — отдаём ванили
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
        LavaSpoofState.sendingInternalPacket = true;
        try {
            player.connection.send(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN
            ));
            player.connection.send(new ServerboundUseItemOnPacket(InteractionHand.OFF_HAND, wireHit, 0));
            player.connection.send(new ServerboundSwingPacket(InteractionHand.OFF_HAND));
            player.connection.send(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN
            ));
        } finally {
            LavaSpoofState.sendingInternalPacket = false;
        }
    }

    // === 4. GrimScaffold (подставка блоков под ноги с обходом GrimAC) ===

    private static void tickGrimScaffold(LocalPlayer player) {
        if (!ModConfig.grimScaffoldEnabled || scaffoldCooldown > 0) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        MultiPlayerGameMode gm = mc.gameMode;
        if (gm == null || mc.level == null || mc.gui.screen() != null || player.isFallFlying() || player.isPassenger()) {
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

        int prevSlot = player.getInventory().getSelectedSlot();
        if (blockSlot != prevSlot) {
            player.getInventory().setSelectedSlot(blockSlot);
            if (gm instanceof CarriedItemSync sync) {
                sync.vv$syncCarriedItem();
            }
        }

        try {
            // Ищем соседний твёрдый блок для легальной опоры
            BlockHitResult neighborHit = findNeighborHit(mc.level, below);
            if (neighborHit != null) {
                gm.useItemOn(player, InteractionHand.MAIN_HAND, neighborHit);
            } else {
                // Если под ногами пустота — используем GrimAirPlace
                sendGrimAirPlacePackets(player, below, Direction.UP);
            }
            scaffoldCooldown = 1;
        } finally {
            if (blockSlot != prevSlot) {
                player.getInventory().setSelectedSlot(prevSlot);
                if (gm instanceof CarriedItemSync sync) {
                    sync.vv$syncCarriedItem();
                }
            }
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

    // === 5. ElytraRecast (Grim-совместимое авто-перераскрытие элитр) ===

    private static void tickElytraRecast(LocalPlayer player) {
        if (!ModConfig.elytraRecastEnabled || recastCooldown > 0) {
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
            // Приземлились с зажатым пробелом -> сразу прыжок и готовность к перераскрытию
            if (player.input.keyPresses.forward()) {
                player.setSprinting(true);
            }
            MovementFeatures.triggerJump(player, false);
            recastCooldown = 1;
        } else if (!player.isFallFlying()) {
            // Чистый пакет START_FALL_FLYING без спуфа координат (совместим с GrimAC)
            player.connection.send(new ServerboundPlayerCommandPacket(
                    player,
                    ServerboundPlayerCommandPacket.Action.START_FALL_FLYING
            ));
            player.startFallFlying();
            recastCooldown = 2;
        }
    }

    // === 6. VisualRangeNotifier (оповещение о появлении игроков в зоне прорисовки) ===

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
            // Запоминаем уже видимых игроков при входе в мир, чтобы не спамить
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
