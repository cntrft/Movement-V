package org.lavaelytraunfix;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class FriendManager {
    private static final Path FRIENDS_PATH =
            FabricLoader.getInstance().getConfigDir().resolve("vvvarioustweaks-friends.txt");

    private static final Set<String> FRIENDS = new LinkedHashSet<>();

    static {
        load();
    }

    private FriendManager() {}

    public static boolean isFriend(String name) {
        return name != null && FRIENDS.contains(name.toLowerCase(Locale.ROOT));
    }

    public static boolean add(String name) {
        if (name == null || name.isBlank()) return false;
        boolean added = FRIENDS.add(name.trim().toLowerCase(Locale.ROOT));
        if (added) save();
        return added;
    }

    public static boolean remove(String name) {
        if (name == null || name.isBlank()) return false;
        boolean removed = FRIENDS.remove(name.trim().toLowerCase(Locale.ROOT));
        if (removed) save();
        return removed;
    }

    public static void clear() {
        FRIENDS.clear();
        save();
    }

    public static List<String> list() {
        return Collections.unmodifiableList(new ArrayList<>(FRIENDS));
    }

    public static void load() {
        FRIENDS.clear();
        if (!Files.exists(FRIENDS_PATH)) return;
        try {
            for (String line : Files.readAllLines(FRIENDS_PATH, StandardCharsets.UTF_8)) {
                String clean = line.trim().toLowerCase(Locale.ROOT);
                if (!clean.isEmpty()) {
                    FRIENDS.add(clean);
                }
            }
        } catch (IOException ignored) {
        }
    }

    public static void save() {
        try {
            Files.createDirectories(FRIENDS_PATH.getParent());
            Files.write(FRIENDS_PATH, FRIENDS, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }
}
