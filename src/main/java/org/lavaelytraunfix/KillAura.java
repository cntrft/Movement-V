package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ShulkerBullet;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

public final class KillAura {
    public static Entity currentTarget = null;
    public static boolean rotationActive = false;
    public static float serverYaw = 0.0F;
    public static float serverPitch = 0.0F;
    private static int holdTicksLeft = 0;

    private KillAura() {}

    public static void reset() {
        currentTarget = null;
        rotationActive = false;
        holdTicksLeft = 0;
    }

    public static void toggle() {
        ModConfig.auraEnabled = !ModConfig.auraEnabled;
        if (!ModConfig.auraEnabled) {
            reset();
        }
        ModConfig.save();
        ChatCommands.sendChat("§b[VVVariousTweaks] §fKillAura: " + (ModConfig.auraEnabled ? "§aВКЛ" : "§7ВЫКЛ"));
    }

    public static void tick(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        if (!ModConfig.auraEnabled
                || player == null
                || mc.level == null
                || mc.gameMode == null
                || !player.isAlive()
                || player.isSpectator()) {
            reset();
            return;
        }

        if (holdTicksLeft > 0) {
            holdTicksLeft--;
        } else {
            rotationActive = false;
        }

        // Не мешаем, если игрок использует предмет в основной руке
        if (player.isUsingItem() && player.getUseItem() == player.getMainHandItem()) {
            currentTarget = null;
            return;
        }

        // Multitask: если выключен, не бьём во время еды/использования предмета в любой руке
        if (!ModConfig.auraMultitask && player.isUsingItem()) {
            currentTarget = null;
            return;
        }

        ItemStack held = player.getMainHandItem();
        if (ModConfig.auraSwapMode == 1 && !isWeapon(held)) {
            currentTarget = null;
            return;
        }

        double range = ModConfig.clamp(ModConfig.auraRangeTenths, 10, 60) / 10.0;
        Entity target = findBestTarget(player, range);
        if (target == null) {
            currentTarget = null;
            return;
        }
        currentTarget = target;

        boolean skipCooldown = target instanceof ShulkerBullet;
        float requiredCharge = ModConfig.clamp(ModConfig.auraDelayPercent, 0, 100) / 100.0F;
        float currentCharge = player.getAttackStrengthScale(0.5F);

        Vec3 eyePos = getBestEyePos(player, target);
        Vec3 aimPoint = clampPointToBox(eyePos, target.getBoundingBox());
        if (eyePos.distanceTo(aimPoint) > range) {
            currentTarget = null;
            return;
        }

        float targetYaw = getYawTo(eyePos, aimPoint);
        float targetPitch = getPitchTo(eyePos, aimPoint);
        boolean insideBox = target.getBoundingBox().contains(eyePos);

        // Режим поворотов: 0 = Silent, 1 = Hold, 2 = None
        int rotMode = ModConfig.auraRotateMode;
        boolean readyToRotate = skipCooldown
                || rotMode == 1
                || currentCharge >= Math.max(0.0F, requiredCharge - 0.12F);

        boolean canAttack = (rotMode == 2) || insideBox;

        if (rotMode != 2 && readyToRotate) {
            if (!rotationActive) {
                serverYaw = player.getYRot();
                serverPitch = player.getXRot();
            }
            // Плавный шаг поворота (в режиме GrimAC ограничиваем шаг для 100% легитности)
            float maxStep = ModConfig.grimAcModeEnabled ? 55.0F : 180.0F;
            serverYaw = stepAngle(serverYaw, targetYaw, maxStep);
            serverPitch = Mth.clamp(stepAngle(serverPitch, targetPitch, maxStep), -90.0F, 90.0F);
            rotationActive = true;
            holdTicksLeft = (rotMode == 1) ? 3 : 1;

            if (!canAttack) {
                canAttack = raycastHitsBox(eyePos, target.getBoundingBox().inflate(0.08), range, serverYaw, serverPitch);
            }
        }

        if (!canAttack) {
            return;
        }

        if (!skipCooldown && currentCharge < requiredCharge) {
            return;
        }

        // Остановка спринта (Пакетный W-tap)
        boolean stoppedSprint = false;
        if (ModConfig.auraSprintMode == 1 && !player.isShiftKeyDown() && player.isSprinting()) {
            LavaSpoofState.sendingInternalPacket = true;
            try {
                player.connection.send(new ServerboundPlayerCommandPacket(
                        player, ServerboundPlayerCommandPacket.Action.STOP_SPRINTING
                ));
                stoppedSprint = true;
            } finally {
                LavaSpoofState.sendingInternalPacket = false;
            }
        }

        // Свап на оружие: 2 = Обычный, 3 = Скрытый (Silent)
        MultiPlayerGameMode gm = mc.gameMode;
        int prevSlot = -1;
        if (ModConfig.auraSwapMode == 2 || ModConfig.auraSwapMode == 3) {
            int weaponSlot = findBestWeaponSlot(player);
            int curSlot = player.getInventory().getSelectedSlot();
            if (weaponSlot != -1 && weaponSlot != curSlot) {
                if (ModConfig.auraSwapMode == 3) {
                    prevSlot = curSlot;
                }
                player.getInventory().setSelectedSlot(weaponSlot);
                if (gm instanceof CarriedItemSync sync) {
                    sync.vv$syncCarriedItem();
                }
            }
        }

        try {
            gm.attack(player, target);
            if (ModConfig.auraSwing) {
                player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
            }
        } finally {
            if (prevSlot != -1) {
                player.getInventory().setSelectedSlot(prevSlot);
                if (gm instanceof CarriedItemSync sync) {
                    sync.vv$syncCarriedItem();
                }
            }
            if (stoppedSprint && !ModConfig.grimAcModeEnabled && !ModConfig.noHungerEnabled) {
                LavaSpoofState.sendingInternalPacket = true;
                try {
                    player.connection.send(new ServerboundPlayerCommandPacket(
                            player, ServerboundPlayerCommandPacket.Action.START_SPRINTING
                    ));
                } finally {
                    LavaSpoofState.sendingInternalPacket = false;
                }
            }
        }
    }

