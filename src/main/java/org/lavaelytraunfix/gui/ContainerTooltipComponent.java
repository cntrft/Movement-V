package org.lavaelytraunfix.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import org.lavaelytraunfix.ModConfig;

/**
 * Визуальная сетка 9×3 для предпросмотра шалкеров, сундуков, раздатчиков и Эндер-сундука (Minecraft 26.3).
 */
public final class ContainerTooltipComponent implements ClientTooltipComponent, TooltipComponent {
    private static final int COLS = 9;
    private static final int ROWS = 3;
    private static final int SLOT_SIZE = 18;
    private static final int PAD = 6;
    private static final int WIDTH = COLS * SLOT_SIZE + PAD * 2;
    private static final int HEIGHT = ROWS * SLOT_SIZE + PAD * 2;

    private final ItemStack[] items;
    private final int borderColor;

    public ContainerTooltipComponent(ItemStack[] items, int borderColor) {
        this.items = items;
        this.borderColor = borderColor;
    }

    @Override
    public int getHeight(Font font) {
        return HEIGHT + 2;
    }

    @Override
    public int getWidth(Font font) {
        return WIDTH;
    }

    @Override
    public void extractImage(Font font, int x, int y, int width, int height, GuiGraphicsExtractor graphics) {
        int accent = this.borderColor != 0 ? this.borderColor : ModConfig.getGuiAccentArgb();
        graphics.fill(x, y, x + WIDTH, y + HEIGHT, 0xEC161520);
        // Рамка
        graphics.fill(x, y, x + WIDTH, y + 1, accent);
        graphics.fill(x, y + HEIGHT - 1, x + WIDTH, y + HEIGHT, accent);
        graphics.fill(x, y, x + 1, y + HEIGHT, accent);
        graphics.fill(x + WIDTH - 1, y, x + WIDTH, y + HEIGHT, accent);

        for (int idx = 0; idx < 27; idx++) {
            int col = idx % COLS;
            int row = idx / COLS;
            int sx = x + PAD + col * SLOT_SIZE;
            int sy = y + PAD + row * SLOT_SIZE;

            graphics.fill(sx, sy, sx + 16, sy + 16, 0x99232132);
            if (idx < items.length) {
                ItemStack stack = items[idx];
                if (stack != null && !stack.isEmpty()) {
                    graphics.item(stack, sx, sy);
                    graphics.itemDecorations(font, stack, sx, sy);
                }
            }
        }
    }
}
