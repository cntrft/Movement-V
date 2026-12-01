package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SlotManager;

import java.util.ArrayDeque;

/**
 * Утилиты и визуал 4.6.0:
 * - Clutch / AutoBucket (MLG водой / паутиной / сеном / рыхлым снегом при падении)
 * - ChorusControl (удержание телепорта плода хоруса до нажатия Shift / отмены)
 * - Avoid (не пускает в огонь, лаву, кактусы, ягоды и пустоту)
 * - AntiLevitation (снимает эффект левитации от шалкеров)
 * - AutoRespawn & AutoReconnect
 * - AntiAFK & AutoWalk
 * - LockSlots (защита слотов хотбара от случайного выброса Q)
 * - Fullbright & Zoom (плавный FOV-зум)
 */
public final class UtilityModules {
    public static final String CLUTCH_OWNER = "Clutch";

    // Clutch state
    private static int clutchCooldown = 0;
    private static BlockPos placedWaterPos = null;
    private static int waterPickupTicks = 0;

    // ChorusControl state
    private static boolean chorusPending = false;
    private static boolean chorusHolding = false;
    private static final ArrayDeque<Packet<?>> CHORUS_QUEUE = new ArrayDeque<>();

    // AutoReconnect state
    private static ServerData lastServerData = null;
    private static ServerAddress lastServerAddress = null;
    private static long disconnectedAtMs = 0L;

    // AntiAFK state
    private static int afkTicks = 0;

    // Fullbright state
    private static boolean appliedNightVision = false;

    // Zoom state
    private static float currentZoomFactor = 1.0F;

    private UtilityModules() {}

    public static void reset() {
        clutchCooldown = 0;
        placedWaterPos = null;
        waterPickupTicks = 0;
        releaseChorus(false);
        afkTicks = 0;
        currentZoomFactor = 1.0F;
        RotationManager.clearOwner(CLUTCH_OWNER);
    }

    public static void tick(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        if (clutchCooldown > 0) clutchCooldown--;
        if (waterPickupTicks > 0) waterPickupTicks--;

        // Запоминаем текущий сервер для AutoReconnect
        if (mc != null && mc.getCurrentServer() != null) {
            ServerData sd = mc.getCurrentServer();
            lastServerData = sd;
            lastServerAddress = ServerAddress.parseString(sd.ip);
            disconnectedAtMs = 0L;
        }

        // AutoRespawn
        if (ModConfig.autoRespawnEnabled && mc != null && mc.gui.screen() instanceof DeathScreen && player != null) {
            player.respawn();
            mc.gui.setScreen(null);
            return;
        }

        if (player == null || !player.isAlive() || mc.level == null) {
            return;
        }

        BetterTooltips.tick(player);
        tickFullbright(player);
        tickAntiLevitation(player);
        tickClutch(player, mc);
        tickChorusControl(player);
        tickAntiAfk(player, mc);
    }

