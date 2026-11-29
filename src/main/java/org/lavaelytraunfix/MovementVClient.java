package org.lavaelytraunfix;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;

public class MovementVClient implements ClientModInitializer {
    public static KeyMapping OPEN_MENU_KEY;

    @Override
    public void onInitializeClient() {
        OPEN_MENU_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.movementv.open_menu",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                KeyMapping.Category.MOVEMENT
        ));
        HudRenderer.register();
    }
}
