package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffectUtil;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.PostRotationExecutor;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;
import org.lavaelytraunfix.core.SlotManager;
import org.lavaelytraunfix.core.TickManager;

/**
 * SpeedMine (обновлённый PacketMine в стиле Open-Zio / Mio 2.4.4 + Meteor 26.3):
 * - Режим 0 (Пакетный): полноценный PacketMine без зажатой ЛКМ, Grim-последовательность,
 *   DoubleBreak (параллельное копание 2 блоков), Instant Rebreak (мгновенный перекоп),
 *   Silent AutoSwap, TPS-синк и вращения через RotationManager.
 * - Режим 1 (Долом): классический долом ванильного прогресса на заданном % (как в 4.3.1).
 */
public final class SpeedMine {
    public static final String ROT_OWNER = "SpeedMine";

    private static final class MineTask {
        final BlockPos pos;
        final Direction dir;
        double progress;
        boolean started;
        boolean sentFinish;
        int ticksAlive;
        int retryDelay;

        MineTask(BlockPos pos, Direction dir) {
            this.pos = pos.immutable();
            this.dir = dir == null ? Direction.UP : dir;
        }
    }

    private static MineTask primary = null;
    private static MineTask secondary = null; // DoubleBreak слот

    // Instant Rebreak состояние
    private static BlockPos rebreakPos = null;
    private static Direction rebreakDir = Direction.UP;
    private static int rebreakCooldown = 0;

    private SpeedMine() {}

    public static void reset() {
        primary = null;
        secondary = null;
        rebreakPos = null;
        rebreakCooldown = 0;
        RotationManager.clearOwner(ROT_OWNER);
    }

    public static boolean isPacketMode() {
        return ModConfig.speedMineEnabled && ModConfig.speedMineMode == 0;
    }

    public static BlockPos getPrimaryPos() {
        return primary != null ? primary.pos : null;
    }

    public static BlockPos getSecondaryPos() {
        return secondary != null ? secondary.pos : null;
    }

    public static boolean isMining(BlockPos pos) {
        if (!isPacketMode() || pos == null) return false;
        return (primary != null && primary.pos.equals(pos))
                || (secondary != null && secondary.pos.equals(pos));
    }

    public static boolean isRebreakTarget(BlockPos pos) {
        return isPacketMode() && ModConfig.speedMineInstantRebreak && pos != null && pos.equals(rebreakPos);
    }

    /**
     * Используется CrystalAura (MineIgnore): считает ли SpeedMine этот блок почти сломанным.
     */
    public static boolean isNearCompletion(BlockPos pos, double minProgress) {
        if (!isPacketMode() || pos == null) return false;
        if (primary != null && primary.pos.equals(pos) && primary.progress >= minProgress) return true;
        return secondary != null && secondary.pos.equals(pos) && secondary.progress >= minProgress;
    }

    /**
     * Вызывается из MultiPlayerGameModeMixin.startDestroyBlock (HEAD) при клике игрока
     * или напрямую из AutoMine. Возвращает true, если ванильное копание нужно отменить.
     */
    public static boolean startMining(LocalPlayer player, BlockPos pos, Direction dir, boolean fromAutoMine) {
        if (!isPacketMode() || player == null || player.level() == null || pos == null
                || player.isCreative() || player.isSpectator()
                || BedrockBreaker.isActive() || LavaSpoofState.isActive()) {
            return false;
        }

        Level level = player.level();
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0.0F) {
            return false;
        }

