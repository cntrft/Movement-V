package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import org.lavaelytraunfix.core.RotationManager;

import java.util.ArrayList;
import java.util.List;

public final class BedrockBreaker {

    private enum Phase {
        IDLE,
        PLACE_PISTON,
        PLACE_LEVER,
        POWER_LEVER,
        WAIT_EXTEND,
        MINING_PISTON,
        CLEANUP
    }

    public static final String ROT_OWNER = "BedrockBreaker";

    private static Phase phase = Phase.IDLE;
    private static BlockPos targetPos;
    private static BlockPos pistonPos;
    private static Direction targetDir;     // направление от поршня В бедрок
    private static Direction extDir;        // направление первичного выдвижения поршня (в воздух)
    private static BlockPos powerPos;
    private static BlockPos leverSupportPos;
    private static Direction leverAttachFace;

    private static int origSlot = -1;
    private static int pistonSlot = -1;
    private static int leverSlot = -1;
    private static int pickaxeSlot = -1;

    private static int waitTicks = 0;
    private static int timeoutTicks = 0;
    private static int rotWaitTicks = 0;
    private static float mineProgress = 0.0F;
    private static int mineTicks = 0;

    private BedrockBreaker() {}

    public static boolean isActive() {
        return phase != Phase.IDLE;
    }

    public static void reset() {
        phase = Phase.IDLE;
        targetPos = null;
        pistonPos = null;
        powerPos = null;
        leverSupportPos = null;
        origSlot = -1;
        waitTicks = 0;
        timeoutTicks = 0;
        rotWaitTicks = 0;
        mineProgress = 0.0F;
        mineTicks = 0;
        RotationManager.clearOwner(ROT_OWNER);
    }

    public static boolean tryStart(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        if (player == null || mc.gameMode == null || !player.isAlive()) {
            return false;
        }
        if (isActive()) {
            ChatCommands.sendChat("§b[VVVariousTweaks] §eЛоматель бедрока уже работает.");
            return false;
        }
        if (player.isShiftKeyDown()) {
            ChatCommands.sendChat("§b[VVVariousTweaks] §eОтпустите Shift перед запуском ломателя бедрока.");
            return false;
        }

        Level level = player.level();
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(4.5));
        BlockHitResult hit = level.clip(new ClipContext(
                eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player
        ));
        if (hit.getType() != HitResult.Type.BLOCK) {
            ChatCommands.sendChat("§b[VVVariousTweaks] §cНаведите прицел на блок бедрока (до 4.5 бл.).");
            return false;
        }

        BlockPos target = hit.getBlockPos();
        if (!level.getBlockState(target).is(Blocks.BEDROCK)) {
            ChatCommands.sendChat("§b[VVVariousTweaks] §cБлок под прицелом не является бедроком.");
            return false;
        }

        int pSlot = findHotbarPiston(player);
        int lSlot = findHotbarLever(player);
        int kSlot = findHotbarBestPickaxe(player, level, target);
        if (pSlot == -1 || lSlot == -1 || kSlot == -1) {
            List<String> missing = new ArrayList<>();
            if (pSlot == -1) missing.add("Поршень");
            if (lSlot == -1) missing.add("Рычаг");
            if (kSlot == -1) missing.add("Кирка");
            ChatCommands.sendChat("§b[VVVariousTweaks] §cПоложите в хотбар: §e" + String.join(", ", missing));
            return false;
        }

        if (!findPlacementGeometry(player, level, target, hit.getDirection())) {
            ChatCommands.sendChat("§b[VVVariousTweaks] §cНет места для поршня/рычага (или вы стоите прямо на блоке).");
            return false;
        }

