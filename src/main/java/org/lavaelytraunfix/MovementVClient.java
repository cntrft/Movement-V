package org.lavaelytraunfix;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;

public class MovementVClient implements ClientModInitializer {
    public static KeyMapping OPEN_MENU_KEY;
    public static KeyMapping BLINK_KEY;
    public static KeyMapping PEARL_PHASE_KEY;
    public static KeyMapping AIR_FREEZE_KEY;
    public static KeyMapping BEDROCK_BREAKER_KEY;
    public static KeyMapping KILLAURA_KEY;
    public static KeyMapping CRYSTALAURA_KEY;
    public static KeyMapping SURROUND_KEY;

    @Override
    public void onInitializeClient() {
        OPEN_MENU_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.movementv.open_menu",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                KeyMapping.Category.MOVEMENT
        ));
        BLINK_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.movementv.blink",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                KeyMapping.Category.MOVEMENT
        ));
        PEARL_PHASE_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.movementv.pearl_phase",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                KeyMapping.Category.MOVEMENT
        ));
        AIR_FREEZE_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.movementv.air_freeze",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                KeyMapping.Category.MOVEMENT
        ));
        BEDROCK_BREAKER_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.movementv.bedrock_breaker",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                KeyMapping.Category.MOVEMENT
        ));
        KILLAURA_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.movementv.killaura",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                KeyMapping.Category.MOVEMENT
        ));
        CRYSTALAURA_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.movementv.crystalaura",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                KeyMapping.Category.MOVEMENT
        ));
        SURROUND_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.movementv.surround",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                KeyMapping.Category.MOVEMENT
        ));
        HudRenderer.register();
    }
}
