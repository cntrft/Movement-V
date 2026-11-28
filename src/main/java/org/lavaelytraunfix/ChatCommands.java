package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

public final class ChatCommands {
    private ChatCommands() {}

    /**
     * Возвращает true, если сообщение было клиентской командой Movement V (не отправляется на сервер).
     */
    public static boolean handle(String rawMessage) {
        if (rawMessage == null || !rawMessage.startsWith(".")) {
            return false;
        }

        String trimmed = rawMessage.trim();
        String[] parts = trimmed.split("\\s+");
        String cmd = parts[0].toLowerCase(Locale.ROOT);

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return false;
        }

        switch (cmd) {
            case ".mv" -> {
                LavaSpoofState.openConfigNextTick = true;
                return true;
            }

            case ".off" -> {
                ModConfig.disableAll();
                ModConfig.save();
                feedback("Все функции выключены.");
                return true;
            }

            case ".help" -> {
                feedback("Команды Movement V:");
                feedback("§e.mv §7— открыть меню настроек");
                feedback("§e.vclip <число | up | down> §7— телепорт по вертикали сквозь блоки");
                feedback("§e.hclip <число> §7— рывок вперёд по взгляду (до 18 бл.)");
                feedback("§e.speed <5-100 | max> §7— скорость фейерверков");
                feedback("§e.pitch <-45..45> §7— включить фиксацию угла полёта");
                feedback("§e.off §7— выключить все функции");
                return true;
            }

            case ".speed" -> {
                if (parts.length < 2) {
                    feedback("Использование: .speed <5-100 | max>");
                    return true;
                }
                String arg = parts[1].toLowerCase(Locale.ROOT);
                if (arg.equals("max") || arg.equals("0") || arg.equals("unlimited")) {
                    ModConfig.maxFireworkSpeedBps = 0;
                    ModConfig.uncapFireworkSpeed = true;
                    ModConfig.save();
                    feedback("Скорость ракет: Без лимита (ВКЛ).");
                    return true;
                }
                try {
                    int val = Integer.parseInt(arg);
                    ModConfig.maxFireworkSpeedBps = ModConfig.clamp(val, ModConfig.MIN_FIREWORK_BPS, ModConfig.MAX_FIREWORK_BPS);
                    ModConfig.uncapFireworkSpeed = true;
                    ModConfig.save();
                    feedback("Скорость ракет: " + ModConfig.maxFireworkSpeedBps + " бл/с (ВКЛ).");
                } catch (NumberFormatException e) {
                    feedback("Укажите число от 5 до 100 или max.");
                }
                return true;
            }

            case ".pitch" -> {
                if (parts.length < 2) {
                    ModConfig.pitchLockEnabled = !ModConfig.pitchLockEnabled;
                    ModConfig.save();
                    feedback("Фиксация угла: " + (ModConfig.pitchLockEnabled ? "ВКЛ (" + ModConfig.pitchLockAngle + "°)" : "ВЫКЛ"));
                    return true;
                }
                try {
                    int angle = Integer.parseInt(parts[1]);
                    ModConfig.pitchLockAngle = ModConfig.clamp(angle, -45, 45);
                    ModConfig.pitchLockEnabled = true;
                    ModConfig.save();
                    feedback("Угол полёта зафиксирован на " + ModConfig.pitchLockAngle + "°.");
                } catch (NumberFormatException e) {
                    feedback("Укажите угол от -45 до 45.");
                }
                return true;
            }

            case ".vclip" -> {
                if (parts.length < 2) {
                    feedback("Использование: .vclip <число | up | down>");
                    return true;
                }
                String arg = parts[1].toLowerCase(Locale.ROOT);
                Vec3 start = player.position();
                Vec3 target;
                if (arg.equals("up") || arg.equals("down")) {
                    target = LavaSpoofState.findVerticalClipTarget(player, arg.equals("up"));
                    if (target == null) {
                        feedback("Свободное место " + (arg.equals("up") ? "сверху" : "снизу") + " не найдено.");
                        return true;
                    }
                } else {
                    try {
                        double dy = Double.parseDouble(arg);
                        dy = Math.max(-90.0, Math.min(90.0, dy));
                        target = new Vec3(start.x, start.y + dy, start.z);
                    } catch (NumberFormatException e) {
                        feedback("Укажите число, up или down.");
                        return true;
                    }
                }

                List<Vec3> steps = LavaSpoofState.buildLinearClipPath(start, target, 18.0);
                LavaSpoofState.startDirectClip(player.level(), start, steps);
                feedback(String.format("VClip -> Y=%.1f (%d шаг.)", target.y, steps.size()));
                return true;
            }

            case ".hclip", ".dash" -> {
                if (parts.length < 2) {
                    feedback("Использование: .hclip <число до 18>");
                    return true;
                }
                try {
                    double dist = Double.parseDouble(parts[1]);
                    dist = Math.max(-18.0, Math.min(18.0, dist));
                    double rad = Math.toRadians(player.getYRot());
                    Vec3 start = player.position();
                    Vec3 target = new Vec3(
                            start.x - Math.sin(rad) * dist,
                            start.y,
                            start.z + Math.cos(rad) * dist
                    );
                    List<Vec3> steps = LavaSpoofState.buildLinearClipPath(start, target, 16.0);
                    LavaSpoofState.startDirectClip(player.level(), start, steps);
                    feedback(String.format("HClip на %.1f бл.", dist));
                } catch (NumberFormatException e) {
                    feedback("Укажите число блоков (например, .hclip 5).");
                }
                return true;
            }

            default -> {
                return false;
            }
        }
    }

    private static void feedback(String message) {
        Minecraft.getInstance().gui.getChat().addMessage(Component.literal("§b[Movement V] §f" + message));
    }
}
