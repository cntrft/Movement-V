package org.lavaelytraunfix;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class ModConfig {
    private static final Path CONFIG_PATH =
            FabricLoader.getInstance().getConfigDir().resolve("movement-v.properties");

    public static final int MIN_FIREWORK_BPS = 5;
    public static final int MAX_FIREWORK_BPS = 100;

    public static boolean lavaSpoofEnabled = true;
    public static boolean surfaceTakeoffEnabled = true;
    public static int holdTicks = 3;

    public static boolean uncapFireworkSpeed = true;
    public static int maxFireworkSpeedBps = 50;

    public static boolean noJumpDelayEnabled = true;
    public static boolean alwaysSprintEnabled = true;
    public static boolean noHungerEnabled = true;
    public static boolean noCollisionEnabled = true;

    static {
        load();
    }

    private ModConfig() {}

    public static void cycleHoldTicks() {
        holdTicks = switch (holdTicks) {
            case 2 -> 3;
            case 3 -> 4;
            case 4 -> 5;
            default -> 2;
        };
    }

    public static void load() {
        if (!Files.exists(CONFIG_PATH)) {
            return;
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(CONFIG_PATH)) {
            props.load(in);
            lavaSpoofEnabled = Boolean.parseBoolean(props.getProperty("lavaSpoofEnabled", "true"));
            surfaceTakeoffEnabled = Boolean.parseBoolean(props.getProperty("surfaceTakeoffEnabled", "true"));
            holdTicks = clampHoldTicks(Integer.parseInt(props.getProperty("holdTicks", "3")));
            uncapFireworkSpeed = Boolean.parseBoolean(props.getProperty("uncapFireworkSpeed", "true"));
            maxFireworkSpeedBps = clampFireworkSpeed(Integer.parseInt(props.getProperty("maxFireworkSpeedBps", "50")));
            noJumpDelayEnabled = Boolean.parseBoolean(props.getProperty("noJumpDelayEnabled", "true"));
            alwaysSprintEnabled = Boolean.parseBoolean(props.getProperty("alwaysSprintEnabled", "true"));
            noHungerEnabled = Boolean.parseBoolean(props.getProperty("noHungerEnabled", "true"));
            noCollisionEnabled = Boolean.parseBoolean(props.getProperty("noCollisionEnabled", "true"));
        } catch (IOException | NumberFormatException ignored) {
        }
    }

    public static void save() {
        Properties props = new Properties();
        props.setProperty("lavaSpoofEnabled", Boolean.toString(lavaSpoofEnabled));
        props.setProperty("surfaceTakeoffEnabled", Boolean.toString(surfaceTakeoffEnabled));
        props.setProperty("holdTicks", Integer.toString(holdTicks));
        props.setProperty("uncapFireworkSpeed", Boolean.toString(uncapFireworkSpeed));
        props.setProperty("maxFireworkSpeedBps", Integer.toString(maxFireworkSpeedBps));
        props.setProperty("noJumpDelayEnabled", Boolean.toString(noJumpDelayEnabled));
        props.setProperty("alwaysSprintEnabled", Boolean.toString(alwaysSprintEnabled));
        props.setProperty("noHungerEnabled", Boolean.toString(noHungerEnabled));
        props.setProperty("noCollisionEnabled", Boolean.toString(noCollisionEnabled));
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            try (OutputStream out = Files.newOutputStream(CONFIG_PATH)) {
                props.store(out, "Movement V Config");
            }
        } catch (IOException ignored) {
        }
    }

    private static int clampHoldTicks(int value) {
        return Math.max(2, Math.min(5, value));
    }

    private static int clampFireworkSpeed(int value) {
        if (value <= 0) {
            return 0;
        }
        return Math.max(MIN_FIREWORK_BPS, Math.min(MAX_FIREWORK_BPS, value));
    }
}
