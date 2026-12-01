package org.lavaelytraunfix;

import net.minecraft.ChatFormatting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Bees;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.SuspiciousStewEffects;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.saveddata.maps.MapId;
import org.lavaelytraunfix.gui.ContainerTooltipComponent;

import java.util.List;
import java.util.Optional;

/**
 * BetterTooltips (в стиле Meteor 26.3):
 * - Визуальный предпросмотр сетки 9×3 для шалкеров, сундуков/бочек/раздатчиков (DataComponents.CONTAINER)
 *   и кэшированного Эндер-сундука.
 * - Расширенные подсказки в тултипе для книг (автор/текст), ульев (пчёлы/мёд),
 *   подозрительного рагу (эффекты), еды (сытость/насыщение), карт (Map ID) и точной прочности.
 */
public final class BetterTooltips {
    private static final ItemStack[] ENDER_CHEST_CACHE = new ItemStack[27];
    private static boolean hasEnderChestCache = false;

    static {
        for (int i = 0; i < 27; i++) {
            ENDER_CHEST_CACHE[i] = ItemStack.EMPTY;
        }
    }

    private BetterTooltips() {}

    public static void reset() {
        hasEnderChestCache = false;
        for (int i = 0; i < 27; i++) {
            ENDER_CHEST_CACHE[i] = ItemStack.EMPTY;
        }
    }

    /**
     * Обновляет кэш Эндер-сундука, когда игрок открывает его на сервере.
     */
    public static void tick(LocalPlayer player) {
        if (!ModConfig.betterTooltipsEnabled || player == null || !player.isAlive()) {
            return;
        }
        if (player.containerMenu instanceof ChestMenu chestMenu && chestMenu.getRowCount() == 3) {
            // Если это обычный 27-слотовый сундук и открыт с заголовком Ender Chest (или последний открытый 3-рядный)
            Container inv = chestMenu.getContainer();
            if (inv != null && inv.getContainerSize() == 27) {
                var screen = net.minecraft.client.Minecraft.getInstance().gui.screen();
                if (screen != null) {
                    String title = screen.getTitle().getString().toLowerCase();
                    if (title.contains("ender") || title.contains("эндер")) {
                        for (int i = 0; i < 27; i++) {
                            ENDER_CHEST_CACHE[i] = inv.getItem(i).copy();
                        }
                        hasEnderChestCache = true;
                    }
                }
            }
        }
    }

    /**
     * Вызывается из ItemMixin.getTooltipImage — возвращает визуальную сетку 9×3 для контейнеров и Эндер-сундука.
     */
    public static Optional<TooltipComponent> getCustomTooltipImage(ItemStack stack) {
        if (!ModConfig.betterTooltipsEnabled || stack == null || stack.isEmpty()) {
            return Optional.empty();
        }

        // 1. Эндер-сундук (кэшированное содержимое)
        if (ModConfig.tooltipsEnderChest && stack.is(Items.ENDER_CHEST) && hasEnderChestCache) {
            return Optional.of(new ContainerTooltipComponent(ENDER_CHEST_CACHE, 0xFFAA55FF));
        }

        // 2. Шалкеры и любые контейнеры с DataComponents.CONTAINER (сундуки, бочки, раздатчики, воронки)
        if (ModConfig.tooltipsContainers) {
            ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
            if (contents != null) {
                ItemStack[] items = new ItemStack[27];
                for (int i = 0; i < 27; i++) items[i] = ItemStack.EMPTY;
                boolean any = false;
                int idx = 0;
                for (ItemStackTemplate tmpl : contents.nonEmptyItems()) {
                    if (idx >= 27) break;
                    items[idx++] = tmpl.create();
                    any = true;
                }
                if (any) {
                    int border = resolveContainerBorderColor(stack);
                    return Optional.of(new ContainerTooltipComponent(items, border));
                }
            }
        }

        return Optional.empty();
    }

