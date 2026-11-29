package org.lavaelytraunfix.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.NameTagState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SubmitNodeCollection.class)
public abstract class NameTagFeatureRendererMixin {

    @Shadow
    public abstract void submitText(
            PoseStack poseStack,
            float x,
            float y,
            FormattedCharSequence text,
            boolean dropShadow,
            Font.DisplayMode displayMode,
            int lightCoords,
            int color,
            int backgroundColor,
            int outlineColor
    );

    @Inject(method = "submitNameTag", at = @At("HEAD"), cancellable = true)
    private void renderCustomPlayerNameTag(
            PoseStack poseStack,
            Vec3 nameTagAttachment,
            int offset,
            Component name,
            boolean seeThrough,
            int lightCoords,
            CameraRenderState camera,
            CallbackInfo ci
    ) {
        if (!ModConfig.playerNamesEnabled || nameTagAttachment == null || name == null) {
            return;
        }
        double realDist = NameTagState.currentPlayerDistance;
        if (realDist < 0.0) {
            return;
        }

        // Автоувеличение по дистанции (сохраняет читаемый размер на 40–100+ блоках) + ползунок настроек
        double distScale = realDist > 8.0 ? Math.min(12.0, realDist / 8.0) : 1.0;
        double userMult = ModConfig.playerNameScalePercent / 100.0;
        double combined = Math.max(0.5, Math.min(18.0, distScale * userMult));
        float textScale = (float) (0.025 * combined);
        double extraLift = Math.max(0.0, (combined - 1.0) * 0.25);

        poseStack.pushPose();
        poseStack.translate(nameTagAttachment.x, nameTagAttachment.y + 0.5 + extraLift, nameTagAttachment.z);
        poseStack.last().pose().rotate(camera.orientation);
        poseStack.scale(textScale, -textScale, textScale);

        Font font = Minecraft.getInstance().font;
        float x = -font.width(name) / 2.0F;
        float y = (float) offset;
        int fullBright = 0x00F000F0;
        int bgColor = 0x88000000;

        this.submitText(
                poseStack,
                x,
                y,
                name.getVisualOrderText(),
                false,
                Font.DisplayMode.SEE_THROUGH,
                fullBright,
                0xFFFFFFFF,
                bgColor,
                0
        );

        poseStack.popPose();
        ci.cancel();
    }
}