        origSlot = player.getInventory().getSelectedSlot();
        pistonSlot = pSlot;
        leverSlot = lSlot;
        pickaxeSlot = kSlot;
        targetPos = target;
        waitTicks = 0;
        timeoutTicks = 0;
        rotWaitTicks = 0;
        mineTicks = 0;
        phase = Phase.PLACE_PISTON;
        return true;
    }

    public static void tick(LocalPlayer player) {
        if (phase == Phase.IDLE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        MultiPlayerGameMode gm = mc.gameMode;
        if (player == null || gm == null || !player.isAlive() || mc.level == null) {
            reset();
            return;
        }

        Level level = player.level();
        if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pistonPos)) > 30.25) {
            restoreSlot(player, gm);
            reset();
            ChatCommands.sendChat("§b[VVVariousTweaks] §cСлишком далеко от поршня — отмена.");
            return;
        }

        switch (phase) {
            case PLACE_PISTON -> {
                if (ModConfig.moveFixEnabled && !ensurePreRotatedForMoveFix(player, extDir)) {
                    return;
                }
                rotWaitTicks = 0;
                placePistonWithFacing(player, gm, extDir);
                phase = Phase.PLACE_LEVER;
            }

            case PLACE_LEVER -> {
                selectSlot(player, gm, leverSlot);
                Vec3 hitVec = faceCenter(leverSupportPos, leverAttachFace);
                BlockHitResult leverPlaceHit = new BlockHitResult(hitVec, leverAttachFace, leverSupportPos, false);
                gm.useItemOn(player, InteractionHand.MAIN_HAND, leverPlaceHit);
                phase = Phase.POWER_LEVER;
            }

            case POWER_LEVER -> {
                selectSlot(player, gm, pickaxeSlot);
                BlockHitResult leverClick = new BlockHitResult(Vec3.atCenterOf(powerPos), Direction.UP, powerPos, false);
                gm.useItemOn(player, InteractionHand.MAIN_HAND, leverClick);
                waitTicks = 2;
                timeoutTicks = 12;
                phase = Phase.WAIT_EXTEND;
            }

            case WAIT_EXTEND -> {
                if (ModConfig.moveFixEnabled) {
                    requestFacingRotation(player, targetDir);
                }
                if (waitTicks > 0) {
                    waitTicks--;
                    return;
                }
                BlockState pState = level.getBlockState(pistonPos);
                boolean extended = (pState.is(Blocks.PISTON) || pState.is(Blocks.STICKY_PISTON))
                        && pState.hasProperty(PistonBaseBlock.EXTENDED)
                        && pState.getValue(PistonBaseBlock.EXTENDED);
                if (!extended) {
                    timeoutTicks--;
                    if (timeoutTicks <= 0) {
                        restoreSlot(player, gm);
                        reset();
                        ChatCommands.sendChat("§b[VVVariousTweaks] §cПоршень не выдвинулся — отмена.");
                    }
                    return;
                }

                selectSlot(player, gm, pickaxeSlot);
                float tickDelta = pState.getDestroyProgress(player, level, pistonPos);
                if (tickDelta <= 0.0F) {
                    restoreSlot(player, gm);
                    reset();
                    return;
                }

                if (tickDelta >= 1.0F) {
                    if (ModConfig.moveFixEnabled && !ensurePreRotatedForMoveFix(player, targetDir)) {
                        return;
                    }
                    rotWaitTicks = 0;
                    executeHeadlessSwap(player, gm, true);
                    waitTicks = 3;
                    phase = Phase.CLEANUP;
                } else {
                    player.connection.send(new ServerboundPlayerActionPacket(
                            ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pistonPos, Direction.UP,
                            GrimModules.nextPredictionSequence(level)
                    ));
                    mineProgress = tickDelta;
                    mineTicks = 1;
                    phase = Phase.MINING_PISTON;
                }
            }

            case MINING_PISTON -> {
                if (ModConfig.moveFixEnabled) {
                    requestFacingRotation(player, targetDir);
                }
                selectSlot(player, gm, pickaxeSlot);
                BlockState curPiston = level.getBlockState(pistonPos);
                mineProgress += curPiston.getDestroyProgress(player, level, pistonPos);
                mineTicks++;
                if (mineProgress >= 1.0F) {
                    if (ModConfig.moveFixEnabled && !ensurePreRotatedForMoveFix(player, targetDir)) {
                        return;
                    }
                    rotWaitTicks = 0;
                    executeHeadlessSwap(player, gm, false);
                    waitTicks = 3;
                    phase = Phase.CLEANUP;
                } else if (mineTicks > 50) {
                    player.connection.send(new ServerboundPlayerActionPacket(
                            ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, pistonPos, Direction.DOWN, 0
                    ));
                    restoreSlot(player, gm);
                    reset();
                    ChatCommands.sendChat("§b[VVVariousTweaks] §cТаймаут ломания поршня.");
                }
            }

            case CLEANUP -> {
                if (waitTicks > 0) {
                    waitTicks--;
                    return;
                }
                // Мгновенно ломаем рычаг, чтобы вернуть его обратно
                if (level.getBlockState(powerPos).is(Blocks.LEVER)) {
                    player.connection.send(new ServerboundPlayerActionPacket(
                            ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, powerPos, Direction.UP,
                            GrimModules.nextPredictionSequence(level)
                    ));
                }
                restoreSlot(player, gm);
                if (!level.getBlockState(targetPos).is(Blocks.BEDROCK)) {
                    ChatCommands.sendChat("§b[VVVariousTweaks] §aБедрок сломан!");
                } else {
                    ChatCommands.sendChat("§b[VVVariousTweaks] §eЦикл завершён (проверьте настройку allow-headless-pistons на сервере).");
                }
                reset();
            }

            default -> reset();
        }
    }

    private static void executeHeadlessSwap(LocalPlayer player, MultiPlayerGameMode gm, boolean instantBreak) {
        // 1. Выключаем рычаг (планирует втягивание старого поршня на конец тика, не сбивая копание)
        BlockHitResult leverClick = new BlockHitResult(Vec3.atCenterOf(powerPos), Direction.UP, powerPos, false);
        gm.useItemOn(player, InteractionHand.MAIN_HAND, leverClick);

        // 2. В этот же тик доламываем старый поршень
        ServerboundPlayerActionPacket.Action breakAction = instantBreak
                ? ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                : ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK;
        player.connection.send(new ServerboundPlayerActionPacket(breakAction, pistonPos, Direction.UP, GrimModules.nextPredictionSequence(player.level())));

        // 3. В этот же тик ставим новый поршень лицом прямо В бедрок (targetDir)
        placePistonWithFacing(player, gm, targetDir);
    }

    private static void placePistonWithFacing(LocalPlayer player, MultiPlayerGameMode gm, Direction facing) {
        float prevYaw = player.getYRot();
        float prevPitch = player.getXRot();
        float[] rot = rotationForPistonFacing(facing, prevYaw);

        RotationManager.request(ROT_OWNER, RotationManager.PRIO_BEDROCK, rot[0], rot[1], 2, true);
        selectSlot(player, gm, pistonSlot);
        player.setYRot(rot[0]);
        player.setXRot(rot[1]);
        try {
            if (!ModConfig.moveFixEnabled) {
                LavaSpoofState.sendingInternalPacket = true;
                try {
                    player.connection.send(new ServerboundMovePlayerPacket.Rot(
                            rot[0], rot[1], player.onGround(), player.horizontalCollision
                    ));
                    RotationManager.onSentRotation(rot[0], rot[1]);
                } finally {
                    LavaSpoofState.sendingInternalPacket = false;
                }
            }
            Direction faceFromTarget = targetDir.getOpposite();
            Vec3 hitVec = faceCenter(targetPos, faceFromTarget);
            BlockHitResult placeHit = new BlockHitResult(hitVec, faceFromTarget, targetPos, false);
            gm.useItemOn(player, InteractionHand.MAIN_HAND, placeHit);
        } finally {
            player.setYRot(prevYaw);
            player.setXRot(prevPitch);
        }
    }

    private static void requestFacingRotation(LocalPlayer player, Direction facing) {
        float[] rot = rotationForPistonFacing(facing, player.getYRot());
        RotationManager.request(ROT_OWNER, RotationManager.PRIO_BEDROCK, rot[0], rot[1], 3, true);
    }

    /**
     * Под MoveFix не шлём лишний MovePlayerPacket.Rot (GrimAC TickTimer), а заранее поворачиваем серверный взгляд
     * на 1 тик раньше и дожидаемся, пока lastSentYaw/Pitch уже ушли на сервер.
     */
    private static boolean ensurePreRotatedForMoveFix(LocalPlayer player, Direction facing) {
        float[] rot = rotationForPistonFacing(facing, player.getYRot());
        RotationManager.request(ROT_OWNER, RotationManager.PRIO_BEDROCK, rot[0], rot[1], 3, true);
        boolean pitchOk = Math.abs(RotationManager.getLastSentPitch() - rot[1]) <= 15.0F;
        boolean yawOk = (facing == Direction.UP || facing == Direction.DOWN)
                || Math.abs(Mth.wrapDegrees(RotationManager.getLastSentYaw() - rot[0])) <= 18.0F;
        if (pitchOk && yawOk) {
            return true;
        }
        rotWaitTicks++;
        return rotWaitTicks > 6;
    }

    private static float[] rotationForPistonFacing(Direction facing, float currentYaw) {
        // Поршень ставится лицом К игроку, поэтому взгляд направлен в противоположную сторону
        return switch (facing) {
            case UP -> new float[]{currentYaw, 90.0F};
            case DOWN -> new float[]{currentYaw, -90.0F};
            case NORTH -> new float[]{0.0F, 0.0F};
            case SOUTH -> new float[]{180.0F, 0.0F};
            case EAST -> new float[]{90.0F, 0.0F};
            case WEST -> new float[]{-90.0F, 0.0F};
        };
    }

    private static boolean findPlacementGeometry(
            LocalPlayer player, Level level, BlockPos target, Direction clickedFace
    ) {
        Vec3 eye = player.getEyePosition();
        AABB playerBox = player.getBoundingBox();

        List<Direction> faceOrder = new ArrayList<>(6);
        faceOrder.add(clickedFace);
        for (Direction d : Direction.values()) {
            if (d != clickedFace) {
                faceOrder.add(d);
            }
        }

        for (Direction face : faceOrder) {
            BlockPos candPiston = target.relative(face);
            if (!level.getBlockState(candPiston).canBeReplaced()) continue;
            if (eye.distanceToSqr(Vec3.atCenterOf(candPiston)) > 20.25) continue;
            if (playerBox.intersects(new AABB(candPiston))) continue;

            Direction candTargetDir = face.getOpposite();

            // Подбираем направление выдвижения (в воздух), сначала предпочитая ту же ось
            List<Direction> extOrder = new ArrayList<>(5);
            extOrder.add(face);
            for (Direction d : Direction.values()) {
                if (d != candTargetDir && d != face) {
                    extOrder.add(d);
                }
            }

            for (Direction candExt : extOrder) {
                BlockPos headPos = candPiston.relative(candExt);
                if (!level.getBlockState(headPos).canBeReplaced()) continue;

                // Подбираем позицию рычага рядом с поршнем (не в бедроке и не в голове поршня)
                for (Direction powerSide : Direction.values()) {
                    if (powerSide == candTargetDir || powerSide == candExt) continue;
                    BlockPos candPower = candPiston.relative(powerSide);
                    if (!level.getBlockState(candPower).canBeReplaced()) continue;
                    if (eye.distanceToSqr(Vec3.atCenterOf(candPower)) > 20.25) continue;

                    // Ищем опору для рычага (сначала НЕ сам поршень)
                    for (Direction supDir : Direction.values()) {
                        BlockPos sup = candPower.relative(supDir);
                        if (sup.equals(candPiston) || sup.equals(headPos)) continue;
                        Direction attach = supDir.getOpposite();
                        if (level.getBlockState(sup).isFaceSturdy(level, sup, attach)) {
                            pistonPos = candPiston;
                            targetDir = candTargetDir;
                            extDir = candExt;
                            powerPos = candPower;
                            leverSupportPos = sup;
                            leverAttachFace = attach;
                            return true;
                        }
                    }

                    // Резервный вариант: крепим рычаг на боковую грань самого поршня
                    pistonPos = candPiston;
                    targetDir = candTargetDir;
                    extDir = candExt;
                    powerPos = candPower;
                    leverSupportPos = candPiston;
                    leverAttachFace = powerSide;
                    return true;
                }
            }
        }
        return false;
    }

    private static Vec3 faceCenter(BlockPos pos, Direction face) {
        return Vec3.atCenterOf(pos).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
    }

    private static int findHotbarPiston(LocalPlayer player) {
        int sticky = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.getInventory().getItem(i);
            if (st.is(Items.PISTON)) return i;
            if (st.is(Items.STICKY_PISTON) && sticky == -1) sticky = i;
        }
        return sticky;
    }

    private static int findHotbarLever(LocalPlayer player) {
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(Items.LEVER)) {
                return i;
            }
        }
        return -1;
    }

    private static int findHotbarBestPickaxe(LocalPlayer player, Level level, BlockPos pos) {
        BlockState pistonState = Blocks.PISTON.defaultBlockState();
        int bestSlot = -1;
        float bestSpeed = 0.0F;
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.getInventory().getItem(i);
            if (st.is(ItemTags.PICKAXES)) {
                float speed = st.getDestroySpeed(pistonState);
                int eff = AutoArmor.getEnchantLevel(st, "efficiency");
                if (eff > 0) {
                    speed += eff * eff + 1.0F;
                }
                if (speed > bestSpeed) {
                    bestSpeed = speed;
                    bestSlot = i;
                }
            }
        }
        return bestSlot;
    }

    private static void selectSlot(LocalPlayer player, MultiPlayerGameMode gm, int slot) {
        if (slot < 0 || slot > 8) return;
        if (player.getInventory().getSelectedSlot() != slot) {
            player.getInventory().setSelectedSlot(slot);
        }
        if (gm instanceof CarriedItemSync sync) {
            sync.vv$syncCarriedItem();
        }
    }

    private static void restoreSlot(LocalPlayer player, MultiPlayerGameMode gm) {
        if (origSlot >= 0 && origSlot <= 8) {
            selectSlot(player, gm, origSlot);
        }
    }
}
