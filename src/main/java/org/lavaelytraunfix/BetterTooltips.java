package org.lavaelytraunfix;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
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
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.SuspiciousStewEffects;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.saveddata.maps.MapId;
import org.lavaelytraunfix.gui.ContainerTooltipComponent;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * BetterTooltips 4.6.1 (в стиле Meteor 26.3):
 * - Точная сетка 9×3 с сохранением реальных слотов для шалкеров и контейнеров (DataComponents.CONTAINER).
 * - Визуальный предпросмотр мешков (DataComponents.BUNDLE_CONTENTS).
 * - Кэшированный Эндер-сундук (распознаётся как по заголовку, так и по ПКМ по блоку ENDER_CHEST).
 * - Расширенные подсказки: точная прочность %, сытость/насыщение еды, эффекты подозрительного рагу,
 *   1-я страница книг, число пчёл в улье и ID карт.
 */
public final class BetterTooltips {
    private static final ItemStack[] ENDER_CHEST_CACHE = new ItemStack[27];
    private static boolean hasEnderChestCache = false;
    private static long lastEnderChestClickMs = 0L;
    private static boolean copyIntoLookupDone = false;
    private static Method copyIntoMethod = null;

    static {
        for (int i = 0; i < 27; i++) {
            ENDER_CHEST_CACHE[i] = ItemStack.EMPTY;
        }
    }

    private BetterTooltips() {}

    public static void reset() {
        hasEnderChestCache = false;
        lastEnderChestClickMs = 0L;
        for (int i = 0; i < 27; i++) {
            ENDER_CHEST_CACHE[i] = ItemStack.EMPTY;
        }
    }

    /**
     * Вызывается из MultiPlayerGameModeMixin.useItemOn — фиксирует открытие Эндер-сундука
     * даже на серверах с кастомным названием меню.
     */
    public static void onBlockInteract(Level level, BlockPos pos) {
        if (!ModConfig.betterTooltipsEnabled || level == null || pos == null) {
            return;
        }
        if (level.getBlockState(pos).is(Blocks.ENDER_CHEST)) {
            lastEnderChestClickMs = System.currentTimeMillis();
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
            Container inv = chestMenu.getContainer();
            if (inv != null && inv.getContainerSize() == 27) {
                boolean recentlyClickedEchest = (System.currentTimeMillis() - lastEnderChestClickMs) <= 2500L;
                boolean titleMatches = false;
                var screen = Minecraft.getInstance().gui.screen();
                if (screen != null) {
                    String title = screen.getTitle().getString().toLowerCase(Locale.ROOT);
                    titleMatches = title.contains("ender") || title.contains("эндер");
                }
                if (recentlyClickedEchest || titleMatches) {
                    for (int i = 0; i < 27; i++) {
                        ENDER_CHEST_CACHE[i] = inv.getItem(i).copy();
                    }
                    hasEnderChestCache = true;
                }
            }
        }
    }

    /**
     * Вызывается из ItemMixin.getTooltipImage — возвращает визуальную сетку 9×3.
     */
    public static Optional<TooltipComponent> getCustomTooltipImage(ItemStack stack) {
        if (!ModConfig.betterTooltipsEnabled || stack == null || stack.isEmpty()) {
            return Optional.empty();
        }

        // 1. Эндер-сундук (кэшированное содержимое)
        if (ModConfig.tooltipsEnderChest && stack.is(Items.ENDER_CHEST) && hasEnderChestCache) {
            return Optional.of(new ContainerTooltipComponent(ENDER_CHEST_CACHE, 0xFFAA55FF));
        }

        // 2. Шалкеры и любые контейнеры с DataComponents.CONTAINER (с сохранением реальных слотов!)
        if (ModConfig.tooltipsContainers) {
            ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
            if (contents != null) {
                ItemStack[] items = extractContainerItemsPreservingSlots(contents);
                if (hasAnyNonEmpty(items)) {
                    int border = resolveContainerBorderColor(stack);
                    return Optional.of(new ContainerTooltipComponent(items, border));
                }
            }
        }

        // 3. Мешки (Bundle) с DataComponents.BUNDLE_CONTENTS
        if (ModConfig.tooltipsBundles) {
            BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
            if (bundle != null) {
                ItemStack[] items = new ItemStack[27];
                for (int i = 0; i < 27; i++) items[i] = ItemStack.EMPTY;
                int idx = 0;
                boolean any = false;
                for (Object elem : bundle.items()) {
                    if (idx >= 27) break;
                    ItemStack s = toItemStack(elem);
                    if (!s.isEmpty()) {
                        items[idx++] = s;
                        any = true;
                    }
                }
                if (any) {
                    return Optional.of(new ContainerTooltipComponent(items, 0xFFD9A066));
                }
            }
        }

        return Optional.empty();
    }

    private static ItemStack[] extractContainerItemsPreservingSlots(ItemContainerContents contents) {
        ItemStack[] items = new ItemStack[27];
        for (int i = 0; i < 27; i++) items[i] = ItemStack.EMPTY;

        // Пробуем нативный copyInto(NonNullList<ItemStack>) для точного сохранения позиций слотов
        if (!copyIntoLookupDone) {
            copyIntoLookupDone = true;
            try {
                copyIntoMethod = ItemContainerContents.class.getMethod("copyInto", NonNullList.class);
            } catch (Throwable ignored) {
            }
        }
        if (copyIntoMethod != null) {
            try {
                NonNullList<ItemStack> list = NonNullList.withSize(27, ItemStack.EMPTY);
                copyIntoMethod.invoke(contents, list);
                for (int i = 0; i < 27; i++) {
                    ItemStack st = list.get(i);
                    items[i] = st != null ? st : ItemStack.EMPTY;
                }
                return items;
            } catch (Throwable ignored) {
            }
        }

        // Безопасный fallback через nonEmptyItems() (26.3 ItemStackTemplate)
        int idx = 0;
        for (ItemStackTemplate tmpl : contents.nonEmptyItems()) {
            if (idx >= 27) break;
            items[idx++] = tmpl.create();
        }
        return items;
    }

    private static ItemStack toItemStack(Object elem) {
        if (elem instanceof ItemStack st) return st;
        if (elem instanceof ItemStackTemplate tmpl) return tmpl.create();
        return ItemStack.EMPTY;
    }

    private static boolean hasAnyNonEmpty(ItemStack[] items) {
        for (ItemStack s : items) {
            if (s != null && !s.isEmpty()) return true;
        }
        return false;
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
