package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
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
import org.lavaelytraunfix.core.PostRotationExecutor;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SlotManager;
import org.lavaelytraunfix.gui.GuiDraw;

import java.util.Locale;

/**
 * Утилиты и визуал 4.7.5:
 * - Clutch / AutoBucket (MLG водой/паутиной/снегом/сеном/слизью с ранним наведением 90° и PostRotationExecutor)
 * - ChorusControl (корректный перехват и отложенное воспроизведение ClientboundPlayerPositionPacket по Shift)
 * - Avoid (огонь, лава, кактусы, ягоды, розы визера + AvoidVoid от падения в пустоту)
 * - AntiLevitation (нативный перехват в LivingEntityMixin.travelInAir без конфликта с сервером)
 * - AutoRespawn & AutoReconnect (кэш адреса + живой таймер на DisconnectedScreen)
 * - AntiAFK & AutoWalk
 * - LockSlots (защита слотов хотбара от случайного выброса Q)
 * - Fullbright (нативная Gamma 15.0 через LightmapRenderStateExtractorMixin, без мигания) & Zoom (плавный FOV + smoothCamera)
 */
public final class UtilityModules {
    public static final String CLUTCH_OWNER = "Clutch";

    // Clutch state
    private static int clutchCooldown = 0;
    private static BlockPos placedWaterPos = null;
    private static int waterPickupTicks = 0;
    private static int waterPickupTimeout = 0;

    // ChorusControl state (thread-safe: Netty <-> Main)
    private static volatile boolean chorusPending = false;
    private static volatile long chorusPendingSinceMs = 0L;
    private static volatile boolean chorusHolding = false;
    private static volatile boolean chorusReplaying = false;
    private static volatile ClientboundPlayerPositionPacket heldChorusTeleport = null;

    // AutoReconnect state
    private static ServerData lastServerData = null;
    private static ServerAddress lastServerAddress = null;
    private static String lastServerIp = null;
    private static long disconnectedAtMs = 0L;

    // AntiAFK state
    private static int afkTicks = 0;

    // Zoom state
    private static float currentZoomFactor = 1.0F;
    private static boolean zoomSmoothActive = false;
    private static boolean prevSmoothCamera = false;

    private UtilityModules() {}

    public static void reset() {
        clutchCooldown = 0;
        placedWaterPos = null;
        waterPickupTicks = 0;
        waterPickupTimeout = 0;
        releaseChorus(false);
        afkTicks = 0;
        currentZoomFactor = 1.0F;
        restoreZoomSmoothCamera();
        RotationManager.clearOwner(CLUTCH_OWNER);
    }

    public static boolean isChorusHolding() {
        return ModConfig.chorusControlEnabled && chorusHolding;
    }

    public static boolean isChorusActiveOrPending() {
        return ModConfig.chorusControlEnabled && (chorusHolding || chorusPending);
    }

    /**
     * Пре-тиковая фаза (в onAiStepHead ДО travel() и RotationManager.tick()):
     * Clutch вовремя задаёт поворот 90° под MoveFix, а AvoidVoid останавливает игрока ДО шага в пустоту.
     */
    public static void tickPreTravel(LocalPlayer player) {
        if (clutchCooldown > 0) clutchCooldown--;
        if (waterPickupTicks > 0) waterPickupTicks--;
        Minecraft mc = Minecraft.getInstance();
        if (player == null || !player.isAlive() || mc == null || mc.level == null) {
            return;
        }
        tickClutch(player, mc);
        tickAvoidVoid(player, mc);
    }

    public static void tick(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();

        // Запоминаем текущий сервер для AutoReconnect (парсим IP только при смене)
        if (mc != null && mc.getCurrentServer() != null) {
            ServerData sd = mc.getCurrentServer();
            if (sd.ip != null && !sd.ip.equals(lastServerIp)) {
                lastServerIp = sd.ip;
                lastServerData = sd;
                lastServerAddress = ServerAddress.parseString(sd.ip);
            } else {
                lastServerData = sd;
            }
            disconnectedAtMs = 0L;
        }

        // AutoRespawn (резерв)
        if (ModConfig.autoRespawnEnabled && mc != null && mc.gui.screen() instanceof DeathScreen && player != null) {
            player.respawn();
            mc.gui.setScreen(null);
            return;
        }

        syncZoomSmoothCamera(mc);

        if (player == null || !player.isAlive() || mc.level == null) {
            return;
        }

        BetterTooltips.tick(player);
        tickChorusControl(player);
        tickAntiAfk(player, mc);
    }

