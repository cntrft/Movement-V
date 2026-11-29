package org.lavaelytraunfix;

import net.minecraft.client.renderer.entity.state.EntityRenderState;

import java.util.IdentityHashMap;
import java.util.Map;

public final class NameTagState {
    public static final Map<EntityRenderState, Double> PLAYER_DISTANCES = new IdentityHashMap<>();
    public static double currentPlayerDistance = -1.0;

    // Счётчик кадров для однократной отрисовки трейсеров за кадр
    public static long renderFrameId = 0L;
    public static long lastTracerFrameId = -1L;

    private NameTagState() {}
}
