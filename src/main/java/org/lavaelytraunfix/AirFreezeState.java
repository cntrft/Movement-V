package org.lavaelytraunfix;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

public final class AirFreezeState {
    public static boolean active = false;
    public static Vec3 freezePos = Vec3.ZERO;

    private AirFreezeState() {}

    public static void toggle(LocalPlayer player) {
        if (player == null) {
            return;
        }
        if (active) {
            disable();
            ChatCommands.sendChat("§b[VVVariousTweaks] §fЗависание в воздухе: §7ВЫКЛ");
        } else {
            if (ModConfig.antiMovedWronglyEnabled) {
                ChatCommands.sendChat("§b[VVVariousTweaks] §cЗависание заблокировано режимом «Без moved wrongly».");
                return;
            }
            enable(player);
            ChatCommands.sendChat("§b[VVVariousTweaks] §fЗависание в воздухе: §aВКЛ");
        }
    }

    public static void enable(LocalPlayer player) {
        if (player == null || ModConfig.antiMovedWronglyEnabled) {
            return;
        }
        freezePos = player.position();
        active = true;
        ModConfig.airFreezeEnabled = true;
    }

    public static void disable() {
        active = false;
        ModConfig.airFreezeEnabled = false;
    }
}
