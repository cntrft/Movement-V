package org.lavaelytraunfix.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.NameTagState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Locale;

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
        NameTagState.PlayerTagInfo info = NameTagState.currentPlayerTag;
        if (info == null) {
            return;
        }

        // Собираем расширенный ник (друг + ХП + дистанция)
        MutableComponent display = info.isFriend
                ? Component.literal("§b★ ").append(name.copy().withStyle(ChatFormatting.AQUA))
                : name.copy();

        if (ModConfig.playerNamesHealthEnabled) {
            float hp = Math.max(0.0F, info.health);
            float ratio = info.maxHealth > 0.0F ? hp / info.maxHealth : 1.0F;
            String hpCol = ratio > 0.65F ? "§a" : (ratio > 0.30F ? "§e" : "§c");
            StringBuilder hpText = new StringBuilder(" ")
                    .append(hpCol)
                    .append(formatHp(hp))
                    .append("❤");
            if (info.absorption >= 0.1F) {
                hpText.append(" §6+").append(formatHp(info.absorption));
            }
            display.append(Component.literal(hpText.toString()));
        }

        if (ModConfig.playerNamesDistEnabled) {
            display.append(Component.literal(" §7[§f" + Math.round(info.distance) + "м§7]"));
        }

        if (ModConfig.totemPopTrackerEnabled && ModConfig.playerNamesPopsEnabled && info.totemPops > 0) {
            display.append(Component.literal(" §6[-" + info.totemPops + "]"));
        }

        double distScale = info.distance > 8.0 ? Math.min(12.0, info.distance / 8.0) : 1.0;
        double userMult = ModConfig.playerNameScalePercent / 100.0;
        double combined = Math.max(0.5, Math.min(18.0, distScale * userMult));
        float textScale = (float) (0.025 * combined);
        double extraLift = Math.max(0.0, (combined - 1.0) * 0.25);

        poseStack.pushPose();
        poseStack.translate(nameTagAttachment.x, nameTagAttachment.y + 0.5 + extraLift, nameTagAttachment.z);
        poseStack.last().pose().rotate(camera.orientation);
        poseStack.scale(textScale, -textScale, textScale);

        Font font = Minecraft.getInstance().font;
        float x = -font.width(display) / 2.0F;
        float y = (float) offset;
        int fullBright = 0x00F000F0;
        int bgColor = info.isFriend ? 0x99002838 : 0x88000000;

        this.submitText(
                poseStack,
                x,
                y,
                display.getVisualOrderText(),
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

    @Unique
    private static String formatHp(float val) {
        if (Math.abs(val - Math.round(val)) < 0.05F) {
            return Integer.toString(Math.round(val));
        }
        return String.format(Locale.US, "%.1f", val);
    }
}