    /**
     * Вызывается из ScreenMixin / Minecraft тика на экране отключения.
     */
    public static void tickDisconnectedScreen(Minecraft mc) {
        if (!ModConfig.autoReconnectEnabled || mc == null || !(mc.gui.screen() instanceof DisconnectedScreen)) {
            disconnectedAtMs = 0L;
            return;
        }
        if (lastServerData == null || lastServerAddress == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (disconnectedAtMs == 0L) {
            disconnectedAtMs = now;
            return;
        }
        long delayMs = ModConfig.clamp(ModConfig.autoReconnectDelaySec, 2, 60) * 1000L;
        if (now - disconnectedAtMs >= delayMs) {
            disconnectedAtMs = 0L;
            ConnectScreen.startConnecting(new TitleScreen(), mc, lastServerAddress, lastServerData, false, null);
        }
    }

    // === 1. Fullbright ===

    private static void tickFullbright(LocalPlayer player) {
        if (ModConfig.fullbrightEnabled) {
            if (!player.hasEffect(MobEffects.NIGHT_VISION)
                    || player.getEffect(MobEffects.NIGHT_VISION).getDuration() < 220) {
                player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 400, 0, false, false, false));
                appliedNightVision = true;
            }
        } else if (appliedNightVision) {
            appliedNightVision = false;
            player.removeEffect(MobEffects.NIGHT_VISION);
        }
    }

    // === 2. AntiLevitation ===

    private static void tickAntiLevitation(LocalPlayer player) {
        if (ModConfig.antiLevitationEnabled && player.hasEffect(MobEffects.LEVITATION)) {
            player.removeEffect(MobEffects.LEVITATION);
            Vec3 dm = player.getDeltaMovement();
            if (dm.y > 0.0) {
                player.setDeltaMovement(dm.x, 0.0, dm.z);
            }
        }
    }

    // === 3. Clutch / AutoBucket (MLG) ===

    private static void tickClutch(LocalPlayer player, Minecraft mc) {
        if (!ModConfig.clutchEnabled || mc.gameMode == null || player.isFallFlying()
                || player.isInWater() || player.isInLava() || player.getAbilities().flying
                || LavaSpoofState.isActive()) {
            return;
        }

        // Подбираем воду обратно после удачного MLG
        if (placedWaterPos != null && waterPickupTicks == 0 && player.onGround()) {
            int bucketSlot = findHotbarItem(player, Items.BUCKET);
            if (bucketSlot != -1 && player.getEyePosition().distanceToSqr(Vec3.atCenterOf(placedWaterPos)) <= 20.25) {
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(placedWaterPos), Direction.UP, placedWaterPos, false);
                if (SlotManager.acquireSilent(player, CLUTCH_OWNER, bucketSlot)) {
                    try {
                        mc.gameMode.useItem(player, InteractionHand.MAIN_HAND);
                    } finally {
                        SlotManager.release(player);
                    }
                }
            }
            placedWaterPos = null;
            return;
        }

        if (clutchCooldown > 0 || player.onGround() || player.fallDistance < 3.2F || player.getDeltaMovement().y > -0.35) {
            return;
        }

        // Проверяем, близко ли земля (до 3.8 блоков вниз)
        Vec3 eye = player.getEyePosition();
        BlockHitResult hit = mc.level.clip(new ClipContext(
                eye, eye.add(0.0, -4.8, 0.0), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player
        ));
        if (hit.getType() != HitResult.Type.BLOCK || hit.getDirection() != Direction.UP) {
            return;
        }
        double distToFloor = player.getY() - (hit.getBlockPos().getY() + 1.0);
        if (distToFloor > 3.6 || distToFloor < 0.0) {
            return;
        }

        boolean isNether = mc.level.dimension() == Level.NETHER;
        int clutchSlot = -1;
        boolean isWater = false;
        if (!isNether) {
            clutchSlot = findHotbarItem(player, Items.WATER_BUCKET);
            if (clutchSlot != -1) isWater = true;
        }
        if (clutchSlot == -1) clutchSlot = findHotbarItem(player, Items.COBWEB);
        if (clutchSlot == -1) clutchSlot = findHotbarItem(player, Items.POWDER_SNOW_BUCKET);
        if (clutchSlot == -1) clutchSlot = findHotbarItem(player, Items.HAY_BLOCK);
        if (clutchSlot == -1) clutchSlot = findHotbarItem(player, Items.SLIME_BLOCK);
        if (clutchSlot == -1) return;

        RotationManager.request(CLUTCH_OWNER, RotationManager.PRIO_PEARL_PHASE - 2, player.getYRot(), 90.0F, 2, true);
        if (!SlotManager.acquireSilent(player, CLUTCH_OWNER, clutchSlot)) return;

        float prevPitch = player.getXRot();
        try {
            player.setXRot(90.0F);
            MultiPlayerGameMode gm = mc.gameMode;
            if (isWater) {
                LavaSpoofState.sendingInternalUseItem = true;
                try {
                    gm.useItem(player, InteractionHand.MAIN_HAND);
                } finally {
                    LavaSpoofState.sendingInternalUseItem = false;
                }
                placedWaterPos = hit.getBlockPos().above();
                waterPickupTicks = 6;
            } else {
                gm.useItemOn(player, InteractionHand.MAIN_HAND, hit);
            }
            player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
            clutchCooldown = 10;
        } finally {
            player.setXRot(prevPitch);
            SlotManager.release(player);
        }
    }

    // === 4. ChorusControl ===

    public static void onFinishUsingItem(ItemStack stack) {
        if (ModConfig.chorusControlEnabled && stack != null && stack.is(Items.CHORUS_FRUIT)) {
            chorusPending = true;
        }
    }

    public static boolean onChorusIncoming(Packet<?> packet) {
        if (!ModConfig.chorusControlEnabled || !chorusPending) {
            return false;
        }
        if (packet instanceof ClientboundPlayerPositionPacket) {
            chorusPending = false;
            chorusHolding = true;
            ChatCommands.sendChat("§b[ChorusControl] §aТелепорт удержан — нажмите Shift, чтобы переместиться.");
            return false;
        }
        return false;
    }

    public static boolean onChorusOutgoing(Packet<?> packet) {
        if (!ModConfig.chorusControlEnabled || !chorusHolding) {
            return false;
        }
        if (packet instanceof ServerboundMovePlayerPacket || packet instanceof ServerboundAcceptTeleportationPacket) {
            if (CHORUS_QUEUE.size() < 200) {
                CHORUS_QUEUE.addLast(packet);
            }
            return true;
        }
        return false;
    }

    private static void tickChorusControl(LocalPlayer player) {
        if (!ModConfig.chorusControlEnabled) {
            if (chorusHolding) releaseChorus(true);
            chorusPending = false;
            return;
        }
        if (chorusHolding && player.isShiftKeyDown()) {
            releaseChorus(true);
        }
    }

    public static void releaseChorus(boolean sendQueued) {
        chorusPending = false;
        chorusHolding = false;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc != null ? mc.player : null;
        if (sendQueued && player != null && player.connection != null && !CHORUS_QUEUE.isEmpty()) {
            LavaSpoofState.sendingInternalPacket = true;
            try {
                while (!CHORUS_QUEUE.isEmpty()) {
                    player.connection.send(CHORUS_QUEUE.pollFirst());
                }
            } finally {
                LavaSpoofState.sendingInternalPacket = false;
            }
        } else {
            CHORUS_QUEUE.clear();
        }
    }

    // === 5. Avoid (огонь, лава, кактус, сладкие ягоды) ===

    public static boolean shouldAvoidBlock(Block block) {
        if (!ModConfig.avoidEnabled || block == null) {
            return false;
        }
        return block == Blocks.FIRE
                || block == Blocks.SOUL_FIRE
                || block == Blocks.CAMPFIRE
                || block == Blocks.SOUL_CAMPFIRE
                || block == Blocks.MAGMA_BLOCK
                || block == Blocks.CACTUS
                || block == Blocks.SWEET_BERRY_BUSH
                || block == Blocks.WITHER_ROSE;
    }

    // === 6. AntiAFK & AutoWalk ===

    private static void tickAntiAfk(LocalPlayer player, Minecraft mc) {
        if (!ModConfig.antiAfkEnabled || mc.gui.screen() != null) {
            afkTicks = 0;
            return;
        }
        afkTicks++;
        if (afkTicks >= 200) {
            afkTicks = 0;
            if (player.onGround()) {
                player.jumpFromGround();
            }
            player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
        }
    }

    // === 7. LockSlots ===

    public static boolean isSlotLocked(int hotbarSlot) {
        if (!ModConfig.lockSlotsEnabled || hotbarSlot < 0 || hotbarSlot > 8) {
            return false;
        }
        return (ModConfig.lockedSlotsMask & (1 << hotbarSlot)) != 0;
    }

    public static void toggleSlotLock(int hotbarSlot) {
        if (hotbarSlot < 0 || hotbarSlot > 8) return;
        ModConfig.lockedSlotsMask ^= (1 << hotbarSlot);
        ModConfig.save();
    }

    // === 8. Zoom ===

    public static float applyZoomFov(float originalFov) {
        float target = ModConfig.zoomEnabled
                ? (1.0F / (ModConfig.clamp(ModConfig.zoomFactorTenths, 15, 80) / 10.0F))
                : 1.0F;
        currentZoomFactor += (target - currentZoomFactor) * 0.25F;
        if (Math.abs(currentZoomFactor - 1.0F) < 0.005F && !ModConfig.zoomEnabled) {
            currentZoomFactor = 1.0F;
            return originalFov;
        }
        return originalFov * currentZoomFactor;
    }

    private static int findHotbarItem(LocalPlayer player, net.minecraft.world.item.Item item) {
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(item)) return i;
        }
        return -1;
    }
}