    private static Entity findBestTarget(LocalPlayer player, double range) {
        double maxDistSq = (range + 0.5) * (range + 0.5);
        Entity best = null;
        double bestScore = Double.MAX_VALUE;
        Vec3 eye = player.getEyePosition();

        AABB searchBox = player.getBoundingBox().inflate(range + 1.5);
        for (Entity e : player.level().getEntities(player, searchBox, ent -> ent != null && ent.isAlive() && !ent.isSpectator())) {
            if (!isAllowedTarget(e)) {
                continue;
            }
            Vec3 closest = clampPointToBox(eye, e.getBoundingBox());
            double dSq = eye.distanceToSqr(closest);
            if (dSq > maxDistSq) {
                continue;
            }

            double score = switch (ModConfig.auraSortMode) {
                case 1 -> (e instanceof LivingEntity le) ? (le.getHealth() + le.getAbsorptionAmount()) : 0.0;
                case 2 -> {
                    float yawDiff = Math.abs(Mth.wrapDegrees(getYawTo(eye, closest) - player.getYRot()));
                    float pitchDiff = Math.abs(getPitchTo(eye, closest) - player.getXRot());
                    yield yawDiff + pitchDiff;
                }
                default -> dSq;
            };

            if (score < bestScore) {
                bestScore = score;
                best = e;
            }
        }
        return best;
    }

