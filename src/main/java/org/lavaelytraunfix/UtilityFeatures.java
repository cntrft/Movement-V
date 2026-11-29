package org.lavaelytraunfix;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

public final class UtilityFeatures {
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    // Глобальный кулдаун на контейнерные клики (чтобы AutoTotem/AutoReplenish/AutoArmor не мешали друг другу)
    public static int inventorySwapCooldown = 0;

    // AutoEat
    private static boolean autoEating = false;
    private static int autoEatPrevSlot = -1;

    // AutoReplenish
    private static Item lastHeldItem = null;
    private static int lastHeldSlot = -1;
    private static int lastHeldCount = 0;

    // AutoFish
    private static int fishRecastTicks = 0;
    private static int fishCooldown = 0;

    // AutoRespawn / DeathCoords
    private static boolean deathReported = false;

    // AutoLog / AutoReconnect
    public static ServerData lastServerData = null;
    public static boolean autoLoggedOut = false;
    public static boolean reconnectCancelled = false;
    public static int reconnectTicksLeft = -1;
    private static Screen lastDisconnectScreen = null;

    // Zoom
    private static boolean zoomActive = false;
    private static float currentZoomFactor = 1.0F;

    // ToolSaver warning throttle
    private static int toolWarnCooldown = 0;

    // BetterChat (история и анти-спам)
    private static final Deque<String> CHAT_HISTORY = new ArrayDeque<>();
    private static String lastSystemMsg = null;
    private static long lastSystemMsgMs = 0L;
    private static int lastSystemMsgCount = 1;

    // Кэш рефлексии для SoundInstance, ClientLevel time и ConnectScreen
    private static boolean soundIdLookupDone = false;
    private static Method cachedSoundIdMethod = null;
    private static boolean timeMethodLookupDone = false;
    private static Method cachedSetDayTime = null;
    private static boolean connectLookupDone = false;
    private static Method cachedStartConnecting = null;
    private static Method cachedParseAddress = null;

    private UtilityFeatures() {}

    public static void resetWorldState() {
        inventorySwapCooldown = 0;
        stopAutoEat(Minecraft.getInstance());
        lastHeldItem = null;
        lastHeldSlot = -1;
        lastHeldCount = 0;
        fishRecastTicks = 0;
        fishCooldown = 0;
        deathReported = false;
        toolWarnCooldown = 0;
        zoomActive = false;
        currentZoomFactor = 1.0F;
        FreecamState.disable();
    }

    /**
     * Вызывается каждый тик из MinecraftMixin#tick (работает даже на экране отключения).
     */
    public static void onClientTick(Minecraft mc) {
        if (mc.getCurrentServer() != null) {
            lastServerData = mc.getCurrentServer();
        }

        // 1. Обработка Zoom (клавиша + плавная интерполяция)
        boolean screenOpen = mc.gui != null && mc.gui.screen() != null;
        boolean wantZoom = ModConfig.zoomEnabled
                && !screenOpen
                && mc.player != null
                && MovementVClient.ZOOM_KEY != null
                && MovementVClient.ZOOM_KEY.isDown();
        zoomActive = wantZoom;
        if (wantZoom) {
            if (MovementFeatures.isPhysicalKeyCodeDown(InputConstants.KEY_UP)) {
                ModConfig.zoomLevel = ModConfig.clamp(ModConfig.zoomLevel + 1, 2, 12);
            } else if (MovementFeatures.isPhysicalKeyCodeDown(InputConstants.KEY_DOWN)) {
                ModConfig.zoomLevel = ModConfig.clamp(ModConfig.zoomLevel - 1, 2, 12);
            }
        }
        float targetZoom = wantZoom ? (float) ModConfig.zoomLevel : 1.0F;
        currentZoomFactor = Mth.lerp(0.35F, currentZoomFactor, targetZoom);
        if (Math.abs(currentZoomFactor - targetZoom) < 0.02F) {
            currentZoomFactor = targetZoom;
        }

        // 2. Клавиша переключения Freecam
        if (MovementVClient.FREECAM_KEY != null && mc.player != null) {
            while (MovementVClient.FREECAM_KEY.consumeClick()) {
                if (!screenOpen) {
                    FreecamState.toggle(mc.player);
                    ModConfig.save();
                }
            }
        }

        // 3. AutoReconnect на экране отключения
        Screen screen = mc.gui != null ? mc.gui.screen() : null;
        if (screen instanceof DisconnectedScreen) {
            if (screen != lastDisconnectScreen) {
                lastDisconnectScreen = screen;
                reconnectCancelled = autoLoggedOut;
                autoLoggedOut = false;
                reconnectTicksLeft = (ModConfig.autoReconnectEnabled && !reconnectCancelled && lastServerData != null)
                        ? ModConfig.autoReconnectSeconds * 20
                        : -1;
            }
            if (ModConfig.autoReconnectEnabled && !reconnectCancelled && lastServerData != null) {
                if (reconnectTicksLeft > 0) {
                    reconnectTicksLeft--;
                } else if (reconnectTicksLeft == 0) {
                    reconnectTicksLeft = -1;
                    reconnectNow(mc);
                }
            }
        } else {
            lastDisconnectScreen = null;
            reconnectTicksLeft = -1;
        }
    }

