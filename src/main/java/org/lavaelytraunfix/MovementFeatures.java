package org.lavaelytraunfix;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;

public final class MovementFeatures {
    public static final float BOUNCE_OPTIMAL_PITCH = 78.0F;

    private static int autoBoostCooldown = 0;
    private static int swapCooldown = 0;
    private static int mceCooldown = 0;
    private static int tpHitCooldown = 0;
    private static boolean wasMiddleDown = false;
    private static boolean guiMoveHoldingKeys = false;

    private static int groundedTicks = 0;
    private static int groundJumpWindowTicks = 0;
    private static boolean wasOnGroundLastTick = false;
    private static double smoothStepTargetY = Double.NaN;
    private static int lastArmorSlot = -1;
    private static int hoverAntiKickTicks = 0;
    private static int boatAntiKickTicks = 0;
    private static int hudTicks = 0;

    private static boolean pitch40Climbing = false;
    private static double pitch40PeakY = Double.NaN;

    private static int afkIdleTicks = 0;
    private static float lastAfkYaw = Float.NaN;
    private static float lastAfkPitch = Float.NaN;
    private static int afkSign = 1;

    private static boolean clickLookupDone = false;
    private static Method cachedClickMethod = null;
    private static Object cachedPickupEnum = null;

    private MovementFeatures() {}

    public static void resetCounters() {
        autoBoostCooldown = 0;
        swapCooldown = 0;
        mceCooldown = 0;
        tpHitCooldown = 0;
        wasMiddleDown = false;
        guiMoveHoldingKeys = false;
        groundedTicks = 0;
        groundJumpWindowTicks = 0;
        wasOnGroundLastTick = false;
        smoothStepTargetY = Double.NaN;
        pitch40Climbing = false;
        pitch40PeakY = Double.NaN;
        hoverAntiKickTicks = 0;
        boatAntiKickTicks = 0;
        hudTicks = 0;
        afkIdleTicks = 0;
        lastAfkYaw = Float.NaN;
        lastAfkPitch = Float.NaN;
        FreeCameraState.reset();
    }

    public static boolean isElytraBouncing(LocalPlayer player) {
        if (!ModConfig.elytraBounceEnabled
                || LavaSpoofState.isActive()
                || player == null
                || !player.isAlive()
                || player.isPassenger()
                || player.getAbilities().flying
                || player.isInWater()
                || player.isInLava()
                || player.input == null
                || !player.input.keyPresses.jump()
                || Minecraft.getInstance().gui.screen() != null) {
            return false;
        }
        return LavaSpoofState.hasUsableElytra(player);
    }

    /**
     * TP-Hit (ЛКМ): удар по мобу или игроку на расстоянии 3..16 блоков
     * со строгим бюджетом <= 5 пакетов движения за тик.
     */
    public static boolean tryTpHitAttack(Minecraft mc) {
        if (!ModConfig.tpHitEnabled
                || ModConfig.antiMovedWronglyEnabled
                || LavaSpoofState.isActive()
                || BlinkState.active
                || tpHitCooldown > 0) {
            return false;
        }
        LocalPlayer player = mc.player;
        if (player == null || mc.gameMode == null || mc.gui.screen() != null
                || !player.isAlive() || player.isPassenger() || player.isSpectator()) {
            return false;
        }

        double range = ModConfig.clamp(ModConfig.tpHitRange, 5, 16);
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 end = eye.add(look.scale(range));
        Level level = player.level();

        BlockHitResult blockHit = level.clip(new ClipContext(
                eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player
        ));
        double maxDistSq = blockHit.getType() != HitResult.Type.MISS
                ? eye.distanceToSqr(blockHit.getLocation())
                : range * range;

        AABB searchBox = player.getBoundingBox().expandTowards(look.scale(range)).inflate(1.2);
        LivingEntity bestTarget = null;
        double bestDistSq = maxDistSq;

        for (Entity entity : level.getEntities(player, searchBox, e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator())) {
            if (ModConfig.friendProtectEnabled
                    && entity instanceof Player tp
                    && ModConfig.isFriend(tp.getScoreboardName())) {
                continue;
            }
            Optional<Vec3> hit = entity.getBoundingBox().inflate(0.35).clip(eye, end);
            if (hit.isPresent()) {
                double dSq = eye.distanceToSqr(hit.get());
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    bestTarget = (LivingEntity) entity;
                }
            }
        }
