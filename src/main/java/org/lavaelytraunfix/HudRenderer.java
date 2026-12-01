package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import org.lavaelytraunfix.core.BindManager;
import org.lavaelytraunfix.core.TickManager;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

public final class HudRenderer {
    private static boolean registered = false;
    private static volatile long lastNativeRenderNs = 0L;

    private static boolean gfxLookupDone = false;
    private static Method fillMethod = null;
    private static Method textMethod = null;
    private static int textMode = 0; // 1=(Font,String,i,i,i,b), 2=(Font,Comp,i,i,i,b), 3=(Font,String,i,i,i), 4=(Font,Comp,i,i,i)

    private HudRenderer() {}

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        if (!tryRegisterHudElementRegistry()) {
            tryRegisterHudRenderCallback();
        }
    }

    public static boolean isNativeHudWorking() {
        return (System.nanoTime() - lastNativeRenderNs) < 1_000_000_000L;
    }

    private static boolean tryRegisterHudElementRegistry() {
        try {
            Class<?> registryClass = Class.forName("net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry");
            for (Method m : registryClass.getMethods()) {
                if (!m.getName().equals("addLast") || m.getParameterCount() != 2) {
                    continue;
                }
                Class<?> idClass = m.getParameterTypes()[0];
                Class<?> elementInterface = m.getParameterTypes()[1];
                if (!elementInterface.isInterface()) {
                    continue;
                }
                Object id = createIdentifier(idClass, "lavaelytraunfix", "vvvarioustweaks_hud");
                if (id == null) {
                    continue;
                }
                Object proxy = createHudProxy(elementInterface);
                m.invoke(null, id, proxy);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean tryRegisterHudRenderCallback() {
        try {
            Class<?> cbClass = Class.forName("net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback");
            Object event = cbClass.getField("EVENT").get(null);
            Method registerMethod = event.getClass().getMethod("register", Object.class);
            Object proxy = createHudProxy(cbClass);
            registerMethod.invoke(event, proxy);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Object createHudProxy(Class<?> iface) {
        return Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[]{iface},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> "VVVariousTweaksHud";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> args != null && args.length == 1 && proxy == args[0];
                            default -> null;
                        };
                    }
                    if (args != null && args.length >= 1 && args[0] != null) {
                        render(args[0]);
                    }
                    return null;
                }
        );
    }

    private static Object createIdentifier(Class<?> idClass, String namespace, String path) {
        for (String name : new String[]{"fromNamespaceAndPath", "tryBuild", "of"}) {
            try {
                Method m = idClass.getMethod(name, String.class, String.class);
                return m.invoke(null, namespace, path);
            } catch (Throwable ignored) {
            }
        }
        for (String name : new String[]{"parse", "tryParse"}) {
            try {
                Method m = idClass.getMethod(name, String.class);
                return m.invoke(null, namespace + ":" + path);
            } catch (Throwable ignored) {
            }
        }
        try {
            Constructor<?> c = idClass.getDeclaredConstructor(String.class, String.class);
            c.setAccessible(true);
            return c.newInstance(namespace, path);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void render(Object graphics) {
        if (!ModConfig.hudEnabled && !ModConfig.arrayListEnabled && !BlinkState.active && !AirFreezeState.active && !BedrockBreaker.isActive() && !AutoXP.isActiveNow() && !UtilityModules.isChorusHolding() && !RocketExtender.isExtending()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            return;
        }
        if (mc.gui != null && mc.gui.hud.isHidden()) {
            return;
        }

        resolveGraphicsMethods(graphics.getClass());
        if (textMethod == null) {
            return;
        }

        Font font = mc.font;
        List<String> lines = buildHudLines(player);
        if (!lines.isEmpty()) {
            int maxW = 0;
            for (String line : lines) {
                int w = font.width(line);
                if (w > maxW) maxW = w;
            }
            int x = 6;
            int y = 6;
            int pad = 3;
            int lineH = 10;
            int boxW = maxW + pad * 2 + 2;
            int boxH = lines.size() * lineH + pad * 2 - 1;

            try {
                if (fillMethod != null) {
                    fillMethod.invoke(graphics, x, y, x + boxW, y + boxH, 0x88000000);
                    fillMethod.invoke(graphics, x, y, x + 2, y + boxH, ModConfig.getGuiAccentArgb());
                }
                int ty = y + pad;
                for (String line : lines) {
                    drawLine(graphics, font, line, x + pad + 2, ty);
                    ty += lineH;
                }
                lastNativeRenderNs = System.nanoTime();
            } catch (Throwable ignored) {
            }
        }

        if (ModConfig.arrayListEnabled) {
            renderArrayList(graphics, mc, font);
        }
    }

    public static List<String> buildHudLines(LocalPlayer player) {
        List<String> lines = new ArrayList<>();
        if (AirFreezeState.active) {
            lines.add("§b§l[FREEZE] §fЗависание в воздухе");
        }
        if (BedrockBreaker.isActive()) {
            lines.add("§6§l[BEDROCK] §fЛомаем бедрок...");
        }
        if (AutoXP.isActiveNow()) {
            lines.add("§a§l[AUTO-XP] §fПочинка брони...");
        }
        if (UtilityModules.isChorusHolding()) {
            lines.add("§d§l[CHORUS] §fТелепорт удержан (Shift)");
        }
        if (RocketExtender.isExtending()) {
            lines.add(String.format(Locale.US, "§b§l[ROCKET] §fОсталось: %.1fс", RocketExtender.getRemainingSeconds()));
        }
        if (BlinkState.active) {
            double dist = player.position().distanceTo(BlinkState.startPos);
            lines.add(String.format(
                    Locale.US,
                    "§e§l[BLINK] §fПак: %d §7| §f%.1fм",
                    BlinkState.QUEUE.size(), dist
            ));
        }
        if (!ModConfig.hudEnabled) {
            return lines;
        }
        lines.add("§bVVVariousTweaks §7(Вкл: §a" + ModConfig.countActiveFeatures() + "§7)");
        // 1. Скорость и угол
        if (ModConfig.hudSpeedEnabled) {
            double bps = player.getDeltaMovement().length() * 20.0;
            lines.add(String.format(
                    Locale.US,
                    "§7Скор: §f%.1f бл/с §7| Угол: §f%.0f°",
                    bps, player.getXRot()
            ));
        }

        // 2. Координаты + автопересчёт Обычный мир <-> Незер
        if (ModConfig.hudCoordsEnabled) {
            int bx = (int) Math.floor(player.getX());
            int by = (int) Math.floor(player.getY());
            int bz = (int) Math.floor(player.getZ());
            if (player.level().dimension() == Level.NETHER) {
                lines.add("§7XYZ: §c" + bx + ", " + by + ", " + bz
                        + " §7| Мир: §a" + (bx * 8) + ", " + (bz * 8));
            } else if (player.level().dimension() == Level.OVERWORLD) {
                lines.add("§7XYZ: §f" + bx + ", " + by + ", " + bz
                        + " §7| Незер: §c" + Math.floorDiv(bx, 8) + ", " + Math.floorDiv(bz, 8));
            } else {
                lines.add("§7XYZ: §d" + bx + ", " + by + ", " + bz);
            }
        }

        // 3. FPS, Пинг и TPS сервера
        if (ModConfig.hudFpsPingEnabled) {
            int fps = NameTagState.currentFps;
            String fpsCol = fps >= 60 ? "§a" : (fps >= 30 ? "§e" : "§c");
            float tps = TickManager.getTps();
            String tpsCol = tps >= 18.0F ? "§a" : (tps >= 14.0F ? "§e" : "§c");
            String tpsStr = String.format(Locale.US, " §7| TPS: %s%.1f", tpsCol, tps);
            int ping = getPlayerPing(player);
            if (ping >= 0) {
                String pingCol = ping < 80 ? "§a" : (ping < 180 ? "§e" : "§c");
                lines.add("§7FPS: " + fpsCol + fps + " §7| " + pingCol + ping + " мс" + tpsStr);
            } else {
                lines.add("§7FPS: " + fpsCol + fps + tpsStr);
            }
        }

        // 4. Прочность брони и элитр (с миганием при низкой прочности)
        if (ModConfig.hudArmorEnabled) {
            String armorLine = buildArmorLine(player);
            if (!armorLine.isEmpty()) {
                lines.add("§7Броня: " + armorLine);
            }
        }

        // 5. Таймеры активных зелий
        if (ModConfig.hudPotionsEnabled) {
            Collection<MobEffectInstance> effects = player.getActiveEffects();
            int shown = 0;
            for (MobEffectInstance inst : effects) {
                if (shown >= 6) {
                    break;
                }
                if (UtilityModules.isFullbrightSyntheticEffect() && inst.getEffect().equals(MobEffects.NIGHT_VISION)) {
                    continue;
                }
                String name = inst.getEffect().value().getDisplayName().getString();
                int amp = inst.getAmplifier();
                String lvl = amp > 0 ? " " + toRoman(amp + 1) : "";
                int dur = inst.getDuration();
                String timeStr;
                String timeCol;
                if (dur < 0) {
                    timeStr = "∞";
                    timeCol = "§b";
                } else {
                    int sec = dur / 20;
                    timeStr = String.format("%d:%02d", sec / 60, sec % 60);
                    timeCol = sec <= 10 ? "§c" : "§f";
                }
                lines.add("§d" + name + lvl + " " + timeCol + timeStr);
                shown++;
            }
        }

        return lines;
    }

    public static String buildCompactOverlayLine(LocalPlayer player) {
        StringBuilder sb = new StringBuilder("§bVVVariousTweaks");
        if (ModConfig.hudSpeedEnabled) {
            sb.append(String.format(Locale.US, " §7| §f%.1f бл/с", player.getDeltaMovement().length() * 20.0));
        }
        if (ModConfig.hudCoordsEnabled) {
            sb.append(" §7| §f")
                    .append((int) Math.floor(player.getX())).append(" ")
                    .append((int) Math.floor(player.getY())).append(" ")
                    .append((int) Math.floor(player.getZ()));
        }
        if (ModConfig.hudFpsPingEnabled) {
            sb.append(" §7| §a").append(NameTagState.currentFps).append(" FPS");
            int ping = getPlayerPing(player);
            if (ping >= 0) {
                sb.append(" §7").append(ping).append("ms");
            }
            sb.append(String.format(Locale.US, " §7TPS:§f%.1f", TickManager.getTps()));
        }
        if (ModConfig.hudArmorEnabled) {
            String armor = buildArmorLine(player);
            if (!armor.isEmpty()) {
                sb.append(" §7| ").append(armor);
            }
        }
        return sb.toString();
    }

    private static String buildArmorLine(LocalPlayer player) {
        EquipmentSlot[] slots = {
                EquipmentSlot.HEAD,
                EquipmentSlot.CHEST,
                EquipmentSlot.LEGS,
                EquipmentSlot.FEET
        };
        String[] labels = {"Шл", "Нг", "Шт", "Бт"};
        boolean blinkOn = ((player.tickCount / 5) % 2) == 0;

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < slots.length; i++) {
            ItemStack st = player.getItemBySlot(slots[i]);
            if (st.isEmpty() || !st.isDamageableItem()) {
                continue;
            }
            int max = st.getMaxDamage();
            int rem = Math.max(0, max - st.getDamageValue());
            float pct = max > 0 ? (float) rem / (float) max : 1.0F;

            String label = (slots[i] == EquipmentSlot.CHEST && st.has(DataComponents.GLIDER))
                    ? "Эл"
                    : labels[i];

            boolean critical = pct <= 0.15F || rem <= 25;
            String color;
            if (critical) {
                color = blinkOn ? "§c§l" : "§4";
            } else if (pct <= 0.45F) {
                color = "§e";
            } else {
                color = "§a";
            }

            if (sb.length() > 0) {
                sb.append(" ");
            }
            sb.append(color).append(label).append(":").append(rem);
            if (critical) {
                sb.append("!");
            }
        }
        return sb.toString();
    }

    private static int getPlayerPing(LocalPlayer player) {
        if (player.connection == null) {
            return -1;
        }
        PlayerInfo info = player.connection.getPlayerInfo(player.getUUID());
        return info != null ? info.getLatency() : -1;
    }

    private static void renderArrayList(Object graphics, Minecraft mc, Font font) {
        List<String> active = new ArrayList<>();
        for (BindManager.ModuleBind mb : BindManager.getAllModules()) {
            if (!mb.oneShot && !mb.blocked.getAsBoolean() && mb.state.getAsBoolean()) {
                String suffix = ModConfig.arrayListSuffixes ? getArrayListSuffix(mb.id) : null;
                active.add(suffix != null ? (mb.displayName + " §7[" + suffix + "]") : mb.displayName);
            }
        }
        if (active.isEmpty()) return;
        active.sort((a, b) -> Integer.compare(font.width(b), font.width(a)));

        int screenW = mc.getWindow().getGuiScaledWidth();
        int accent = ModConfig.getGuiAccentArgb();
        int y = 6;
        int lineH = 11;
        int maxShown = Math.min(active.size(), 24);
        try {
            for (int i = 0; i < maxShown; i++) {
                String name = active.get(i);
                int w = font.width(name);
                int x = screenW - w - 9;
                if (fillMethod != null) {
                    fillMethod.invoke(graphics, x - 3, y - 1, screenW - 4, y + lineH - 1, 0x99161520);
                    fillMethod.invoke(graphics, screenW - 4, y - 1, screenW - 2, y + lineH - 1, accent);
                }
                drawLine(graphics, font, name, x, y + 1);
                y += lineH;
            }
            lastNativeRenderNs = System.nanoTime();
        } catch (Throwable ignored) {
        }
    }

    private static String getArrayListSuffix(String id) {
        return switch (id) {
            case "killaura" -> (ModConfig.auraMaxTargets > 1 ? ("x" + ModConfig.auraMaxTargets + " ") : "") + String.format(Locale.US, "%.1f", ModConfig.auraRangeTenths / 10.0);
            case "crystalaura" -> String.format(Locale.US, "%.1f", ModConfig.crystalPlaceRangeTenths / 10.0);
            case "velocity" -> switch (ModConfig.clamp(ModConfig.velocityMode, 0, 4)) {
                case 0 -> ModConfig.velocityPercent + "%";
                case 1 -> "Grim 2.3.71";
                case 2 -> "GRIM_SKIP";
                case 3 -> "Mio Grim";
                default -> "JumpReset";
            };
            case "noslow" -> switch (ModConfig.clamp(ModConfig.noSlowMode, 0, 4)) {
                case 0 -> "Обычн.";
                case 1 -> "Grim 2.3.71";
                case 2 -> "DutyCycle";
                case 3 -> "Mio Grim";
                default -> "2b2t";
            };
            case "nofall" -> ModConfig.noFallMode == 1 ? "Grim" : "Пакет";
            case "speedmine" -> ModConfig.speedMineMode == 0 ? (ModConfig.speedMinePercent + "%") : "Долом";
            case "backtrack" -> ModConfig.backtrackDelayMs + "ms";
            case "zoom" -> String.format(Locale.US, "%.1fx", ModConfig.zoomFactorTenths / 10.0);
            case "rocketextender" -> RocketExtender.isExtending()
                    ? String.format(Locale.US, "%.1fс", RocketExtender.getRemainingSeconds())
                    : (ModConfig.rocketExtenderTimeoutSec + "с");
            case "spearkill" -> ModConfig.spearBoostMode ? "Boost" : (ModConfig.spearMaxRange + "м");
            case "fireworkspeed" -> ModConfig.maxFireworkSpeedBps <= 0 ? "MAX" : (ModConfig.maxFireworkSpeedBps + " бл/с");
            default -> null;
        };
    }

    private static String toRoman(int n) {
        return switch (n) {
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            default -> Integer.toString(n);
        };
    }

    private static void drawLine(Object graphics, Font font, String text, int x, int y) throws Exception {
        switch (textMode) {
            case 1 -> textMethod.invoke(graphics, font, text, x, y, 0xFFFFFFFF, true);
            case 2 -> textMethod.invoke(graphics, font, Component.literal(text), x, y, 0xFFFFFFFF, true);
            case 3 -> textMethod.invoke(graphics, font, text, x, y, 0xFFFFFFFF);
            case 4 -> textMethod.invoke(graphics, font, Component.literal(text), x, y, 0xFFFFFFFF);
            default -> {}
        }
    }

    private static void resolveGraphicsMethods(Class<?> cls) {
        if (gfxLookupDone) {
            return;
        }
        gfxLookupDone = true;

        // 1. Метод fill(int, int, int, int, int)
        for (Method m : cls.getMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (m.getName().equals("fill")
                    && p.length == 5
                    && p[0] == int.class && p[1] == int.class && p[2] == int.class
                    && p[3] == int.class && p[4] == int.class) {
                fillMethod = m;
                break;
            }
        }

        // 2. Метод отрисовки текста (text в 26.x или drawString в более ранних версиях)
        String[] preferredNames = {"text", "drawString"};
        for (String name : preferredNames) {
            if (matchTextMethod(cls, name, true)) return;
        }
        for (String name : preferredNames) {
            if (matchTextMethod(cls, name, false)) return;
        }
        // Резервный поиск по сигнатуре (исключая centered/wrapped)
        for (Method m : cls.getMethods()) {
            String low = m.getName().toLowerCase(Locale.ROOT);
            if (low.contains("center") || low.contains("wrap")) continue;
            if (checkTextSignature(m, true)) return;
        }
    }

    private static boolean matchTextMethod(Class<?> cls, String name, boolean withShadow) {
        for (Method m : cls.getMethods()) {
            if (m.getName().equals(name) && checkTextSignature(m, withShadow)) {
                return true;
            }
        }
        return false;
    }

    private static boolean checkTextSignature(Method m, boolean withShadow) {
        Class<?>[] p = m.getParameterTypes();
        if (withShadow && p.length == 6
                && p[0] == Font.class
                && p[2] == int.class && p[3] == int.class && p[4] == int.class
                && p[5] == boolean.class) {
            if (p[1] == String.class) {
                textMethod = m;
                textMode = 1;
                return true;
            }
            if (p[1] == Component.class) {
                textMethod = m;
                textMode = 2;
                return true;
            }
        }
        if (!withShadow && p.length == 5
                && p[0] == Font.class
                && p[2] == int.class && p[3] == int.class && p[4] == int.class) {
            if (p[1] == String.class) {
                textMethod = m;
                textMode = 3;
                return true;
            }
            if (p[1] == Component.class) {
                textMethod = m;
                textMode = 4;
                return true;
            }
        }
        return false;
    }
}