    private static boolean isAllowedTarget(Entity e) {
        if (e instanceof ShulkerBullet) {
            return true;
        }
        if (!(e instanceof LivingEntity)) {
            return false;
        }
        if (e instanceof Player p) {
            if (ModConfig.friendProtectEnabled && ModConfig.isFriend(p.getScoreboardName())) {
                return false;
            }
            return ModConfig.auraTargetMode != 2;
        }
        boolean hostile = e instanceof Enemy;
        return switch (ModConfig.auraTargetMode) {
            case 1 -> false;          // Только игроки
            case 2 -> hostile;        // Только враждебные
            case 3 -> true;           // Все живые
            default -> hostile;       // Игроки + Враждебные мобы
        };
    }

    private static Vec3 getBestEyePos(LocalPlayer player, Entity target) {
        if (!ModConfig.auraStanceAbuse) {
            return player.getEyePosition();
        }
        double[] heights = {1.62, 1.27, 0.40};
        Vec3 base = player.position();
        Vec3 bestEye = player.getEyePosition();
        double bestDistSq = Double.MAX_VALUE;
        AABB box = target.getBoundingBox();
        for (double h : heights) {
            Vec3 cand = base.add(0.0, h, 0.0);
            double dSq = cand.distanceToSqr(clampPointToBox(cand, box));
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                bestEye = cand;
            }
        }
        return bestEye;
    }

    private static Vec3 clampPointToBox(Vec3 eye, AABB box) {
        double cx = Mth.clamp(eye.x, box.minX, box.maxX);
        double cy = Mth.clamp(eye.y, box.minY, box.maxY);
        double cz = Mth.clamp(eye.z, box.minZ, box.maxZ);
        return new Vec3(cx, cy, cz);
    }

    private static float getYawTo(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        return (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
    }

    private static float getPitchTo(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        double horiz = Math.hypot(dx, dz);
        return (float) -Math.toDegrees(Math.atan2(dy, horiz));
    }

    private static float stepAngle(float current, float target, float maxStep) {
        float diff = Mth.wrapDegrees(target - current);
        if (Math.abs(diff) <= maxStep) {
            return current + diff;
        }
        return current + Math.signum(diff) * maxStep;
    }

    private static boolean raycastHitsBox(Vec3 eye, AABB box, double range, float yaw, float pitch) {
        float pitchRad = pitch * Mth.DEG_TO_RAD;
        float yawRad = -yaw * Mth.DEG_TO_RAD;
        float cosYaw = Mth.cos(yawRad);
        float sinYaw = Mth.sin(yawRad);
        float cosPitch = Mth.cos(pitchRad);
        float sinPitch = Mth.sin(pitchRad);
        Vec3 look = new Vec3(sinYaw * cosPitch, -sinPitch, cosYaw * cosPitch);
        Vec3 end = eye.add(look.scale(range + 0.25));
        Optional<Vec3> hit = box.clip(eye, end);
        return hit.isPresent();
    }

    private static boolean isWeapon(ItemStack st) {
        if (st == null || st.isEmpty()) return false;
        return st.is(ItemTags.SWORDS)
                || st.is(ItemTags.AXES)
                || st.is(Items.MACE)
                || st.is(Items.TRIDENT);
    }

    private static int findBestWeaponSlot(LocalPlayer player) {
        int bestSlot = -1;
        int bestScore = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.getInventory().getItem(i);
            int score = weaponScore(st);
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    private static int weaponScore(ItemStack st) {
        if (st == null || st.isEmpty()) return 0;
        if (st.is(Items.NETHERITE_SWORD)) return 100;
        if (st.is(Items.DIAMOND_SWORD)) return 90;
        if (st.is(Items.MACE)) return 85;
        if (st.is(Items.IRON_SWORD)) return 75;
        if (st.is(Items.NETHERITE_AXE)) return 70;
        if (st.is(Items.DIAMOND_AXE)) return 65;
        if (st.is(Items.TRIDENT)) return 60;
        if (st.is(ItemTags.SWORDS)) return 50;
        if (st.is(ItemTags.AXES)) return 40;
        return 0;
    }
}
