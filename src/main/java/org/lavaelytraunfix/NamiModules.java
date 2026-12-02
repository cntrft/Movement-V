package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.core.InventoryActionManager;
import org.lavaelytraunfix.core.SlotManager;

import java.util.function.Predicate;

public final class NamiModules {
    private static int autoTotemCooldown = 0;
    private static boolean hadTotemInSession = false;

    private NamiModules() {}

    public static void reset() {
        autoTotemCooldown = 0;
        hadTotemInSession = false;
    }

    public static void tick(LocalPlayer player) {
        if (autoTotemCooldown > 0) {
            autoTotemCooldown--;
        }
        if (player == null || !player.isAlive()) {
            return;
        }

        if (countTotems(player) > 0) {
            hadTotemInSession = true;
        }

        tickAutoLog(player);
        tickAutoTotem(player);
    }

    private static void tickAutoLog(LocalPlayer player) {
        if (!ModConfig.autoLogEnabled || player.isSpectator() || player.isCreative()) {
            return;
        }
        float totalHp = player.getHealth() + player.getAbsorptionAmount();
        String reason = null;

        if (totalHp <= ModConfig.autoLogHealth) {
            reason = String.format("здоровье %.1f <= %d", totalHp, ModConfig.autoLogHealth);
        } else if (ModConfig.autoLogNoTotems && hadTotemInSession && countTotems(player) == 0) {
            reason = "закончились тотемы";
        } else if (ModConfig.autoLogLowArmor && hasCriticalArmor(player)) {
            reason = "критическая прочность брони (<10%)";
        } else if (ModConfig.autoLogOnEnemy) {
            Player threat = findNearbyEnemy(player, ModConfig.clamp(ModConfig.autoLogEnemyRange, 8, 96));
            if (threat != null) {
                reason = "рядом враг: " + threat.getScoreboardName();
            }
        }

        if (reason != null) {
            ModConfig.autoLogEnabled = false;
            ModConfig.save();
            if (player.connection != null && player.connection.getConnection() != null) {
                player.connection.getConnection().disconnect(
                        Component.literal("§b[VVVariousTweaks] §cAutoLog: " + reason)
                );
            }
        }
    }

    private static void tickAutoTotem(LocalPlayer player) {
        if (!ModConfig.autoTotemEnabled) {
            return;
        }
        if (!InventoryActionManager.canOperateInventory(player)) {
            return;
        }

        float totalHp = player.getHealth() + player.getAbsorptionAmount();
        boolean lethalCrystal = ModConfig.autoTotemLethal && hasLethalCrystal(player, totalHp);
        boolean lethalFall = ModConfig.autoTotemLethal
                && !player.isFallFlying()
                && !player.isInWater()
                && player.fallDistance >= 4.0F
                && (Math.max(0.0F, player.fallDistance - 3.0F) + 1.5F >= totalHp);
        boolean maceDive = ModConfig.autoTotemMaceDive && isMaceDivingAtPlayer(player);

        boolean emergency = totalHp <= ModConfig.autoTotemHealth
                || lethalCrystal
                || lethalFall
                || maceDive
                || player.fallDistance >= 8.0F;

        // Аварийная подстановка тотема всегда обходит обычный кулдаун (спасает при резком спавне кристалла / падении)
        if (autoTotemCooldown > 0 && (!emergency || player.getOffhandItem().is(Items.TOTEM_OF_UNDYING))) {
            return;
        }

        // 1. Аварийный режим -> строго тотем в левую руку (и при угрозе — Mainhand Totem)
        if (emergency || ModConfig.autoTotemOffhandMode == 0) {
            if (!player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
                boolean equipped = equipToOffhand(player, st -> st.is(Items.TOTEM_OF_UNDYING), true);
                if (equipped) {
                    autoTotemCooldown = computeSwapCooldown(player, 3);
                    return;
                }
            }
            if (emergency && ModConfig.autoTotemMainhand
                    && !player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)
                    && !player.getMainHandItem().is(Items.TOTEM_OF_UNDYING)
                    && !SlotManager.isLocked()) {
                int hotbarTotem = findHotbarSlot(player, st -> st.is(Items.TOTEM_OF_UNDYING));
                if (hotbarTotem != -1) {
                    SlotManager.selectNormal(player, "MainhandTotem", hotbarTotem);
                }
            }
            return;
        }

        // 2. Безопасный режим -> дополнительный предмет в оффхэнд (Гэппл / Кристалл)
        Minecraft mc = Minecraft.getInstance();
        int mode = ModConfig.autoTotemOffhandMode;
        Item desired = null;

        if (mode == 1) {
            // Гэппл при ПКМ с оружием в основной руке
            boolean holdingWeapon = isCombatSwordOrAxe(player.getMainHandItem());
            boolean useDown = mc.options != null && mc.options.keyUse.isDown() && mc.gui.screen() == null;
            if (holdingWeapon && useDown) {
                desired = pickGoldenApple(player);
            }
        } else if (mode == 2) {
            desired = pickGoldenApple(player);
        } else if (mode == 3) {
            desired = Items.END_CRYSTAL;
        }

