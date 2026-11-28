package org.lavaelytraunfix;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;

public class MovementVClient implements ClientModInitializer {
    public static KeyMapping OPEN_MENU_KEY;

    @Override
    public void onInitializeClient() {
        OPEN_MENU_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.movementv.open_menu",
                GLFW.GLFW_KEY_UNKNOWN,
                KeyMapping.Category.MOVEMENT
        ));
    }
}