    /**
     * Вызывается из ScreenMixin на каждом кадре сторонних экранов (DeathScreen / DisconnectedScreen).
     */
    public static void onScreenTick(Minecraft mc) {
        if (mc == null || mc.gui == null) return;
        var screen = mc.gui.screen();

        // AutoRespawn прямо с DeathScreen
        if (ModConfig.autoRespawnEnabled && screen instanceof DeathScreen && mc.player != null) {
            mc.player.respawn();
            mc.gui.setScreen(null);
            return;
        }

        // AutoReconnect
        if (!ModConfig.autoReconnectEnabled || !(screen instanceof DisconnectedScreen)) {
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

    /**
     * Рисует живой таймер обратного отсчёта AutoReconnect на DisconnectedScreen.
     */
    public static void renderScreenOverlay(Object graphics, Minecraft mc) {
        if (!ModConfig.autoReconnectEnabled || mc == null || mc.gui == null
                || !(mc.gui.screen() instanceof DisconnectedScreen)
                || lastServerData == null || disconnectedAtMs == 0L) {
            return;
        }
        long delayMs = ModConfig.clamp(ModConfig.autoReconnectDelaySec, 2, 60) * 1000L;
        long remMs = Math.max(0L, delayMs - (System.currentTimeMillis() - disconnectedAtMs));
        String msg = String.format(Locale.US, "AutoReconnect (%s): через %.1fс...", lastServerData.ip, remMs / 1000.0);

        GuiDraw.ensureGraphics(graphics);
        int sw = mc.getWindow().getGuiScaledWidth();
        int tw = mc.font.width(msg);
        int x = (sw - tw) / 2;
        int y = 10;
        int accent = ModConfig.getGuiAccentArgb();
        GuiDraw.fill(graphics, x - 6, y - 3, x + tw + 6, y + 12, 0xCC161520);
        GuiDraw.border(graphics, x - 6, y - 3, x + tw + 6, y + 12, accent);
        GuiDraw.text(graphics, mc.font, msg, x, y, 0xFFF2EDF5);
    }

    // === 3. Clutch / AutoBucket (MLG) ===

    private static void tickClutch(LocalPlayer player, Minecraft mc) {
        if (!ModConfig.clutchEnabled || mc.gameMode == null || player.isFallFlying()
                || player.isInLava() || player.getAbilities().flying
                || LavaSpoofState.isActive()) {
            placedWaterPos = null;
            waterPickupTimeout = 0;
            RotationManager.clearOwner(CLUTCH_OWNER);
            return;
        }

        // Подбираем воду обратно после удачного MLG строго ПОСЛЕ sendPosition() с углом 90°
        if (placedWaterPos != null) {
            waterPickupTimeout++;
            if (waterPickupTimeout > 40) {
                placedWaterPos = null;
                waterPickupTimeout = 0;
                RotationManager.clearOwner(CLUTCH_OWNER);
            } else if (waterPickupTicks == 0 && (player.onGround() || player.isInWater())) {
                final BlockPos pickupPos = placedWaterPos;
                placedWaterPos = null;
                waterPickupTimeout = 0;
                int bucketSlot = findHotbarItem(player, Items.BUCKET);
                if (bucketSlot != -1 && player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pickupPos)) <= 20.25) {
                    RotationManager.request(CLUTCH_OWNER, RotationManager.PRIO_PEARL_PHASE - 2, player.getYRot(), 90.0F, 2, true);
                    final int fBucketSlot = bucketSlot;
                    PostRotationExecutor.schedulePriority(() -> {
                        Minecraft m = Minecraft.getInstance();
                        LocalPlayer lp = m.player;
                        MultiPlayerGameMode gm = m.gameMode;
                        if (lp == null || gm == null || !lp.isAlive()) return;
                        if (SlotManager.acquireSilent(lp, CLUTCH_OWNER, fBucketSlot)) {
                            float prevPitch = lp.getXRot();
                            try {
                                lp.setXRot(RotationManager.getEffectivePitch());
                                LavaSpoofState.sendingInternalUseItem = true;
                                try {
                                    gm.useItem(lp, InteractionHand.MAIN_HAND);
                                } finally {
                                    LavaSpoofState.sendingInternalUseItem = false;
                                }
                                lp.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
                            } finally {
                                lp.setXRot(prevPitch);
                                SlotManager.release(lp);
                            }
                        }
                    });
                }
                return;
            }
        }

        if (player.isInWater() || clutchCooldown > 0 || player.onGround()
                || player.fallDistance < 3.0F || player.getDeltaMovement().y > -0.32) {
            return;
        }

        Vec3 eye = player.getEyePosition();
        BlockHitResult hit = mc.level.clip(new ClipContext(
                eye, eye.add(0.0, -7.2, 0.0), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player
        ));
        if (hit.getType() != HitResult.Type.BLOCK || hit.getDirection() != Direction.UP) {
            return;
        }
        double distToFloor = player.getY() - (hit.getBlockPos().getY() + 1.0);
        if (distToFloor > 6.2 || distToFloor < 0.0) {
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

        // Заранее опускаем серверный взгляд в 90° (работает даже при активных аурах и MoveFix + гуманизации)
        RotationManager.request(CLUTCH_OWNER, RotationManager.PRIO_PEARL_PHASE - 2, player.getYRot(), 90.0F, 2, true);

        if (distToFloor > 3.6) {
            return;
        }

        final int fSlot = clutchSlot;
        final boolean fIsWater = isWater;
        final BlockHitResult fHit = hit;

        // Выполняем постановку через PostRotationExecutor ПОСЛЕ sendPosition(), когда pitch=90° уже ушёл на сервер
        PostRotationExecutor.schedulePriority(() -> {
            Minecraft m = Minecraft.getInstance();
            LocalPlayer lp = m.player;
            MultiPlayerGameMode gm = m.gameMode;
            if (!ModConfig.clutchEnabled || lp == null || gm == null || !lp.isAlive() || lp.isInWater()) {
                return;
            }
            float sentPitch = RotationManager.getEffectivePitch();
            if (Math.abs(sentPitch - 90.0F) > 18.0F && distToFloor > 2.2) {
                return;
            }
            if (!SlotManager.acquireSilent(lp, CLUTCH_OWNER, fSlot)) {
                return;
            }
            float prevPitch = lp.getXRot();
            try {
                lp.setXRot(sentPitch);
                if (fIsWater) {
                    LavaSpoofState.sendingInternalUseItem = true;
                    try {
                        gm.useItem(lp, InteractionHand.MAIN_HAND);
                    } finally {
                        LavaSpoofState.sendingInternalUseItem = false;
                    }
                    placedWaterPos = fHit.getBlockPos().above();
                    waterPickupTicks = 6;
                    waterPickupTimeout = 0;
                } else {
                    gm.useItemOn(lp, InteractionHand.MAIN_HAND, fHit);
                }
                lp.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
                clutchCooldown = 10;
            } finally {
                lp.setXRot(prevPitch);
                SlotManager.release(lp);
            }
        });
    }

    // === 4. ChorusControl (thread-safe, реальная отмена входящего телепорта до нажатия Shift) ===

    public static void onFinishUsingItem(ItemStack stack) {
        if (ModConfig.chorusControlEnabled && stack != null && stack.is(Items.CHORUS_FRUIT)) {
            chorusPending = true;
            chorusPendingSinceMs = System.currentTimeMillis();
        }
    }

    public static boolean onChorusIncoming(Packet<?> packet) {
        if (chorusReplaying || !ModConfig.chorusControlEnabled || packet == null) {
            return false;
        }
        if (packet instanceof ClientboundDisconnectPacket
                || packet instanceof ClientboundRespawnPacket
                || packet instanceof ClientboundLoginPacket) {
            releaseChorus(false);
            return false;
        }
        if (chorusPending && (System.currentTimeMillis() - chorusPendingSinceMs) > 3000L) {
            chorusPending = false;
            chorusPendingSinceMs = 0L;
        }
        if (packet instanceof ClientboundPlayerPositionPacket posPkt) {
            if (chorusPending) {
                chorusPending = false;
                chorusPendingSinceMs = 0L;
                chorusHolding = true;
                heldChorusTeleport = posPkt;
                Minecraft mc = Minecraft.getInstance();
                if (mc != null) {
                    mc.execute(() -> ChatCommands.sendChat("§b[ChorusControl] §aТелепорт удержан — нажмите Shift, чтобы переместиться."));
                }
                return true;
            }
            if (chorusHolding) {
                heldChorusTeleport = posPkt;
                return true;
            }
        }
        return false;
    }

    public static boolean onChorusOutgoing(Packet<?> packet) {
        if (!ModConfig.chorusControlEnabled || !chorusHolding || packet == null) {
            return false;
        }
        return packet instanceof ServerboundMovePlayerPacket
                || packet instanceof ServerboundAcceptTeleportationPacket;
    }

    private static void tickChorusControl(LocalPlayer player) {
        if (!ModConfig.chorusControlEnabled) {
            if (chorusHolding || heldChorusTeleport != null) releaseChorus(true);
            chorusPending = false;
            chorusPendingSinceMs = 0L;
            return;
        }
        if (chorusPending && (System.currentTimeMillis() - chorusPendingSinceMs) > 3000L) {
            chorusPending = false;
            chorusPendingSinceMs = 0L;
        }
        if (chorusHolding && player.isShiftKeyDown()) {
            releaseChorus(true);
        }
    }

    public static void releaseChorus(boolean applyTeleport) {
        chorusPending = false;
        chorusPendingSinceMs = 0L;
        chorusHolding = false;
        ClientboundPlayerPositionPacket pkt = heldChorusTeleport;
        heldChorusTeleport = null;
        if (!applyTeleport || pkt == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        Runnable replay = () -> {
            ClientPacketListener conn = mc.getConnection();
            if (conn == null) return;
            chorusReplaying = true;
            try {
                conn.handleMovePlayer(pkt);
            } catch (Throwable ignored) {
            } finally {
                chorusReplaying = false;
            }
        };
        if (mc.isSameThread()) {
            replay.run();
        } else {
            mc.execute(replay);
        }
    }

    // === 5. Avoid (опасные блоки + AvoidVoid) ===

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

    private static void tickAvoidVoid(LocalPlayer player, Minecraft mc) {
        if (!ModConfig.avoidEnabled || !ModConfig.avoidVoid
                || !player.onGround() || player.isFallFlying() || player.isPassenger()
                || player.getAbilities().flying || player.isShiftKeyDown()) {
            return;
        }
        Vec3 dm = player.getDeltaMovement();
        if (dm.x * dm.x + dm.z * dm.z < 1.0e-5) {
            return;
        }
        Level level = mc.level;
        double nextX = player.getX() + dm.x * 2.0;
        double nextZ = player.getZ() + dm.z * 2.0;
        BlockPos probe = BlockPos.containing(nextX, player.getY() - 0.5, nextZ);
        if (isColumnVoid(level, probe)) {
            player.setDeltaMovement(0.0, dm.y, 0.0);
        }
    }

    private static boolean isColumnVoid(Level level, BlockPos start) {
        int minY = level.getMinY();
        BlockPos.MutableBlockPos mp = start.mutable();
        for (int y = start.getY(); y >= minY; y--) {
            mp.setY(y);
            if (!level.getBlockState(mp).isAir()) {
                return false;
            }
        }
        return true;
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

    // === 8. Zoom (плавный FOV + автоматическая плавная камера smoothCamera) ===

    private static void syncZoomSmoothCamera(Minecraft mc) {
        if (mc == null || mc.options == null) return;
        if (ModConfig.zoomEnabled && ModConfig.zoomSmoothCamera) {
            if (!zoomSmoothActive) {
                prevSmoothCamera = mc.options.smoothCamera;
                zoomSmoothActive = true;
            }
            mc.options.smoothCamera = true;
        } else if (zoomSmoothActive) {
            restoreZoomSmoothCamera();
        }
    }

    private static void restoreZoomSmoothCamera() {
        if (!zoomSmoothActive) return;
        zoomSmoothActive = false;
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.options != null) {
            mc.options.smoothCamera = prevSmoothCamera;
        }
    }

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