        if (desired != null) {
            final Item targetItem = desired;
            if (!player.getOffhandItem().is(targetItem)) {
                if (equipToOffhand(player, st -> st.is(targetItem), false)) {
                    autoTotemCooldown = computeSwapCooldown(player, 4);
                }
            }
        } else if (!player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            if (equipToOffhand(player, st -> st.is(Items.TOTEM_OF_UNDYING), false)) {
                autoTotemCooldown = computeSwapCooldown(player, 4);
            }
        }
    }

    private static boolean equipToOffhand(LocalPlayer player, Predicate<ItemStack> matcher, boolean emergency) {
        int prio = emergency ? InventoryActionManager.PRIO_TOTEM : (InventoryActionManager.PRIO_TOTEM - 10);

        // Сначала хотбар: в строгом режиме GrimAC используем легитный F-свап (работает на бегу)
        int hotbarSlot = findHotbarSlot(player, matcher);
        if (hotbarSlot != -1) {
            if (ModConfig.autoTotemStrict && InventoryActionManager.swapWithOffhandHotbarF(player, hotbarSlot)) {
                return true;
            }
            if (InventoryActionManager.swapSlotWithOffhand(player, 36 + hotbarSlot, prio, ModConfig.autoTotemStrict)) {
                return true;
            }
        }

        // Затем основной инвентарь (1-кликовый ContainerInput.SWAP button=40)
        for (int i = 9; i < 36; i++) {
            if (matcher.test(player.getInventory().getItem(i))) {
                if (InventoryActionManager.swapSlotWithOffhand(player, i, prio, ModConfig.autoTotemStrict)) {
                    return true;
                }
                if (!ModConfig.autoTotemStrict && InventoryActionManager.swapTwoSlots(player, i, 45, prio, false)) {
                    return true;
                }
                return false;
            }
        }
        return false;
    }

    private static Item pickGoldenApple(LocalPlayer player) {
        boolean hasGapple = hasItem(player, Items.GOLDEN_APPLE);
        boolean hasEgapple = hasItem(player, Items.ENCHANTED_GOLDEN_APPLE);
        if (!hasGapple && !hasEgapple) return null;
        if (ModConfig.autoTotemCrapple) {
            if (hasGapple && (player.hasEffect(MobEffects.ABSORPTION) || !hasEgapple)) {
                return Items.GOLDEN_APPLE;
            }
            return hasEgapple ? Items.ENCHANTED_GOLDEN_APPLE : Items.GOLDEN_APPLE;
        }
        return hasEgapple ? Items.ENCHANTED_GOLDEN_APPLE : Items.GOLDEN_APPLE;
    }

    private static boolean hasLethalCrystal(LocalPlayer player, float totalHp) {
        if (player.level() == null) return false;
        AABB search = player.getBoundingBox().inflate(12.0);
        for (Entity e : player.level().getEntities(player, search, CrystalAura::isEndCrystal)) {
            if (!e.isAlive()) continue;
            if (player.distanceToSqr(e) > 144.0) continue;
            double dmg = CrystalAura.calcSelfCrystalDamage(player.level(), new Vec3(e.getX(), e.getY(), e.getZ()), player);
            if (dmg >= totalHp - 1.0) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMaceDivingAtPlayer(LocalPlayer player) {
        if (player.level() == null) return false;
        AABB search = player.getBoundingBox().inflate(6.0, 16.0, 6.0);
        for (Entity e : player.level().getEntities(player, search, ent -> ent instanceof LivingEntity && ent.isAlive() && !ent.isSpectator())) {
            LivingEntity le = (LivingEntity) e;
            if (le instanceof Player p && ModConfig.friendProtectEnabled && ModConfig.isFriend(p.getScoreboardName())) {
                continue;
            }
            if (!le.getMainHandItem().is(Items.MACE)) continue;
            if (le.getY() <= player.getY() + 1.0) continue;
            double fallSpeed = le.yo - le.getY();
            if (fallSpeed < 0.30) continue;
            double hDist = Math.hypot(le.getX() - player.getX(), le.getZ() - player.getZ());
            if (hDist <= 5.0) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasCriticalArmor(LocalPlayer player) {
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (EquipmentSlot slot : slots) {
            ItemStack st = player.getItemBySlot(slot);
            if (!st.isEmpty() && !st.has(DataComponents.GLIDER) && AutoArmor.isBelowDurability(st, 10)) {
                return true;
            }
        }
        return false;
    }

    private static Player findNearbyEnemy(LocalPlayer self, int range) {
        double maxSq = (double) range * (double) range;
        for (Player p : self.level().players()) {
            if (p == self || !p.isAlive() || p.isSpectator() || p.isCreative()) continue;
            if (ModConfig.isFriend(p.getScoreboardName())) continue;
            if (self.distanceToSqr(p) <= maxSq) {
                return p;
            }
        }
        return null;
    }

    private static boolean isCombatSwordOrAxe(ItemStack st) {
        if (st == null || st.isEmpty()) return false;
        return st.is(ItemTags.SWORDS) || st.is(ItemTags.AXES) || st.is(Items.MACE);
    }

    private static boolean hasItem(LocalPlayer player, Item item) {
        if (player.getOffhandItem().is(item)) return true;
        for (int i = 0; i < 36; i++) {
            if (player.getInventory().getItem(i).is(item)) return true;
        }
        return false;
    }

    private static int findHotbarSlot(LocalPlayer player, Predicate<ItemStack> matcher) {
        for (int i = 0; i < 9; i++) {
            if (matcher.test(player.getInventory().getItem(i))) return i;
        }
        return -1;
    }

    private static int computeSwapCooldown(LocalPlayer player, int minTicks) {
        int pingMs = 0;
        if (player != null && player.connection != null) {
            PlayerInfo info = player.connection.getPlayerInfo(player.getUUID());
            if (info != null) {
                pingMs = Math.max(0, info.getLatency());
            }
        }
        int pingTicks = (pingMs + 49) / 50;
        return ModConfig.clamp(Math.max(minTicks, pingTicks + 2), minTicks, 10);
    }

    public static int countTotems(LocalPlayer player) {
        int c = 0;
        if (player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) c++;
        for (int i = 0; i < 36; i++) {
            if (player.getInventory().getItem(i).is(Items.TOTEM_OF_UNDYING)) {
                c++;
            }
        }
        return c;
    }
}
