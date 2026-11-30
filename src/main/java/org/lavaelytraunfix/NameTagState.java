package org.lavaelytraunfix;

import net.minecraft.client.renderer.entity.state.EntityRenderState;

import java.util.IdentityHashMap;
import java.util.Map;

public final class NameTagState {
    public static final class PlayerTagInfo {
        public final double distance;
        public final float health;
        public final float maxHealth;
        public final float absorption;
        public final boolean isFriend;
        public final int totemPops;

        public PlayerTagInfo(double distance, float health, float maxHealth, float absorption, boolean isFriend, int totemPops) {
            this.distance = distance;
            this.health = health;
            this.maxHealth = maxHealth;
            this.absorption = absorption;
            this.isFriend = isFriend;
            this.totemPops = totemPops;
        }
    }

    public static final Map<EntityRenderState, PlayerTagInfo> PLAYER_TAGS = new IdentityHashMap<>();
    public static PlayerTagInfo currentPlayerTag = null;

    public static long renderFrameId = 0L;
    public static long lastTracerFrameId = -1L;

    private static int frameCounter = 0;
    private static long fpsWindowStartNs = 0L;
    public static int currentFps = 0;

    private NameTagState() {}

    public static void onRenderFrame() {
        renderFrameId++;
        long now = System.nanoTime();
        if (fpsWindowStartNs == 0L) {
            fpsWindowStartNs = now;
        }
        frameCounter++;
        long elapsed = now - fpsWindowStartNs;
        if (elapsed >= 500_000_000L) {
            currentFps = (int) Math.round(frameCounter * 1_000_000_000.0 / elapsed);
            frameCounter = 0;
            fpsWindowStartNs = now;
        }
    }
}