        double maxRange = ModConfig.clamp(ModConfig.speedMineRangeTenths, 30, 60) / 10.0;
        if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > maxRange * maxRange) {
            return false;
        }

        // Повторный клик по уже копаемому блоку
        if (primary != null && primary.pos.equals(pos)) {
            if (primary.progress >= getBreakThreshold()) {
                finishTask(player, primary, false);
            }
            return true;
        }
        if (secondary != null && secondary.pos.equals(pos)) {
            return true;
        }

        // Instant Rebreak: если кликнули/автомайн выбрал ту же точку сразу после восстановления блока
        if (ModConfig.speedMineInstantRebreak && rebreakPos != null && rebreakPos.equals(pos)) {
            MineTask instant = new MineTask(pos, dir);
            instant.started = true;
            instant.progress = 1.0;
            primary = instant;
            finishTask(player, instant, false);
            return true;
        }

        // DoubleBreak: переносим текущую первичную цель во второй слот (если второй свободен)
        if (ModConfig.speedMineDoubleBreak && primary != null && secondary == null) {
            secondary = primary;
        } else if (primary != null && !fromAutoMine && player.connection != null) {
            // Отменяем прошлую незавершённую цель
            sendAction(player, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, primary.pos, primary.dir);
        }

        MineTask task = new MineTask(pos, dir);
        primary = task;
        rebreakPos = null;
        startTaskPackets(player, task);
        return true;
    }

    public static void onBlockUpdate(BlockPos pos, BlockState newState) {
        if (!isPacketMode() || pos == null) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !player.isAlive() || player.connection == null) return;

        if (newState.isAir()) {
            if (primary != null && primary.pos.equals(pos)) {
                rebreakPos = pos.immutable();
                rebreakDir = primary.dir;
                rebreakCooldown = 1;
                primary = null;
                if (secondary != null) {
                    primary = secondary;
                    secondary = null;
                }
            } else if (secondary != null && secondary.pos.equals(pos)) {
                secondary = null;
            }
            return;
        }

        // Instant Rebreak: враг мгновенно поставил новый блок на место только что сломанного!
        if (ModConfig.speedMineInstantRebreak
                && rebreakPos != null
                && rebreakPos.equals(pos)
                && primary == null
                && rebreakCooldown <= 0
                && newState.getDestroySpeed(player.level(), pos) >= 0.0F) {
            double maxRange = ModConfig.clamp(ModConfig.speedMineRangeTenths, 30, 60) / 10.0;
            if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) <= maxRange * maxRange) {
                MineTask reTask = new MineTask(pos, rebreakDir);
                reTask.started = true;
                reTask.progress = 1.0;
                primary = reTask;
                rebreakCooldown = 2;
                finishTask(player, reTask, true);
            }
        }
    }

    public static void tick(LocalPlayer player) {
        if (rebreakCooldown > 0) rebreakCooldown--;

        Minecraft mc = Minecraft.getInstance();
        if (!isPacketMode()
                || player == null
                || mc.level == null
                || !player.isAlive()
                || player.isCreative()
                || player.isSpectator()
                || LavaSpoofState.isActive()) {
            if (primary != null || secondary != null) {
                reset();
            }
            return;
        }

        if (!SetbackTracker.hasPassed(200L) || BedrockBreaker.isActive()) {
            return;
        }

        double maxRange = ModConfig.clamp(ModConfig.speedMineRangeTenths, 30, 60) / 10.0;
        double maxRangeSq = maxRange * maxRange;

        // 1. Обработка вторичной цели (DoubleBreak)
        if (secondary != null) {
            if (validateAndAdvance(player, secondary, maxRangeSq, true)) {
                secondary = null;
            }
        }

        // 2. Обработка первичной цели
        if (primary != null) {
            if (validateAndAdvance(player, primary, maxRangeSq, false)) {
                primary = null;
                if (secondary != null) {
                    primary = secondary;
                    secondary = null;
                }
            }
        } else if (secondary != null) {
            primary = secondary;
            secondary = null;
        } else if (ModConfig.speedMineInstantRebreak && rebreakPos != null && rebreakCooldown <= 0) {
            BlockState rs = mc.level.getBlockState(rebreakPos);
            if (!rs.isAir() && rs.getDestroySpeed(mc.level, rebreakPos) >= 0.0F
                    && player.getEyePosition().distanceToSqr(Vec3.atCenterOf(rebreakPos)) <= maxRangeSq) {
                MineTask reTask = new MineTask(rebreakPos, rebreakDir);
                reTask.started = true;
                reTask.progress = 1.0;
                primary = reTask;
                rebreakCooldown = 2;
                finishTask(player, reTask, false);
            } else if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(rebreakPos)) > (maxRange + 1.5) * (maxRange + 1.5)) {
                rebreakPos = null;
            }
        } else {
            RotationManager.clearOwner(ROT_OWNER);
        }
    }

    /**
     * Возвращает true, если задачу нужно удалить (блок сломан, неразрушим, вне дистанции или таймаут).
     */
    private static boolean validateAndAdvance(LocalPlayer player, MineTask task, double maxRangeSq, boolean isDoubleSlot) {
        Level level = player.level();
        BlockState state = level.getBlockState(task.pos);
        if (state.isAir()) {
            if (!isDoubleSlot) {
                rebreakPos = task.pos;
                rebreakDir = task.dir;
                rebreakCooldown = 1;
            }
            return true;
        }
        if (state.getDestroySpeed(level, task.pos) < 0.0F) {
            return true;
        }
        if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(task.pos)) > maxRangeSq) {
            if (task.started && player.connection != null) {
                sendAction(player, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, task.pos, task.dir);
            }
            return true;
        }

        task.ticksAlive++;
        if (task.ticksAlive > 220) {
            return true;
        }

        if (!task.started) {
            startTaskPackets(player, task);
            return false;
        }

        int bestSlot = pickToolSlot(player, state);
        double delta = calcBreakDelta(player, bestSlot, state, level, task.pos);
        if (ModConfig.speedMineTpsSync && TickManager.hasData()) {
            delta *= TickManager.getTickFactor();
        }
        task.progress = Math.min(1.5, task.progress + delta);

        double threshold = getBreakThreshold();
        if (task.progress >= threshold) {
            if (task.retryDelay > 0) {
                task.retryDelay--;
                return false;
            }
            if (AutoEat.isEatingNow()
                    || ((ModConfig.moveFixEnabled || !ModConfig.speedMineMultitask) && player.isUsingItem())) {
                return false;
            }
            finishTask(player, task, false);
        }
        return false;
    }

    private static void startTaskPackets(LocalPlayer player, MineTask task) {
        if (player.connection == null) return;
        task.started = true;
        task.progress = 0.0;

        BlockState state = player.level().getBlockState(task.pos);
        int bestSlot = pickToolSlot(player, state);
        double firstDelta = calcBreakDelta(player, bestSlot, state, player.level(), task.pos);

        if (ModConfig.speedMineRotate) {
            Vec3 eye = player.getEyePosition();
            Vec3 center = Vec3.atCenterOf(task.pos);
            RotationManager.request(
                    ROT_OWNER, RotationManager.PRIO_MINE,
                    RotationManager.getYawTo(eye, center),
                    RotationManager.getPitchTo(eye, center),
                    2, false
            );
        }

        if (firstDelta >= 1.0) {
            // Мгновенно ломаемый блок (факел, слизь, трава и т.п.)
            sendAction(player, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, task.pos, task.dir);
            task.progress = 1.0;
            task.sentFinish = true;
            GhostBlockFixer.onBlockBroken(task.pos);
            return;
        }

        if (ModConfig.speedMineGrim) {
            // GrimAC 2.3.75 WrongBreak + FastBreak: только чистый START_DESTROY_BLOCK при старте
            sendAction(player, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, task.pos, task.dir);
        } else {
            sendAction(player, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, task.pos, task.dir);
            sendAction(player, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, task.pos, task.dir);
        }
        PostRotationExecutor.markBlockAction();
        player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
    }

    private static void finishTask(LocalPlayer player, MineTask task, boolean immediatePacketContext) {
        if (player == null || player.connection == null || task == null) return;
        BlockState state = player.level().getBlockState(task.pos);
        if (state.isAir()) return;

        final BlockPos fPos = task.pos;
        final Direction fDir = task.dir;
        final int toolSlot = ModConfig.speedMineAutoSwap ? pickToolSlot(player, state) : player.getInventory().getSelectedSlot();

        Runnable finishAction = () -> {
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer lp = mc.player;
            if (lp == null || lp.connection == null || !lp.isAlive()) return;
            if (lp.level().getBlockState(fPos).isAir()) return;
            if (ModConfig.moveFixEnabled
                    && (lp.isUsingItem() || PostRotationExecutor.hasEntityActionThisTick())) {
                return;
            }

            boolean swapped = false;
            try {
                if (toolSlot >= 0 && toolSlot <= 8 && toolSlot != lp.getInventory().getSelectedSlot()) {
                    swapped = SlotManager.acquireSilent(lp, ROT_OWNER, toolSlot);
                    if (!swapped && ModConfig.moveFixEnabled) return;
                }
                sendAction(lp, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, fPos, fDir);
                // При InstantRebreak не отправляем ABORT после STOP, иначе сервер сбрасывает кэш перекопа
                if (ModConfig.speedMineGrim && !ModConfig.speedMineInstantRebreak) {
                    sendAction(lp, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, fPos, fDir);
                }
                PostRotationExecutor.markBlockAction();
                lp.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
                GhostBlockFixer.onBlockBroken(fPos);
                task.sentFinish = true;
                task.retryDelay = 4;
            } finally {
                if (swapped) {
                    SlotManager.release(lp);
                }
            }
        };

        if (ModConfig.speedMineRotate && !immediatePacketContext) {
            Vec3 eye = player.getEyePosition();
            Vec3 aim = Vec3.atCenterOf(fPos);
            RotationManager.request(
                    ROT_OWNER, RotationManager.PRIO_MINE,
                    RotationManager.getYawTo(eye, aim),
                    RotationManager.getPitchTo(eye, aim),
                    2, false
            );
            PostRotationExecutor.schedule(() -> {
                Minecraft mc = Minecraft.getInstance();
                LocalPlayer lp = mc.player;
                if (lp == null || !lp.isAlive()) return;
                if (ModConfig.moveFixEnabled
                        && !RotationManager.isServerAimedAtBox(lp.getEyePosition(), new AABB(fPos), 5.6)) {
                    return;
                }
                finishAction.run();
            });
        } else {
            finishAction.run();
        }
    }

    private static void sendAction(LocalPlayer player, ServerboundPlayerActionPacket.Action action, BlockPos pos, Direction dir) {
        if (player == null || player.connection == null) return;
        if (action == ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK) {
            // GrimAC 2.3.75 BadPacketsH (sequence == 0) + PositionBreakB (faceId == 0 -> Direction.DOWN)
            player.connection.send(new ServerboundPlayerActionPacket(action, pos, Direction.DOWN, 0));
            return;
        }
        int seq = GrimModules.nextPredictionSequence(player.level());
        player.connection.send(new ServerboundPlayerActionPacket(action, pos, dir, seq));
    }

    private static double getBreakThreshold() {
        return ModConfig.clamp(ModConfig.speedMinePercent, 70, 100) / 100.0;
    }

    private static int pickToolSlot(LocalPlayer player, BlockState state) {
        int best = ToolHelper.findBestToolSlot(player, state);
        return best != -1 ? best : player.getInventory().getSelectedSlot();
    }

    /**
     * Точный расчёт прогресса копания за 1 тик под Minecraft 26.3 (Meteor 26.3 BlockUtils.getBreakDelta).
     */
    public static double calcBreakDelta(LocalPlayer player, int slot, BlockState state, Level level, BlockPos pos) {
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness < 0.0F) return 0.0;
        if (hardness == 0.0F) return 1.0;

        ItemStack tool = (slot >= 0 && slot <= 8) ? player.getInventory().getItem(slot) : player.getMainHandItem();
        double speed = tool.getDestroySpeed(state);

        if (speed > 1.0 && !tool.isEmpty()) {
            int eff = AutoArmor.getEnchantLevel(tool, "efficiency");
            if (eff > 0) {
                speed += eff * eff + 1.0;
            }
        }

        if (MobEffectUtil.hasDigSpeed(player)) {
            speed *= 1.0 + (MobEffectUtil.getDigSpeedAmplification(player) + 1) * 0.2;
        }

        MobEffectInstance fatigue = player.getEffect(MobEffects.MINING_FATIGUE);
        if (fatigue != null) {
            double mul = switch (fatigue.getAmplifier()) {
                case 0 -> 0.3;
                case 1 -> 0.09;
                case 2 -> 0.0027;
                default -> 8.1E-4;
            };
            speed *= mul;
        }

        if (player.isEyeInFluid(FluidTags.WATER)) {
            speed *= player.getAttributeValue(Attributes.SUBMERGED_MINING_SPEED);
        }

        if (!player.onGround()) {
            speed /= 5.0;
        }

        boolean correct = !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state);
        return speed / hardness / (correct ? 30.0 : 100.0);
    }
}