    public static boolean isZooming() {
        return zoomActive || currentZoomFactor > 1.02F;
    }

    public static float getZoomFactor() {
        return Math.max(1.0F, currentZoomFactor);
    }

    /**
     * Вызывается каждый тик из MovementFeatures#onAiStepTail для живого/мёртвого игрока.
     */
    public static void onPlayerTick(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        if (inventorySwapCooldown > 0) inventorySwapCooldown--;
        if (toolWarnCooldown > 0) toolWarnCooldown--;
        if (fishCooldown > 0) fishCooldown--;

        // 1. Death Coords + AutoRespawn
        Screen screen = mc.gui != null ? mc.gui.screen() : null;
        if (!player.isAlive() || screen instanceof DeathScreen) {
            if (!deathReported) {
                deathReported = true;
                if (ModConfig.deathCoordsEnabled) {
                    reportDeathCoords(player);
                }
            }
            if (ModConfig.autoRespawnEnabled && screen instanceof DeathScreen) {
                player.respawn();
                mc.gui.setScreen(null);
            }
            stopAutoEat(mc);
            return;
        } else {
            deathReported = false;
        }

        // 2. Своё время и погода (дополнительное применение для ClientLevel)
        if (ModConfig.customTimeEnabled && mc.level != null) {
            applyClientDayTime(mc.level, ModConfig.customTimeTicks);
        }
        if (ModConfig.clearWeatherEnabled && mc.level != null) {
            mc.level.setRainLevel(0.0F);
            mc.level.setThunderLevel(0.0F);
        }

        // 3. AutoLog (аварийный выход)
        if (ModConfig.autoLogEnabled && handleAutoLog(player, mc)) {
            return;
        }

        boolean screenOpen = screen != null;

        // 4. AutoTotem
        if (ModConfig.autoTotemEnabled && inventorySwapCooldown <= 0 && !screenOpen) {
            handleAutoTotem(player);
        }

        // 5. Защита прочности элитр (Tool Saver)
        if (ModConfig.toolSaverEnabled && inventorySwapCooldown <= 0 && !screenOpen) {
            handleElytraDurabilitySaver(player);
        }

        // 6. AutoEat
        if (ModConfig.autoEatEnabled && !screenOpen && !FreecamState.active) {
            handleAutoEat(player, mc);
        } else if (autoEating) {
            stopAutoEat(mc);
        }

        // 7. AutoReplenish
        if (ModConfig.autoReplenishEnabled && !screenOpen && !autoEating && !FreecamState.active) {
            handleAutoReplenish(player);
        } else {
            lastHeldItem = null;
        }

        // 8. AutoFish
        if (ModConfig.autoFishEnabled && !screenOpen && !autoEating && !FreecamState.active) {
            handleAutoFish(player, mc);
        } else {
            fishRecastTicks = 0;
        }
    }

