package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;
import org.lavaelytraunfix.core.SlotManager;

public final class Surround {
    public static final String ROT_OWNER = "Surround";
    private static int startY = Integer.MIN_VALUE;
    private static boolean centered = false;
    private static int placeDelay = 0;

    private Surround() {}

    public static void reset() {
        startY = Integer.MIN_VALUE;
        centered = false;
        placeDelay = 0;
        RotationManager.clearOwner(ROT_OWNER);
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

        if (ModConfig.grimAcModeEnabled && !SetbackTracker.hasPassed(200L)) {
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
                if (ModConfig.grimAcModeEnabled) {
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

        BlockPos feet = player.blockPosition();
        Direction[] cardinals = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        int maxPerTick = ModConfig.grimAcModeEnabled ? 1 : 3;
        int placed = 0;

        MultiPlayerGameMode gm = mc.gameMode;
        for (Direction dir : cardinals) {
            if (placed >= maxPerTick) break;
            BlockPos targetPos = feet.relative(dir);
            if (!mc.level.getBlockState(targetPos).canBeReplaced()) {
                continue;
            }
            if (hasBlockingEntity(mc.level, targetPos)) {
                continue;
            }

            BlockHitResult hit = findSupportHit(mc.level, targetPos);
            if (hit == null) {
                BlockPos belowSupport = targetPos.below();
                if (mc.level.getBlockState(belowSupport).canBeReplaced()) {
                    hit = findSupportHit(mc.level, belowSupport);
                }
            }
            if (hit == null) {
                continue;
            }

            if (ModConfig.surroundRotate || ModConfig.grimAcModeEnabled) {
                Vec3 eye = player.getEyePosition();
                float yaw = RotationManager.getYawTo(eye, hit.getLocation());
                float pitch = RotationManager.getPitchTo(eye, hit.getLocation());
                RotationManager.request(ROT_OWNER, RotationManager.PRIO_SURROUND, yaw, pitch, 2, false);
                if (ModConfig.grimAcModeEnabled
                        && !RotationManager.isServerAimedAtBox(eye, new AABB(hit.getBlockPos()), 4.8)) {
                    return;
                }
            }

            boolean swapped = SlotManager.acquireSilent(player, ROT_OWNER, obiSlot);
            if (!swapped) return;
            try {
                gm.useItemOn(player, InteractionHand.MAIN_HAND, hit);
                player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
                placed++;
            } finally {
                SlotManager.release(player);
            }
        }

        if (placed > 0) {
            placeDelay = ModConfig.grimAcModeEnabled ? 1 : 0;
        }
    }

    private static boolean hasBlockingEntity(Level level, BlockPos pos) {
        AABB box = new AABB(pos);
        for (Entity e : level.getEntities((Entity) null, box, ent -> ent != null && ent.isAlive() && !ent.isSpectator())) {
            String path = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();
            if (!path.equals("item") && !path.equals("experience_orb") && !path.equals("arrow")) {
                return true;
            }
        }
        return false;
    }

    private static BlockHitResult findSupportHit(Level level, BlockPos target) {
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

    private static int findBlastResistantSlot(LocalPlayer player) {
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
