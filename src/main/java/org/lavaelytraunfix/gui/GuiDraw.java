package org.lavaelytraunfix.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Locale;

/**
 * Безопасный рендерер для ClickGUI под Minecraft 26.3 (GuiGraphicsExtractor + InputConstants/SDL3).
 * Поддерживает отрисовку текста с тенью и без тени.
 */
public final class GuiDraw {
    private static boolean gfxInit = false;
    private static Method fillMethod = null;
    private static Method textMethod = null;
    private static int textMode = 0; // 1=(Font,String,i,i,i,b), 2=(Font,Comp,i,i,i,b), 3=(Font,String,i,i,i), 4=(Font,Comp,i,i,i)

    private static final boolean[] MOUSE_DOWN = new boolean[16];

    private GuiDraw() {}

    public static void onMouseButton(int button, boolean pressed) {
        if (button >= 0 && button < MOUSE_DOWN.length) {
            MOUSE_DOWN[button] = pressed;
        }
    }

    public static void resetMouseState() {
        Arrays.fill(MOUSE_DOWN, false);
    }

    public static void ensureGraphics(Object graphics) {
        if (gfxInit || graphics == null) return;
        gfxInit = true;
        Class<?> cls = graphics.getClass();

        for (Method m : cls.getMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (m.getName().equals("fill") && p.length == 5
                    && p[0] == int.class && p[1] == int.class && p[2] == int.class
                    && p[3] == int.class && p[4] == int.class) {
                fillMethod = m;
                break;
            }
        }

        for (String name : new String[]{"text", "drawString"}) {
            if (matchText(cls, name, true)) return;
        }
        for (String name : new String[]{"text", "drawString"}) {
            if (matchText(cls, name, false)) return;
        }
        for (Method m : cls.getMethods()) {
            String low = m.getName().toLowerCase(Locale.ROOT);
            if (low.contains("center") || low.contains("wrap")) continue;
            if (checkTextSig(m, true)) return;
        }
    }

    private static boolean matchText(Class<?> cls, String name, boolean shadow) {
        for (Method m : cls.getMethods()) {
            if (m.getName().equals(name) && checkTextSig(m, shadow)) return true;
        }
        return false;
    }

    private static boolean checkTextSig(Method m, boolean shadow) {
        Class<?>[] p = m.getParameterTypes();
        if (shadow && p.length == 6 && p[0] == Font.class
                && p[2] == int.class && p[3] == int.class && p[4] == int.class && p[5] == boolean.class) {
            if (p[1] == String.class) { textMethod = m; textMode = 1; return true; }
            if (p[1] == Component.class) { textMethod = m; textMode = 2; return true; }
        }
        if (!shadow && p.length == 5 && p[0] == Font.class
                && p[2] == int.class && p[3] == int.class && p[4] == int.class) {
            if (p[1] == String.class) { textMethod = m; textMode = 3; return true; }
            if (p[1] == Component.class) { textMethod = m; textMode = 4; return true; }
        }
        return false;
    }

    public static void fill(Object g, int x1, int y1, int x2, int y2, int argb) {
        if (g == null || x2 <= x1 || y2 <= y1) return;
        if (g instanceof GuiGraphicsExtractor gfx) {
            gfx.fill(x1, y1, x2, y2, argb);
            return;
        }
        if (fillMethod == null) return;
        try {
            fillMethod.invoke(g, x1, y1, x2, y2, argb);
        } catch (Throwable ignored) {
        }
    }

    public static void border(Object g, int x1, int y1, int x2, int y2, int argb) {
        fill(g, x1, y1, x2, y1 + 1, argb);
        fill(g, x1, y2 - 1, x2, y2, argb);
        fill(g, x1, y1 + 1, x1 + 1, y2 - 1, argb);
        fill(g, x2 - 1, y1 + 1, x2, y2 - 1, argb);
    }

    public static void text(Object g, Font font, String str, int x, int y, int argb) {
        text(g, font, str, x, y, argb, true);
    }

    public static void text(Object g, Font font, String str, int x, int y, int argb, boolean shadow) {
        if (g == null || font == null || textMethod == null || str == null) return;
        try {
            switch (textMode) {
                case 1 -> textMethod.invoke(g, font, str, x, y, argb, shadow);
                case 2 -> textMethod.invoke(g, font, Component.literal(str), x, y, argb, shadow);
                case 3 -> textMethod.invoke(g, font, str, x, y, argb);
                case 4 -> textMethod.invoke(g, font, Component.literal(str), x, y, argb);
                default -> {}
            }
        } catch (Throwable ignored) {
        }
    }

    public static void textCentered(Object g, Font font, String str, int centerX, int y, int argb) {
        textCentered(g, font, str, centerX, y, argb, true);
    }

    public static void textCentered(Object g, Font font, String str, int centerX, int y, int argb, boolean shadow) {
        if (font == null || str == null) return;
        int w = font.width(str);
        text(g, font, str, centerX - w / 2, y, argb, shadow);
    }

    public static String trimToWidth(Font font, String text, int maxW) {
        if (font == null || text == null || maxW <= 6) return "";
        if (font.width(text) <= maxW) return text;
        String dots = "..";
        int limit = maxW - font.width(dots);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (font.width(sb.toString() + c) > limit) break;
            sb.append(c);
        }
        return sb + dots;
    }

    public static boolean isMouseDown(int button) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.mouseHandler != null) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT) return mc.mouseHandler.isLeftPressed();
            if (button == InputConstants.MOUSE_BUTTON_RIGHT) return mc.mouseHandler.isRightPressed();
            if (button == InputConstants.MOUSE_BUTTON_MIDDLE) return mc.mouseHandler.isMiddlePressed();
        }
        return (button >= 0 && button < MOUSE_DOWN.length) && MOUSE_DOWN[button];
    }

    public static boolean isKeyDown(int keyCode) {
        if (keyCode <= 0 || keyCode == InputConstants.UNKNOWN.getValue()) {
            return false;
        }
        try {
            return InputConstants.isKeyDown(keyCode);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static int withAlpha(int argb, int alpha) {
        return ((alpha & 0xFF) << 24) | (argb & 0x00FFFFFF);
    }

    public static int darken(int argb, float factor) {
        int a = (argb >>> 24) & 0xFF;
        int r = (int) (((argb >>> 16) & 0xFF) * factor);
        int g = (int) (((argb >>> 8) & 0xFF) * factor);
        int b = (int) ((argb & 0xFF) * factor);
        return (a << 24) | (clamp255(r) << 16) | (clamp255(g) << 8) | clamp255(b);
    }

    private static int clamp255(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