    // === AutoTool & ToolSaver ===

    public static void handleAutoTool(LocalPlayer player, BlockPos pos) {
        if (!ModConfig.autoToolEnabled || player == null || player.level() == null) {
            return;
        }
        BlockState state = player.level().getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(player.level(), pos) < 0.0F) {
            return;
        }

        int currentSlot = player.getInventory().getSelectedSlot();
        int bestSlot = currentSlot;
        float bestScore = scoreTool(player.getInventory().getItem(currentSlot), state);

        for (int slot = 0; slot < 9; slot++) {
            ItemStack st = player.getInventory().getItem(slot);
            if (isToolLowDurability(st)) {
                continue;
            }
            float score = scoreTool(st, state);
            if (score > bestScore + 0.01F) {
                bestScore = score;
                bestSlot = slot;
            }
        }

        if (bestSlot != currentSlot && bestScore > 1.0F) {
            player.getInventory().setSelectedSlot(bestSlot);
            player.connection.send(new ServerboundSetCarriedItemPacket(bestSlot));
        }
    }

    private static float scoreTool(ItemStack stack, BlockState state) {
        if (stack.isEmpty() || isToolLowDurability(stack)) {
            return 0.0F;
        }
        float speed = stack.getDestroySpeed(state);
        if (speed <= 1.0F) {
            return speed;
        }
        float bonus = 0.0F;
        String ench = stack.getEnchantments().toString().toLowerCase(Locale.ROOT);
        if (ModConfig.autoToolPriority == 1 && ench.contains("fortune")) {
            bonus += 50.0F;
        } else if (ModConfig.autoToolPriority == 2 && ench.contains("silk_touch")) {
            bonus += 50.0F;
        }
        return speed + bonus;
    }

    public static boolean isToolLowDurability(ItemStack stack) {
        if (!ModConfig.toolSaverEnabled || stack.isEmpty() || !stack.isDamageableItem()) {
            return false;
        }
        int remaining = stack.getMaxDamage() - stack.getDamageValue();
        return remaining <= ModConfig.toolSaverThreshold;
    }

    public static boolean blockIfToolLow(LocalPlayer player) {
        if (!ModConfig.toolSaverEnabled || player == null) {
            return false;
        }
        ItemStack main = player.getMainHandItem();
        if (isToolLowDurability(main)) {
            if (toolWarnCooldown <= 0) {
                toolWarnCooldown = 25;
                ChatCommands.sendOverlay("§c[Tool Saver] Прочность инструмента на минимуме!");
            }
            return true;
        }
        return false;
    }

    private static void handleElytraDurabilitySaver(LocalPlayer player) {
        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (!chest.has(DataComponents.GLIDER) || !chest.isDamageableItem()) {
            return;
        }
        int remaining = chest.getMaxDamage() - chest.getDamageValue();
        if (remaining > ModConfig.toolSaverThreshold) {
            return;
        }

        // Ищем запасные целые элитры в инвентаре
        for (int i = 0; i < 36; i++) {
            ItemStack st = player.getInventory().getItem(i);
            if (st.has(DataComponents.GLIDER) && st.isDamageableItem()
                    && (st.getMaxDamage() - st.getDamageValue()) > ModConfig.toolSaverThreshold) {
                int slot = i < 9 ? 36 + i : i;
                if (MovementFeatures.swapContainerSlots(player, slot, 6)) {
                    inventorySwapCooldown = 8;
                    ChatCommands.sendChat("§e[Tool Saver] Заменены изношенные элитры на запасные.");
                    return;
                }
            }
        }

        if (toolWarnCooldown <= 0) {
            toolWarnCooldown = 60;
            ChatCommands.sendOverlay("§c[Tool Saver] У элитр осталось " + remaining + " прочности!");
        }
    }

    // === AutoTotem ===

    private static void handleAutoTotem(LocalPlayer player) {
        if (player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            return;
        }
        float totalHp = player.getHealth() + player.getAbsorptionAmount();
        if (ModConfig.autoTotemHp < 20 && totalHp > ModConfig.autoTotemHp) {
            return;
        }
        if (player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()) {
            return;
        }
        for (int i = 0; i < 36; i++) {
            if (player.getInventory().getItem(i).is(Items.TOTEM_OF_UNDYING)) {
                int slot = i < 9 ? 36 + i : i;
                if (MovementFeatures.swapContainerSlots(player, slot, 45)) {
                    inventorySwapCooldown = 4;
                }
                return;
            }
        }
    }

    public static int countTotems(LocalPlayer player) {
        int count = 0;
        if (player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) count++;
        for (int i = 0; i < 36; i++) {
            if (player.getInventory().getItem(i).is(Items.TOTEM_OF_UNDYING)) count++;
        }
        return count;
    }

    // === AutoEat ===

    private static void handleAutoEat(LocalPlayer player, Minecraft mc) {
        int food = player.getFoodData().getFoodLevel();
        float hp = player.getHealth();
        boolean needEat = food <= ModConfig.autoEatHunger || (hp <= 12.0F && food < 20);

        if (autoEating) {
            boolean done = food >= 20 || (food > ModConfig.autoEatHunger + 2 && hp > 14.0F);
            if (done || !isSafeFood(player.getMainHandItem())) {
                stopAutoEat(mc);
                return;
            }
            if (mc.options != null) {
                mc.options.keyUse.setDown(true);
            }
            return;
        }

        if (!needEat || player.isUsingItem()) {
            return;
        }

        int bestSlot = -1;
        int bestNutrition = -1;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack st = player.getInventory().getItem(slot);
            if (!isSafeFood(st)) continue;
            FoodProperties fp = st.get(DataComponents.FOOD);
            int nut = fp != null ? fp.nutrition() : 1;
            if (nut > bestNutrition) {
                bestNutrition = nut;
                bestSlot = slot;
            }
        }

        if (bestSlot != -1) {
            autoEatPrevSlot = player.getInventory().getSelectedSlot();
            player.getInventory().setSelectedSlot(bestSlot);
            player.connection.send(new ServerboundSetCarriedItemPacket(bestSlot));
            autoEating = true;
            if (mc.options != null) {
                mc.options.keyUse.setDown(true);
            }
        }
    }

    private static void stopAutoEat(Minecraft mc) {
        if (!autoEating) return;
        autoEating = false;
        if (mc != null && mc.options != null) {
            mc.options.keyUse.setDown(false);
        }
        if (mc != null && mc.player != null && autoEatPrevSlot >= 0 && autoEatPrevSlot < 9) {
            mc.player.getInventory().setSelectedSlot(autoEatPrevSlot);
            mc.player.connection.send(new ServerboundSetCarriedItemPacket(autoEatPrevSlot));
        }
        autoEatPrevSlot = -1;
    }

    private static boolean isSafeFood(ItemStack stack) {
        if (stack.isEmpty() || !stack.has(DataComponents.FOOD)) {
            return false;
        }
        return !stack.is(Items.ROTTEN_FLESH)
                && !stack.is(Items.SPIDER_EYE)
                && !stack.is(Items.PUFFERFISH)
                && !stack.is(Items.POISONOUS_POTATO)
                && !stack.is(Items.CHORUS_FRUIT);
    }

    // === AutoReplenish ===

    private static void handleAutoReplenish(LocalPlayer player) {
        int slot = player.getInventory().getSelectedSlot();
        ItemStack current = player.getMainHandItem();

        if (slot != lastHeldSlot) {
            lastHeldSlot = slot;
            lastHeldItem = current.isEmpty() ? null : current.getItem();
            lastHeldCount = current.getCount();
            return;
        }

        if (inventorySwapCooldown <= 0
                && lastHeldItem != null
                && player.containerMenu == player.inventoryMenu
                && player.containerMenu.getCarried().isEmpty()) {
            boolean becameEmpty = current.isEmpty() && lastHeldCount > 0;
            boolean lowStack = !current.isEmpty()
                    && current.getItem() == lastHeldItem
                    && current.isStackable()
                    && current.getMaxStackSize() > 1
                    && current.getCount() <= 8
                    && current.getCount() < lastHeldCount;

            if (becameEmpty || lowStack) {
                for (int i = 9; i < 36; i++) {
                    ItemStack invStack = player.getInventory().getItem(i);
                    if (!invStack.isEmpty() && invStack.getItem() == lastHeldItem) {
                        int hotbarContainer = 36 + slot;
                        if (becameEmpty) {
                            MovementFeatures.swapContainerSlots(player, i, hotbarContainer);
                        } else {
                            // Объединяем стак в руку
                            MovementFeatures.clickContainerSlot(player, i, false);
                            MovementFeatures.clickContainerSlot(player, hotbarContainer, false);
                            if (!player.inventoryMenu.getCarried().isEmpty()) {
                                MovementFeatures.clickContainerSlot(player, i, false);
                            }
                        }
                        inventorySwapCooldown = 5;
                        break;
                    }
                }
            }
        }

        if (!current.isEmpty()) {
            lastHeldItem = current.getItem();
            lastHeldCount = current.getCount();
        } else {
            lastHeldCount = 0;
        }
    }

    // === AutoFish ===

    private static void handleAutoFish(LocalPlayer player, Minecraft mc) {
        InteractionHand rodHand = player.getMainHandItem().is(Items.FISHING_ROD)
                ? InteractionHand.MAIN_HAND
                : (player.getOffhandItem().is(Items.FISHING_ROD) ? InteractionHand.OFF_HAND : null);
        if (rodHand == null || mc.gameMode == null) {
            fishRecastTicks = 0;
            return;
        }

        if (fishRecastTicks > 0) {
            fishRecastTicks--;
            if (fishRecastTicks == 0 && player.fishing == null) {
                MovementFeatures.callUseItemInternal(mc.gameMode, player, rodHand);
                fishCooldown = 20;
            }
            return;
        }

        FishingHook hook = player.fishing;
        if (hook == null || fishCooldown > 0 || hook.tickCount < 25) {
            return;
        }

        Vec3 dm = hook.getDeltaMovement();
        if ((hook.isInWater() || hook.isInLava())
                && dm.y < -0.045
                && Math.abs(dm.x) < 0.015
                && Math.abs(dm.z) < 0.015) {
            MovementFeatures.callUseItemInternal(mc.gameMode, player, rodHand);
            fishRecastTicks = 12;
            fishCooldown = 15;
        }
    }

    // === AutoLog ===

    private static boolean handleAutoLog(LocalPlayer player, Minecraft mc) {
        if (mc.getConnection() == null) {
            return false;
        }
        float hp = player.getHealth() + player.getAbsorptionAmount();
        String reason = null;
        if (hp <= ModConfig.autoLogHp) {
            reason = String.format("AutoLog: низкое ХП (%.1f)", hp);
        } else if (ModConfig.autoLogNoTotems && countTotems(player) == 0) {
            reason = "AutoLog: закончились тотемы";
        }
        if (reason != null) {
            autoLoggedOut = true;
            ModConfig.autoLogEnabled = false;
            ModConfig.save();
            mc.getConnection().getConnection().disconnect(Component.literal("VVVariousTweaks — " + reason));
            return true;
        }
        return false;
    }

    // === AirPlace ===

    public static boolean tryAirPlace(Minecraft mc) {
        if (!ModConfig.airPlaceEnabled
                || ModConfig.antiMovedWronglyEnabled
                || FreecamState.active
                || mc.player == null
                || mc.gameMode == null
                || mc.hitResult == null
                || mc.hitResult.getType() != HitResult.Type.MISS) {
            return false;
        }

        LocalPlayer player = mc.player;
        InteractionHand hand = player.getMainHandItem().getItem() instanceof BlockItem
                ? InteractionHand.MAIN_HAND
                : (player.getOffhandItem().getItem() instanceof BlockItem ? InteractionHand.OFF_HAND : null);
        if (hand == null) {
            return false;
        }

        Vec3 eye = player.getEyePosition();
        Vec3 targetVec = eye.add(player.getLookAngle().scale(ModConfig.airPlaceDistance));
        BlockPos pos = BlockPos.containing(targetVec);
        if (!player.level().getBlockState(pos).canBeReplaced()) {
            return false;
        }

        Direction face = Direction.getApproximateNearest(
                -player.getLookAngle().x, -player.getLookAngle().y, -player.getLookAngle().z
        );
        BlockHitResult hit = new BlockHitResult(targetVec, face, pos, false);
        mc.gameMode.useItemOn(player, hand, hit);
        player.swing(hand);
        return true;
    }

    // === Быстрый перенос в сундуках ===

    public static void chestStealAll(AbstractContainerMenu menu) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || menu == null) return;
        int containerSize = menu.slots.size() - 36;
        if (containerSize <= 0) return;

        for (int i = 0; i < containerSize; i++) {
            Slot s = menu.slots.get(i);
            if (s.hasItem()) {
                MovementFeatures.clickMenuSlot(player, menu.containerId, i, true);
            }
        }
    }

    public static void chestDumpAll(AbstractContainerMenu menu) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || menu == null) return;
        int containerSize = menu.slots.size() - 36;
        if (containerSize <= 0) return;

        for (int i = containerSize; i < menu.slots.size(); i++) {
            Slot s = menu.slots.get(i);
            if (s.hasItem()) {
                MovementFeatures.clickMenuSlot(player, menu.containerId, i, true);
            }
        }
    }

    public static void chestDepositMatching(AbstractContainerMenu menu) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || menu == null) return;
        int containerSize = menu.slots.size() - 36;
        if (containerSize <= 0) return;

        List<Item> chestItems = new ArrayList<>();
        for (int i = 0; i < containerSize; i++) {
            ItemStack st = menu.slots.get(i).getItem();
            if (!st.isEmpty() && !chestItems.contains(st.getItem())) {
                chestItems.add(st.getItem());
            }
        }
        if (chestItems.isEmpty()) return;

        for (int i = containerSize; i < menu.slots.size(); i++) {
            ItemStack st = menu.slots.get(i).getItem();
            if (!st.isEmpty() && chestItems.contains(st.getItem())) {
                MovementFeatures.clickMenuSlot(player, menu.containerId, i, true);
            }
        }
    }

    // === Death Coords ===

    private static void reportDeathCoords(LocalPlayer player) {
        int x = (int) Math.floor(player.getX());
        int y = (int) Math.floor(player.getY());
        int z = (int) Math.floor(player.getZ());
        boolean inNether = player.level().dimension() == Level.NETHER;
        String dim = inNether ? "Незер" : (player.level().dimension() == Level.END ? "Энд" : "Обычный мир");

        String extra = "";
        if (inNether) {
            extra = String.format(" §7(Обычный: %d, %d)", x * 8, z * 8);
        } else if (player.level().dimension() == Level.OVERWORLD) {
            extra = String.format(" §7(Незер: %d, %d)", x / 8, z / 8);
        }

        ChatCommands.sendChat(String.format("§cСмерть [%s]: §fX:%d Y:%d Z:%d%s", dim, x, y, z, extra));
    }

    // === Информативный HUD ===

    public static String buildHudText(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        StringBuilder sb = new StringBuilder();

        if (ModConfig.hudShowSpeed) {
            double bps = player.getDeltaMovement().length() * 20.0;
            sb.append(String.format("§f%.1f бл/с §7| §f%.0f°", bps, player.getXRot()));
        }

        if (ModConfig.hudShowCoords) {
            if (!sb.isEmpty()) sb.append(" §7| ");
            int x = (int) Math.floor(player.getX());
            int y = (int) Math.floor(player.getY());
            int z = (int) Math.floor(player.getZ());
            sb.append(String.format("§e%d %d %d", x, y, z));
            if (player.level().dimension() == Level.OVERWORLD) {
                sb.append(String.format(" §8(N:%d %d)", x / 8, z / 8));
            } else if (player.level().dimension() == Level.NETHER) {
                sb.append(String.format(" §8(O:%d %d)", x * 8, z * 8));
            }
        }

        if (ModConfig.hudShowArmor) {
            String armorPart = buildDurabilitySummary(player);
            if (!armorPart.isEmpty()) {
                if (!sb.isEmpty()) sb.append(" §7| ");
                sb.append(armorPart);
            }
        }

        if (ModConfig.hudShowFpsPing) {
            if (!sb.isEmpty()) sb.append(" §7| ");
            int fps = mc.getFps();
            int ping = getPlayerPing(mc, player);
            sb.append("§a").append(fps).append("fps");
            if (ping >= 0) {
                sb.append(" §7").append(ping).append("ms");
            }
        }

        if (sb.isEmpty()) {
            sb.append("§bVVVariousTweaks §7| §aВкл: ").append(ModConfig.countActiveFeatures());
        }
        return sb.toString();
    }

    private static String buildDurabilitySummary(LocalPlayer player) {
        StringBuilder sb = new StringBuilder();
        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (chest.has(DataComponents.GLIDER) && chest.isDamageableItem()) {
            int rem = chest.getMaxDamage() - chest.getDamageValue();
            int pct = Math.max(0, Math.min(100, (rem * 100) / Math.max(1, chest.getMaxDamage())));
            String col = rem <= 20 ? "§c" : (pct < 35 ? "§e" : "§b");
            sb.append(col).append("Эл:").append(rem);
        }

        int minArmorPct = 101;
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (EquipmentSlot s : slots) {
            ItemStack st = player.getItemBySlot(s);
            if (!st.isEmpty() && !st.has(DataComponents.GLIDER) && st.isDamageableItem()) {
                int pct = ((st.getMaxDamage() - st.getDamageValue()) * 100) / Math.max(1, st.getMaxDamage());
                if (pct < minArmorPct) minArmorPct = pct;
            }
        }
        if (minArmorPct <= 100) {
            if (!sb.isEmpty()) sb.append(" ");
            String col = minArmorPct <= 15 ? "§c" : (minArmorPct <= 35 ? "§e" : "§f");
            sb.append(col).append("Бр:").append(minArmorPct).append("%");
        }
        return sb.toString();
    }

    private static int getPlayerPing(Minecraft mc, LocalPlayer player) {
        if (mc.getConnection() == null) return -1;
        PlayerInfo info = mc.getConnection().getPlayerInfo(player.getUUID());
        return info != null ? info.getLatency() : -1;
    }

    // === Умный чат (BetterChat) ===

    public static Component processIncomingSystemChat(Component original) {
        if (!ModConfig.betterChatEnabled || original == null) {
            return original;
        }
        String raw = original.getString();
        if (raw.startsWith("[VVVariousTweaks]") || raw.startsWith("[Movement V]")) {
            return original;
        }

        long now = System.currentTimeMillis();
        String timePrefix = "§8[" + LocalTime.now().format(TIME_FMT) + "] §r";

        if (raw.equals(lastSystemMsg) && (now - lastSystemMsgMs) < 12_000L) {
            lastSystemMsgCount++;
            lastSystemMsgMs = now;
            if (lastSystemMsgCount == 2 || lastSystemMsgCount % 5 == 0) {
                Component stacked = Component.literal(timePrefix).append(original)
                        .append(Component.literal(" §7[x" + lastSystemMsgCount + "]"));
                rememberChat(stacked.getString());
                return stacked;
            }
            return null; // Подавляем дублирующий спам
        }

        lastSystemMsg = raw;
        lastSystemMsgMs = now;
        lastSystemMsgCount = 1;
        Component formatted = Component.literal(timePrefix).append(original);
        rememberChat(formatted.getString());
        return formatted;
    }

    private static void rememberChat(String line) {
        CHAT_HISTORY.addLast(line);
        while (CHAT_HISTORY.size() > 100) {
            CHAT_HISTORY.removeFirst();
        }
    }

    public static List<String> getSavedChatHistory() {
        return new ArrayList<>(CHAT_HISTORY);
    }

    // === Глушилка звуков (Sound Muffler) ===

    public static boolean shouldMuteSound(SoundInstance sound) {
        if (!ModConfig.soundMufflerEnabled || sound == null) {
            return false;
        }
        String id = resolveSoundId(sound);
        if (id == null) return false;
        String low = id.toLowerCase(Locale.ROOT);

        if (ModConfig.mutePortalSounds && low.contains("portal")) return true;
        if (ModConfig.mutePistonSounds && low.contains("piston")) return true;
        if (ModConfig.muteEndermanSounds && low.contains("enderman")) return true;
        if (ModConfig.muteWeatherSounds && (low.contains("weather.rain") || low.contains("lightning"))) return true;
        if (ModConfig.muteGhastSounds && low.contains("ghast")) return true;
        if (ModConfig.muteElytraSounds && low.contains("elytra")) return true;
        return false;
    }

    private static String resolveSoundId(SoundInstance sound) {
        if (!soundIdLookupDone) {
            soundIdLookupDone = true;
            for (String name : new String[]{"getIdentifier", "getLocation"}) {
                try {
                    cachedSoundIdMethod = SoundInstance.class.getMethod(name);
                    break;
                } catch (NoSuchMethodException ignored) {
                }
            }
        }
        if (cachedSoundIdMethod != null) {
            try {
                Object res = cachedSoundIdMethod.invoke(sound);
                return res != null ? res.toString() : null;
            } catch (Throwable ignored) {
            }
        }
        return sound.toString();
    }

    // === Своё время (резервная рефлексия) ===

    private static void applyClientDayTime(ClientLevel level, long ticks) {
        if (!timeMethodLookupDone) {
            timeMethodLookupDone = true;
            for (String name : new String[]{"setDayTime", "setTimeOfDay"}) {
                try {
                    cachedSetDayTime = ClientLevel.class.getMethod(name, long.class);
                    break;
                } catch (NoSuchMethodException ignored) {
                }
            }
        }
        if (cachedSetDayTime != null) {
            try {
                cachedSetDayTime.invoke(level, ticks);
            } catch (Throwable ignored) {
            }
        }
    }

    // === AutoReconnect ===

    public static void reconnectNow(Minecraft mc) {
        if (lastServerData == null || mc == null) {
            return;
        }
        ensureConnectMethods();
        if (cachedStartConnecting == null || cachedParseAddress == null) {
            return;
        }
        try {
            Object addr = cachedParseAddress.invoke(null, lastServerData.ip);
            int params = cachedStartConnecting.getParameterCount();
            if (params == 4) {
                cachedStartConnecting.invoke(null, null, mc, addr, lastServerData);
            } else if (params == 5) {
                cachedStartConnecting.invoke(null, null, mc, addr, lastServerData, false);
            } else if (params == 6) {
                cachedStartConnecting.invoke(null, null, mc, addr, lastServerData, false, null);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void ensureConnectMethods() {
        if (connectLookupDone) return;
        connectLookupDone = true;
        try {
            Class<?> addrCls = Class.forName("net.minecraft.client.multiplayer.resolver.ServerAddress");
            cachedParseAddress = addrCls.getMethod("parseString", String.class);

            Class<?> connCls = Class.forName("net.minecraft.client.gui.screens.ConnectScreen");
            for (Method m : connCls.getMethods()) {
                if (m.getName().equals("startConnecting") && m.getParameterCount() >= 4 && m.getParameterCount() <= 6) {
                    cachedStartConnecting = m;
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
    }
}