    /**
     * Вызывается из ItemStackMixin.getTooltipLines — добавляет полезную инфу (еда, рагу, книги, пчёлы, карты, прочность).
     */
    public static void appendExtraTooltipLines(ItemStack stack, List<Component> lines) {
        if (!ModConfig.betterTooltipsEnabled || !ModConfig.tooltipsExtraInfo || stack == null || stack.isEmpty() || lines == null) {
            return;
        }

        // 1. Прочность
        if (stack.isDamageableItem() && stack.getMaxDamage() > 0) {
            int max = stack.getMaxDamage();
            int rem = Math.max(0, max - stack.getDamageValue());
            int pct = (rem * 100) / max;
            ChatFormatting col = pct <= 15 ? ChatFormatting.RED : (pct <= 45 ? ChatFormatting.YELLOW : ChatFormatting.GREEN);
            lines.add(Component.literal("Прочность: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(rem + "/" + max + " (" + pct + "%)").withStyle(col)));
        }

        // 2. Еда (сытость и насыщение)
        FoodProperties food = stack.get(DataComponents.FOOD);
        if (food != null) {
            lines.add(Component.literal("Еда: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal("+" + food.nutrition() + " сыт., +" + String.format("%.1f", food.saturation()) + " нас.")
                            .withStyle(ChatFormatting.GOLD)));
        }

        // 3. Подозрительное рагу
        SuspiciousStewEffects stew = stack.get(DataComponents.SUSPICIOUS_STEW_EFFECTS);
        if (stew != null && !stew.effects().isEmpty()) {
            for (SuspiciousStewEffects.Entry e : stew.effects()) {
                String effName = e.effect().value().getDisplayName().getString();
                int sec = Math.max(1, e.duration() / 20);
                lines.add(Component.literal("Эффект: ").withStyle(ChatFormatting.GRAY)
                        .append(Component.literal(effName + " (" + sec + "с)").withStyle(ChatFormatting.LIGHT_PURPLE)));
            }
        }

        // 4. Книги (написанные и с пером)
        WrittenBookContent written = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if (written != null && !written.pages().isEmpty()) {
            String first = written.pages().get(0).raw().getString().replace("\n", " ").trim();
            if (!first.isEmpty()) {
                if (first.length() > 42) first = first.substring(0, 42) + "...";
                lines.add(Component.literal("Стр. 1: ").withStyle(ChatFormatting.GRAY)
                        .append(Component.literal(first).withStyle(ChatFormatting.WHITE)));
            }
        } else {
            WritableBookContent writable = stack.get(DataComponents.WRITABLE_BOOK_CONTENT);
            if (writable != null && !writable.pages().isEmpty()) {
                String first = writable.pages().get(0).raw().replace("\n", " ").trim();
                if (!first.isEmpty()) {
                    if (first.length() > 42) first = first.substring(0, 42) + "...";
                    lines.add(Component.literal("Заметка: ").withStyle(ChatFormatting.GRAY)
                            .append(Component.literal(first).withStyle(ChatFormatting.WHITE)));
                }
            }
        }

        // 5. Пчёлы в улье
        Bees bees = stack.get(DataComponents.BEES);
        if (bees != null && !bees.bees().isEmpty()) {
            lines.add(Component.literal("Пчёл внутри: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(Integer.toString(bees.bees().size())).withStyle(ChatFormatting.YELLOW)));
        }

        // 6. Карта (ID)
        MapId mapId = stack.get(DataComponents.MAP_ID);
        if (mapId != null) {
            lines.add(Component.literal("Карта #" + mapId.id()).withStyle(ChatFormatting.AQUA));
        }
    }

    private static int resolveContainerBorderColor(ItemStack stack) {
        if (stack.getItem() instanceof BlockItem bi && bi.getBlock() instanceof ShulkerBoxBlock sb && sb.getColor() != null) {
            return 0xFF000000 | sb.getColor().getTextColor();
        }
        return ModConfig.getGuiAccentArgb();
    }
}
