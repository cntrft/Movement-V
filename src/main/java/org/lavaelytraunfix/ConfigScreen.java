package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lavaelytraunfix.core.BindManager;
import org.lavaelytraunfix.core.PacketRateLimiter;
import org.lavaelytraunfix.core.ProfileManager;
import org.lavaelytraunfix.gui.GuiDraw;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * ClickGUI (Вариант 2 — стиль Meteor / BepHax, акцент по умолчанию: Пастельный розовый #F4A6C1):
 * - Перетаскиваемые и сворачиваемые колонки категорий (позиции сохраняются)
 * - ЛКМ по модулю — вкл/выкл; ПКМ (или иконка ⚙) — отдельное окно настроек по центру экрана
 * - Живой поиск сверху, панель режимов (Без MW / MoveFix / Профили / Цвет акцента)
 * - Нижняя строка описания и причины блокировки
 */
public class ConfigScreen extends Screen {
    private static final int TOP_BAR_H = 26;
    private static final int BOTTOM_BAR_H = 22;
    private static final int COL_HEADER_H = 17;
    private static final int ROW_H = 15;
    private static final int COL_MIN_W = 86;
    private static final int COL_MAX_W = 114;

    private static final int BG_DIM = 0xB40E0D14;
    private static final int TOP_BAR_BG = 0xEE14131D;
    private static final int PANEL_BG = 0xEB181722;
    private static final int ROW_BG = 0xFF1E1D2B;
    private static final int ROW_HOVER = 0xFF2B2638;
    private static final int BORDER_DARK = 0xFF332D3F;
    private static final int TEXT_MAIN = 0xFFF2EDF5;
    private static final int TEXT_MUTED = 0xFF9F96AA;
    private static final int TEXT_BLOCKED = 0xFF675F70;

    private final Screen parent;
    private final List<CategoryCol> columns = new ArrayList<>();

    private EditBox searchBox;
    private EditBox profileNameBox;
    private String searchQuery = "";

    private ModuleEntry openedModule = null;
    private int settingsScroll = 0;
    private boolean profilesModalOpen = false;
    private int profilesScroll = 0;
    private boolean guiModalOpen = false;
    private boolean draggingGuiScaleSlider = false;
    private int pendingGuiScale = -1;
    private float renderScale = 1.0F;
    private boolean matrixPushed = false;
    private boolean listeningForBind = false;
    private SettingEntry draggingSlider = null;
    private int draggingColIdx = -1;
    private int dragOffX = 0;
    private int dragOffY = 0;

    private boolean prevLmb = false;
    private boolean prevRmb = false;
    private boolean lmbHeld = false;
    private boolean rmbHeld = false;
    private boolean pendingLmbClick = false;
    private boolean pendingRmbClick = false;
    private int pendingClickX = -1;
    private int pendingClickY = -1;
    private String hoveredDesc = null;
    private boolean hoveredBlocked = false;
    private int colW = 104;

    public ConfigScreen(Screen parent) {
        super(Component.literal("VVVariousTweaks ClickGUI"));
        this.parent = parent;
        buildCatalog();
    }

    private float getGuiScale() {
        return ModConfig.clamp(ModConfig.guiScalePercent, 50, 100) / 100.0F;
    }

    private int vWidth(float scale) {
        return Math.max(320, (int) Math.floor(this.width / scale));
    }

    private int vHeight(float scale) {
        return Math.max(180, (int) Math.floor(this.height / scale));
    }

    private int vWidth() {
        return vWidth(this.renderScale > 0.0F ? this.renderScale : getGuiScale());
    }

    private int vHeight() {
        return vHeight(this.renderScale > 0.0F ? this.renderScale : getGuiScale());
    }

    private void applyGuiScale(int newScalePercent) {
        int clamped = ModConfig.clamp(newScalePercent, 50, 100);
        if (clamped == ModConfig.guiScalePercent) {
            return;
        }
        ModConfig.guiScalePercent = clamped;
        this.renderScale = clamped / 100.0F;
        computeColumnWidth();
        resetDefaultLayout(true);
        syncEditBoxVisibility();
        ModConfig.save();
    }

    @Override
    protected void init() {
        this.clearWidgets();
        this.renderScale = getGuiScale();
        int vw = vWidth(this.renderScale);
        int searchW = Math.min(124, Math.max(66, vw / 6));
        this.searchBox = new EditBox(this.font, 8, 5, searchW, 16, Component.literal("Поиск"));
        this.searchBox.setValue(this.searchQuery);
        this.searchBox.setHint(Component.literal("Поиск модуля..."));
        this.searchBox.setResponder(s -> this.searchQuery = s == null ? "" : s.trim().toLowerCase(Locale.ROOT));
        this.searchBox.visible = (this.openedModule == null && !this.profilesModalOpen && !this.guiModalOpen);
        this.searchBox.active = this.searchBox.visible;
        this.addRenderableWidget(this.searchBox);

        int[] pBounds = computeProfileBoxBounds();
        this.profileNameBox = new EditBox(this.font, pBounds[0], pBounds[1], pBounds[2], 16, Component.literal("Имя профиля"));
        this.profileNameBox.setMaxLength(24);
        this.profileNameBox.setHint(Component.literal("Имя профиля..."));
        this.profileNameBox.visible = this.profilesModalOpen;
        this.profileNameBox.active = this.profilesModalOpen;
        this.addRenderableWidget(this.profileNameBox);

        this.lmbHeld = false;
        this.rmbHeld = false;
        this.pendingLmbClick = false;
        this.pendingRmbClick = false;
        this.pendingClickX = -1;
        this.pendingClickY = -1;
        this.draggingGuiScaleSlider = false;
        this.pendingGuiScale = -1;

        computeColumnWidth();
        if (!ModConfig.guiLayoutSaved || !isLayoutOnScreen()) {
            resetDefaultLayout(false);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (event == null) {
            return super.mouseClicked(null, doubled);
        }
        float s = getGuiScale();
        int btn = event.button();
        double cx = event.x() / s;
        double cy = event.y() / s;
        MouseButtonEvent scaledEvent = new MouseButtonEvent(cx, cy, event.buttonInfo());

        boolean clickedSearch = this.searchBox != null && this.searchBox.visible && this.searchBox.isMouseOver(cx, cy);
        boolean clickedProfileBox = this.profileNameBox != null && this.profileNameBox.visible && this.profileNameBox.isMouseOver(cx, cy);
        if (clickedSearch || clickedProfileBox) {
            return super.mouseClicked(scaledEvent, doubled);
        }

        if (this.searchBox != null) this.searchBox.setFocused(false);
        if (this.profileNameBox != null) this.profileNameBox.setFocused(false);
        this.setFocused(null);

        if (btn == InputConstants.MOUSE_BUTTON_LEFT) {
            this.lmbHeld = true;
            this.pendingLmbClick = true;
            this.pendingClickX = (int) Math.round(cx);
            this.pendingClickY = (int) Math.round(cy);
            return true;
        }
        if (btn == InputConstants.MOUSE_BUTTON_RIGHT) {
            this.rmbHeld = true;
            this.pendingRmbClick = true;
            this.pendingClickX = (int) Math.round(cx);
            this.pendingClickY = (int) Math.round(cy);
            return true;
        }
        return super.mouseClicked(scaledEvent, doubled);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event != null) {
            int btn = event.button();
            if (btn == InputConstants.MOUSE_BUTTON_LEFT) {
                this.lmbHeld = false;
            } else if (btn == InputConstants.MOUSE_BUTTON_RIGHT) {
                this.rmbHeld = false;
            }
            float s = getGuiScale();
            return super.mouseReleased(new MouseButtonEvent(event.x() / s, event.y() / s, event.buttonInfo()));
        }
        return super.mouseReleased(null);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (event != null) {
            float s = getGuiScale();
            return super.mouseDragged(new MouseButtonEvent(event.x() / s, event.y() / s, event.buttonInfo()), dx / s, dy / s);
        }
        return super.mouseDragged(null, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0.0) {
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }
        float s = getGuiScale();
        int dir = scrollY > 0.0 ? -1 : 1;
        if (this.openedModule != null) {
            this.settingsScroll = Math.max(0, this.settingsScroll + dir);
            return true;
        }
        if (this.profilesModalOpen) {
            this.profilesScroll = Math.max(0, this.profilesScroll + dir);
            return true;
        }
        if (this.guiModalOpen) {
            return true;
        }
        int colIdx = findTopHitColumn((int) Math.round(mouseX / s), (int) Math.round(mouseY / s));
        if (colIdx >= 0 && colIdx < columns.size()) {
            CategoryCol col = columns.get(colIdx);
            col.scroll = Math.max(0, col.scroll + dir);
            return true;
        }
        return super.mouseScrolled(mouseX / s, mouseY / s, scrollX, scrollY);
    }

    private int[] computeProfileBoxBounds() {
        int vw = vWidth();
        int vh = vHeight();
        int modalW = Math.min(310, vw - 24);
        int availH = Math.max(80, vh - TOP_BAR_H - BOTTOM_BAR_H - 12);
        int modalH = Math.min(230, availH);
        int mx0 = (vw - modalW) / 2;
        int my0 = TOP_BAR_H + 6 + (availH - modalH) / 2;
        return new int[]{mx0 + 8, my0 + 28, modalW - 92};
    }

    private void syncEditBoxVisibility() {
        int vw = vWidth();
        boolean showSearch = (this.openedModule == null && !this.profilesModalOpen && !this.guiModalOpen);
        if (this.searchBox != null) {
            int searchW = Math.min(124, Math.max(66, vw / 6));
            this.searchBox.setX(8);
            this.searchBox.setY(5);
            this.searchBox.setWidth(searchW);
            this.searchBox.visible = showSearch;
            this.searchBox.active = showSearch;
        }
        if (this.profileNameBox != null) {
            int[] b = computeProfileBoxBounds();
            this.profileNameBox.setX(b[0]);
            this.profileNameBox.setY(b[1]);
            this.profileNameBox.setWidth(b[2]);
            this.profileNameBox.visible = this.profilesModalOpen;
            this.profileNameBox.active = this.profilesModalOpen;
        }
    }

    @Override
    public void onClose() {
        if (this.pendingGuiScale != -1) {
            int commit = this.pendingGuiScale;
            this.pendingGuiScale = -1;
            this.draggingGuiScaleSlider = false;
            applyGuiScale(commit);
        }
        if (this.listeningForBind) {
            this.listeningForBind = false;
            BindManager.stopListening();
            return;
        }
        if (this.guiModalOpen) {
            this.guiModalOpen = false;
            this.draggingGuiScaleSlider = false;
            syncEditBoxVisibility();
            ModConfig.save();
            return;
        }
        if (this.profilesModalOpen) {
            this.profilesModalOpen = false;
            syncEditBoxVisibility();
            ModConfig.save();
            return;
        }
        if (this.openedModule != null) {
            this.openedModule = null;
            this.draggingSlider = null;
            syncEditBoxVisibility();
            ModConfig.save();
            return;
        }
        this.lmbHeld = false;
        this.rmbHeld = false;
        this.pendingLmbClick = false;
        this.pendingRmbClick = false;
        BindManager.stopListening();
        GuiDraw.resetMouseState();
        ModConfig.save();
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        }
    }

    private void computeColumnWidth() {
        int vw = vWidth();
        int usable = vw - 16;
        int gap = 4;
        int per = (usable - gap * (ModConfig.GUI_COL_COUNT - 1)) / ModConfig.GUI_COL_COUNT;
        this.colW = Math.max(COL_MIN_W, Math.min(COL_MAX_W, per));
    }

    private boolean isLayoutOnScreen() {
        int vw = vWidth();
        int vh = vHeight();
        for (int i = 0; i < columns.size(); i++) {
            int x = ModConfig.guiColX[i];
            int y = ModConfig.guiColY[i];
            if (x < -colW + 20 || x > vw - 20 || y < TOP_BAR_H || y > vh - BOTTOM_BAR_H - 12) {
                return false;
            }
        }
        return true;
    }

    private void resetDefaultLayout() {
        resetDefaultLayout(false);
    }

    private void resetDefaultLayout(boolean preserveCollapsed) {
        computeColumnWidth();
        int vw = vWidth();
        int gap = 4;
        int totalW = columns.size() * colW + (columns.size() - 1) * gap;
        int startX = Math.max(6, (vw - totalW) / 2);
        for (int i = 0; i < columns.size(); i++) {
            ModConfig.guiColX[i] = startX + i * (colW + gap);
            ModConfig.guiColY[i] = TOP_BAR_H + 6;
            if (!preserveCollapsed) {
                ModConfig.guiColCollapsed[i] = false;
            }
            columns.get(i).scroll = 0;
        }
        ModConfig.guiLayoutSaved = true;
    }

    // =========================================================================
    // Отрисовка базы (HEAD extractRenderState) и оверлея/модалки (TAIL)
    // =========================================================================

    public void renderClickGuiBase(GuiGraphicsExtractor g, int rawMx, int rawMy) {
        GuiDraw.ensureGraphics(g);

        boolean lmb = this.lmbHeld || GuiDraw.isMouseDown(InputConstants.MOUSE_BUTTON_LEFT);
        boolean rmb = this.rmbHeld || GuiDraw.isMouseDown(InputConstants.MOUSE_BUTTON_RIGHT);
        boolean hadPendingClick = this.pendingLmbClick || this.pendingRmbClick;
        boolean lmbClick = this.pendingLmbClick || (lmb && !prevLmb);
        boolean rmbClick = this.pendingRmbClick || (rmb && !prevRmb);

        // Если отпустили ползунок масштаба ClickGUI — применяем новый масштаб ДО пуша матрицы этого кадра
        if (!lmb && !lmbClick) {
            if (this.pendingGuiScale != -1) {
                int commit = this.pendingGuiScale;
                this.pendingGuiScale = -1;
                this.draggingGuiScaleSlider = false;
                applyGuiScale(commit);
            }
            if (draggingColIdx != -1) {
                ModConfig.guiLayoutSaved = true;
                ModConfig.save();
            }
            draggingColIdx = -1;
            draggingSlider = null;
            draggingGuiScaleSlider = false;
        }

        this.renderScale = getGuiScale();
        g.pose().pushMatrix();
        this.matrixPushed = true;
        if (this.renderScale != 1.0F) {
            g.pose().scale(this.renderScale, this.renderScale);
        }

        int vw = vWidth(this.renderScale);
        int vh = vHeight(this.renderScale);
        int mx = (int) Math.round(rawMx / this.renderScale);
        int my = (int) Math.round(rawMy / this.renderScale);
        if (hadPendingClick && this.pendingClickX >= 0 && this.pendingClickY >= 0) {
            mx = this.pendingClickX;
            my = this.pendingClickY;
        }
        this.pendingLmbClick = false;
        this.pendingRmbClick = false;
        this.pendingClickX = -1;
        this.pendingClickY = -1;

        computeColumnWidth();
        syncEditBoxVisibility();

        this.hoveredDesc = null;
        this.hoveredBlocked = false;

        int accent = ModConfig.getGuiAccentArgb();
        int accentTint = GuiDraw.withAlpha(accent, 0x3A);
        int accentHover = GuiDraw.withAlpha(accent, 0x55);

        // Тёмный полупрозрачный фон (с небольшим запасом +4 на округление при дробном масштабе)
        GuiDraw.fill(g, 0, 0, vw + 4, vh + 4, BG_DIM);

        boolean wasProfilesOpen = this.profilesModalOpen;
        boolean wasModuleOpen = (this.openedModule != null);
        boolean wasGuiModalOpen = this.guiModalOpen;
        boolean noModal = (!wasModuleOpen && !wasProfilesOpen && !wasGuiModalOpen);

        // Верхняя панель
        drawTopBar(g, mx, my, lmbClick && noModal, accent);

        // Если клик по верхней панели только что открыл модалку — не пропускаем его в колонки в этот же кадр
        boolean colsInteractive = noModal && !this.profilesModalOpen && !this.guiModalOpen;

        // Колонки категорий
        if (draggingColIdx != -1 && lmb && colsInteractive) {
            int nx = Math.max(2, Math.min(vw - colW - 2, mx - dragOffX));
            int ny = Math.max(TOP_BAR_H + 2, Math.min(vh - BOTTOM_BAR_H - COL_HEADER_H - 2, my - dragOffY));
            ModConfig.guiColX[draggingColIdx] = nx;
            ModConfig.guiColY[draggingColIdx] = ny;
        }

        int topHitColIdx = colsInteractive ? findTopHitColumn(mx, my) : -1;
        for (int i = 0; i < columns.size(); i++) {
            boolean isTopCol = (i == topHitColIdx);
            drawCategoryColumn(g, i, columns.get(i), mx, my,
                    isTopCol, isTopCol && lmbClick, isTopCol && rmbClick,
                    accent, accentTint, accentHover);
        }

        // Окно пользовательских профилей рисуем ДО ванильных виджетов, чтобы EditBox имени профиля был поверх него
        if (this.profilesModalOpen) {
            drawProfilesModal(g, mx, my, wasProfilesOpen && lmbClick, accent);
        }

        this.frameLmb = lmb;
        this.frameRmb = rmb;
        this.frameLmbClick = (wasModuleOpen || wasGuiModalOpen) && lmbClick;
        this.frameRmbClick = (wasModuleOpen || wasGuiModalOpen) && rmbClick;
        this.frameMx = mx;
        this.frameMy = my;
    }

    private boolean frameLmb = false;
    private boolean frameRmb = false;
    private boolean frameLmbClick = false;
    private boolean frameRmbClick = false;
    private int frameMx = 0;
    private int frameMy = 0;

    public void renderClickGuiOverlay(GuiGraphicsExtractor g, int rawMx, int rawMy) {
        try {
            GuiDraw.ensureGraphics(g);
            int accent = ModConfig.getGuiAccentArgb();
            int vw = vWidth(this.renderScale);
            int vh = vHeight(this.renderScale);
            int mx = (int) Math.round(rawMx / this.renderScale);
            int my = (int) Math.round(rawMy / this.renderScale);

            if (this.guiModalOpen) {
                int omx = (frameLmbClick || frameRmbClick) ? frameMx : mx;
                int omy = (frameLmbClick || frameRmbClick) ? frameMy : my;
                drawGuiSettingsModal(g, omx, omy, frameLmb, frameLmbClick, accent);
            } else if (this.openedModule != null) {
                int omx = (frameLmbClick || frameRmbClick) ? frameMx : mx;
                int omy = (frameLmbClick || frameRmbClick) ? frameMy : my;
                drawSettingsModal(g, this.openedModule, omx, omy, frameLmb, frameLmbClick, accent);
            }

            // Нижняя строка статуса / подсказок
            int by = vh - BOTTOM_BAR_H;
            GuiDraw.fill(g, 0, by, vw + 4, vh + 4, TOP_BAR_BG);
            GuiDraw.fill(g, 0, by, vw + 4, by + 1, GuiDraw.withAlpha(accent, 0xB0));

            String footerText;
            int footerColor = TEXT_MAIN;
            if (this.hoveredDesc != null) {
                if (this.hoveredBlocked) {
                    String reason = "[Блок: Без MW] ";
                    footerText = reason + this.hoveredDesc;
                    footerColor = 0xFFFF8A9B;
                } else {
                    footerText = this.hoveredDesc;
                }
            } else if (this.guiModalOpen) {
                footerText = "Настройки ClickGUI  |  Перетащите ползунок масштаба (50%–100%) и отпустите ЛКМ, или используйте кнопки -5% / +5%";
                footerColor = TEXT_MUTED;
            } else if (this.profilesModalOpen) {
                footerText = "Пользовательские профили  |  Введите имя и нажмите «Сохранить», чтобы запомнить текущие модули и настройки";
                footerColor = TEXT_MUTED;
            } else if (this.openedModule != null) {
                footerText = "Настройки: " + this.openedModule.name + "  |  Esc или «Назад» — вернуться к колонкам";
                footerColor = TEXT_MUTED;
            } else {
                footerText = "ЛКМ — вкл/выкл  •  ПКМ (или ⚙) — настройки  •  Масштаб: " + ModConfig.guiScalePercent + "%  •  Активно: "
                        + ModConfig.countActiveFeatures();
                footerColor = TEXT_MUTED;
            }
            GuiDraw.text(g, this.font, GuiDraw.trimToWidth(this.font, footerText, vw - 16), 8, by + 7, footerColor);

            prevLmb = frameLmb;
            prevRmb = frameRmb;
        } finally {
            if (this.matrixPushed) {
                g.pose().popMatrix();
                this.matrixPushed = false;
            }
        }
    }

    private List<ModuleEntry> getVisibleModules(CategoryCol col) {
        List<ModuleEntry> visible = new ArrayList<>();
        for (ModuleEntry m : col.modules) {
            if (searchQuery.isEmpty()
                    || m.name.toLowerCase(Locale.ROOT).contains(searchQuery)
                    || m.desc.toLowerCase(Locale.ROOT).contains(searchQuery)) {
                visible.add(m);
            }
        }
        return visible;
    }

    private int findTopHitColumn(int mx, int my) {
        for (int i = columns.size() - 1; i >= 0; i--) {
            int x = ModConfig.guiColX[i];
            int y = ModConfig.guiColY[i];
            if (mx < x || mx >= x + colW || my < y) continue;
            if (my < y + COL_HEADER_H) return i;
            if (ModConfig.guiColCollapsed[i]) continue;
            List<ModuleEntry> visible = getVisibleModules(columns.get(i));
            if (visible.isEmpty()) continue;
            int maxBodyH = Math.max(ROW_H * 3, vHeight() - BOTTOM_BAR_H - (y + COL_HEADER_H) - 16);
            int maxRows = Math.max(1, maxBodyH / ROW_H);
            boolean needsScroll = visible.size() > maxRows;
            int shownRows = needsScroll ? Math.max(1, maxRows - 1) : visible.size();
            int bodyH = shownRows * ROW_H + (needsScroll ? 13 : 0);
            if (my < y + COL_HEADER_H + bodyH) {
                return i;
            }
        }
        return -1;
    }

    private void drawTopBar(Object g, int mx, int my, boolean click, int accent) {
        int vw = vWidth();
        GuiDraw.fill(g, 0, 0, vw + 4, TOP_BAR_H, TOP_BAR_BG);
        GuiDraw.fill(g, 0, TOP_BAR_H - 1, vw + 4, TOP_BAR_H, GuiDraw.withAlpha(accent, 0xCC));

        int y = 5;
        int h = 16;

        // Сначала рисуем правую часть, чтобы точно знать свободную ширину для левых чипов
        int rx = vw - 6;
        rx = drawChipRight(g, rx, y, h, "Выкл (" + ModConfig.countActiveFeatures() + ")", false, 0xFFFF7A90, mx, my, click,
                "Мгновенно отключает все функции и сбрасывает менеджеры.",
                () -> {
                    if (BlinkState.active) BlinkState.flush(Minecraft.getInstance().player);
                    AirFreezeState.disable();
                    BedrockBreaker.reset();
                    ModConfig.disableAll();
                    ModConfig.save();
                });

        rx = drawChipRight(g, rx, y, h, "GUI " + ModConfig.guiScalePercent + "%", this.guiModalOpen || ModConfig.guiScalePercent != 100, accent, mx, my, click,
                "Настройки ClickGUI: масштаб интерфейса (50%–100%), цвет акцента (" + ModConfig.getGuiAccentName() + ") и сброс колонок.",
                () -> {
                    this.guiModalOpen = true;
                    this.openedModule = null;
                    this.profilesModalOpen = false;
                    this.listeningForBind = false;
                    BindManager.stopListening();
                    syncEditBoxVisibility();
                });

        int rightLimit = rx - 2;
        int x = (this.searchBox != null ? this.searchBox.getX() + this.searchBox.getWidth() + 6 : 110);

        // Без MW
        x = drawChip(g, x, y, h, "Без MW", ModConfig.antiMovedWronglyEnabled, accent, mx, my, click, rightLimit,
                "Отключает функции с риском «moved wrongly» и ограничивает ракеты до 33 бл/с.",
                () -> {
                    ModConfig.antiMovedWronglyEnabled = !ModConfig.antiMovedWronglyEnabled;
                    if (ModConfig.antiMovedWronglyEnabled) {
                        if (BlinkState.active) BlinkState.flush(Minecraft.getInstance().player);
                        AirFreezeState.disable();
                        BedrockBreaker.reset();
                        ModConfig.enforceAntiMovedWrongly();
                        LavaSpoofState.reset();
                    }
                    ModConfig.save();
                });

        // MoveFix (3-ступенчатый цикл: Silent -> Strict -> Выкл)
        String mfLabel = !ModConfig.moveFixEnabled ? "MoveFix: Выкл"
                : (ModConfig.moveFixMode == 0 ? "MoveFix: Silent" : "MoveFix: Strict");
        x = drawChip(g, x, y, h, mfLabel, ModConfig.moveFixEnabled, accent, mx, my, click, rightLimit,
                "MoveFix 4.7 (нативный ремап WASD в KeyboardInput): Silent (идёте по камере) / Strict (по серверу) / Выкл.",
                () -> {
                    if (!ModConfig.moveFixEnabled) {
                        ModConfig.moveFixEnabled = true;
                        ModConfig.moveFixMode = 0;
                    } else if (ModConfig.moveFixMode == 0) {
                        ModConfig.moveFixMode = 1;
                    } else {
                        ModConfig.moveFixEnabled = false;
                        ModConfig.moveFixMode = 0;
                    }
                    ModConfig.save();
                });

        // Пользовательские профили (динамически подгоняем ширину, чтобы кнопка никогда не пропадала на узких экранах)
        String profLabel = (ModConfig.activeProfileName != null && !ModConfig.activeProfileName.isEmpty())
                ? ("Профили: " + ModConfig.activeProfileName)
                : "Профили";
        int maxProfTextW = Math.min(110, Math.max(36, rightLimit - x - 12));
        x = drawChip(g, x, y, h, GuiDraw.trimToWidth(this.font, profLabel, maxProfTextW),
                this.profilesModalOpen || (ModConfig.activeProfileName != null && !ModConfig.activeProfileName.isEmpty()),
                accent, mx, my, click, rightLimit,
                "Пользовательские профили: сохраняйте свои наборы функций и переключайтесь между ними (или .profile).",
                () -> {
                    this.profilesModalOpen = true;
                    this.openedModule = null;
                    this.listeningForBind = false;
                    BindManager.stopListening();
                    this.profilesScroll = 0;
                    syncEditBoxVisibility();
                    if (this.profileNameBox != null) {
                        this.setFocused(this.profileNameBox);
                    }
                });
    }

    private int drawChip(
            Object g, int x, int y, int h, String label, boolean active, int accent,
            int mx, int my, boolean click, int rightLimit, String desc, Runnable action
    ) {
        if (label == null || label.isEmpty()) return x;
        int w = this.font.width(label) + 10;
        if (x + w > rightLimit) {
            int availText = rightLimit - x - 10;
            if (availText < 18) return x;
            label = GuiDraw.trimToWidth(this.font, label, availText);
            w = this.font.width(label) + 10;
        }
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
        int bg = active ? GuiDraw.withAlpha(accent, 0x45) : (hov ? ROW_HOVER : ROW_BG);
        int brd = active ? accent : BORDER_DARK;
        GuiDraw.fill(g, x, y, x + w, y + h, bg);
        GuiDraw.border(g, x, y, x + w, y + h, brd);
        GuiDraw.text(g, this.font, label, x + 5, y + 4, active ? TEXT_MAIN : TEXT_MUTED);
        if (hov) {
            this.hoveredDesc = desc;
            if (click) action.run();
        }
        return x + w + 4;
    }

    private int drawChipRight(
            Object g, int rightX, int y, int h, String label, boolean active, int accent,
            int mx, int my, boolean click, String desc, Runnable action
    ) {
        int w = this.font.width(label) + 10;
        int x = rightX - w;
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
        int bg = active ? GuiDraw.withAlpha(accent, 0x45) : (hov ? ROW_HOVER : ROW_BG);
        int brd = active ? accent : BORDER_DARK;
        GuiDraw.fill(g, x, y, x + w, y + h, bg);
        GuiDraw.border(g, x, y, x + w, y + h, brd);
        GuiDraw.text(g, this.font, label, x + 5, y + 4, active ? TEXT_MAIN : TEXT_MUTED);
        if (hov) {
            this.hoveredDesc = desc;
            if (click) action.run();
        }
        return x - 4;
    }

    private void drawCategoryColumn(
            Object g, int idx, CategoryCol col, int mx, int my,
            boolean canHover, boolean lmbClick, boolean rmbClick, int accent, int accentTint, int accentHover
    ) {
        int x = ModConfig.guiColX[idx];
        int y = ModConfig.guiColY[idx];
        boolean collapsed = ModConfig.guiColCollapsed[idx];

        List<ModuleEntry> visible = getVisibleModules(col);

        // Заголовок колонки: тёмная основа + пастельно-розовая верхняя полоса + чёткий белый заголовок без грязи
        boolean headerHov = canHover && mx >= x && mx < x + colW && my >= y && my < y + COL_HEADER_H;
        int headerBg = headerHov ? 0xFF302438 : 0xFF231C2B;
        GuiDraw.fill(g, x, y, x + colW, y + COL_HEADER_H, headerBg);
        GuiDraw.fill(g, x, y, x + colW, y + 2, accent);
        GuiDraw.border(g, x, y, x + colW, y + COL_HEADER_H, GuiDraw.withAlpha(accent, headerHov ? 0xFF : 0xB8));

        String title = GuiDraw.trimToWidth(this.font, col.title, colW - 18);
        GuiDraw.text(g, this.font, title, x + 5, y + 5, 0xFFFFF7FB, false);
        GuiDraw.text(g, this.font, collapsed ? "▸" : "▾", x + colW - 10, y + 5, accent, false);

        if (headerHov) {
            this.hoveredDesc = "Категория «" + col.title + "» (" + visible.size() + ") — тяните ЛКМ или ПКМ для сворачивания";
            if (lmbClick) {
                draggingColIdx = idx;
                dragOffX = mx - x;
                dragOffY = my - y;
            } else if (rmbClick) {
                ModConfig.guiColCollapsed[idx] = !collapsed;
                ModConfig.save();
            }
        }

        if (collapsed || visible.isEmpty()) {
            return;
        }

        int maxBodyH = Math.max(ROW_H * 3, vHeight() - BOTTOM_BAR_H - (y + COL_HEADER_H) - 16);
        int maxRows = Math.max(1, maxBodyH / ROW_H);
        boolean needsScroll = visible.size() > maxRows;
        int shownRows = needsScroll ? Math.max(1, maxRows - 1) : visible.size();
        if (col.scroll > Math.max(0, visible.size() - shownRows)) {
            col.scroll = Math.max(0, visible.size() - shownRows);
        }

        int bodyH = shownRows * ROW_H + (needsScroll ? 13 : 0);
        int bodyY = y + COL_HEADER_H;

        GuiDraw.fill(g, x, bodyY, x + colW, bodyY + bodyH, PANEL_BG);
        GuiDraw.border(g, x, bodyY, x + colW, bodyY + bodyH, BORDER_DARK);

        for (int r = 0; r < shownRows; r++) {
            int mIdx = col.scroll + r;
            if (mIdx >= visible.size()) break;
            ModuleEntry mod = visible.get(mIdx);
            int ry = bodyY + r * ROW_H;

            boolean blocked = mod.isBlocked();
            boolean enabled = !blocked && mod.isEnabled();
            boolean hasSettings = !mod.settings.isEmpty();
            int bindCode = BindManager.getBind(mod.id);
            String bindBadge = bindCode != BindManager.UNBOUND ? ("[" + BindManager.formatKey(bindCode) + "]") : null;
            int badgeW = bindBadge != null ? (this.font.width(bindBadge) + 3) : 0;

            boolean rowHov = canHover && mx >= x + 1 && mx < x + colW - 1 && my >= ry && my < ry + ROW_H;
            boolean gearHov = hasSettings && rowHov && mx >= x + colW - 15;

            int rowBg;
            if (enabled) {
                rowBg = rowHov ? accentHover : accentTint;
            } else {
                rowBg = rowHov ? ROW_HOVER : PANEL_BG;
            }
            GuiDraw.fill(g, x + 1, ry, x + colW - 1, ry + ROW_H, rowBg);

            if (enabled) {
                GuiDraw.fill(g, x + 1, ry, x + 4, ry + ROW_H, accent);
            }

            int rightPad = (hasSettings ? 16 : 6) + badgeW;
            int textColor = blocked ? TEXT_BLOCKED : (enabled ? TEXT_MAIN : TEXT_MUTED);
            int labelMaxW = Math.max(16, colW - rightPad - 6);
            String label = GuiDraw.trimToWidth(this.font, mod.name, labelMaxW);
            GuiDraw.text(g, this.font, label, x + 7, ry + 3, textColor);

            if (bindBadge != null) {
                int bx = x + colW - (hasSettings ? 14 : 4) - this.font.width(bindBadge);
                GuiDraw.text(g, this.font, bindBadge, bx, ry + 3, accent);
            }

            if (hasSettings) {
                GuiDraw.text(g, this.font, "⚙", x + colW - 12, ry + 3, gearHov ? accent : TEXT_MUTED);
            }

            if (rowHov) {
                this.hoveredDesc = mod.desc + (bindBadge != null ? "  •  Бинд: " + bindBadge : "  •  ПКМ: настройки и бинд");
                this.hoveredBlocked = blocked;
                if (rmbClick || (lmbClick && gearHov)) {
                    this.openedModule = mod;
                    this.settingsScroll = 0;
                    this.listeningForBind = false;
                    BindManager.stopListening();
                    syncEditBoxVisibility();
                } else if (lmbClick && !blocked) {
                    mod.toggle();
                    ModConfig.save();
                }
            }
        }

        // Компактные стрелки прокрутки для маленьких экранов
        if (needsScroll) {
            int sy = bodyY + shownRows * ROW_H;
            int half = colW / 2;
            boolean upHov = canHover && mx >= x + 1 && mx < x + half && my >= sy && my < sy + 12;
            boolean dnHov = canHover && mx >= x + half && mx < x + colW - 1 && my >= sy && my < sy + 12;

            GuiDraw.fill(g, x + 1, sy, x + colW - 1, sy + 12, 0xFF15141E);
            GuiDraw.textCentered(g, this.font, "▲", x + half / 2, sy + 2, upHov ? accent : TEXT_MUTED);
            GuiDraw.textCentered(g, this.font, "▼", x + half + half / 2, sy + 2, dnHov ? accent : TEXT_MUTED);

            if (lmbClick && upHov && col.scroll > 0) col.scroll--;
            if (lmbClick && dnHov && col.scroll < visible.size() - shownRows) col.scroll++;
        }
    }

    // =========================================================================
    // Вариант 2: отдельное центральное окно настроек модуля (стиль Meteor)
    // =========================================================================

    private void drawGuiSettingsModal(Object g, int mx, int my, boolean lmb, boolean lmbClick, int accent) {
        int vw = vWidth();
        int vh = vHeight();
        GuiDraw.fill(g, 0, 0, vw + 4, vh - BOTTOM_BAR_H, 0xA80A0910);

        int modalW = Math.min(286, vw - 24);
        int modalH = 148;
        int availH = Math.max(96, vh - TOP_BAR_H - BOTTOM_BAR_H - 12);
        int mx0 = (vw - modalW) / 2;
        int my0 = TOP_BAR_H + 6 + Math.max(0, (availH - modalH) / 2);

        GuiDraw.fill(g, mx0, my0, mx0 + modalW, my0 + modalH, 0xF5171622);
        GuiDraw.border(g, mx0, my0, mx0 + modalW, my0 + modalH, accent);

        GuiDraw.fill(g, mx0 + 1, my0 + 1, mx0 + modalW - 1, my0 + 22, 0xFF231C2B);
        GuiDraw.fill(g, mx0 + 1, my0 + 1, mx0 + modalW - 1, my0 + 3, accent);
        GuiDraw.fill(g, mx0 + 1, my0 + 21, mx0 + modalW - 1, my0 + 22, GuiDraw.withAlpha(accent, 0x70));
        GuiDraw.text(g, this.font, "Настройки ClickGUI", mx0 + 8, my0 + 8, 0xFFFFF7FB, false);

        String backTxt = "← Назад";
        int bw = this.font.width(backTxt) + 10;
        int bx = mx0 + modalW - bw - 4;
        int by = my0 + 4;
        boolean backHov = mx >= bx && mx < bx + bw && my >= by && my < by + 15;
        GuiDraw.fill(g, bx, by, bx + bw, by + 15, backHov ? 0xFF33263D : 0xFF1B1724);
        GuiDraw.border(g, bx, by, bx + bw, by + 15, backHov ? accent : BORDER_DARK);
        GuiDraw.text(g, this.font, backTxt, bx + 5, by + 3, TEXT_MAIN, false);
        if (backHov && lmbClick) {
            this.guiModalOpen = false;
            this.draggingGuiScaleSlider = false;
            syncEditBoxVisibility();
            ModConfig.save();
            return;
        }

        if (lmbClick && (mx < mx0 || mx > mx0 + modalW || my < my0 || my > my0 + modalH)) {
            this.guiModalOpen = false;
            this.draggingGuiScaleSlider = false;
            syncEditBoxVisibility();
            ModConfig.save();
            return;
        }

        // 1. Ползунок масштаба ClickGUI (50%–100%, шаг 5%, применяется при отпускании ЛКМ чтобы не дёргалось под курсором)
        int sx = mx0 + 10;
        int sy = my0 + 30;
        int sw = modalW - 20;
        int sh = 22;
        boolean sHov = mx >= sx && mx < sx + sw && my >= sy && my < sy + sh;
        if (sHov) {
            this.hoveredDesc = "Масштаб интерфейса ClickGUI (50%–100%). Перетащите и отпустите ЛКМ для применения.";
        }
        if (sHov && lmbClick) {
            this.draggingGuiScaleSlider = true;
        }
        int shownScale = (this.pendingGuiScale != -1) ? this.pendingGuiScale : ModConfig.guiScalePercent;
        if (this.draggingGuiScaleSlider && (lmb || lmbClick)) {
            double frac = Math.max(0.0, Math.min(1.0, (double) (mx - sx) / (double) sw));
            int rawVal = 50 + (int) Math.round(frac * 50.0);
            // Привязка к шагу 5% для чёткой отрисовки шрифта
            int snapped = ModConfig.clamp(((rawVal + 2) / 5) * 5, 50, 100);
            this.pendingGuiScale = snapped;
            shownScale = snapped;
        }
        double norm = (shownScale - 50) / 50.0;
        GuiDraw.fill(g, sx, sy, sx + sw, sy + sh, ROW_BG);
        int fillW = (int) Math.round((sw - 2) * norm);
        if (fillW > 0) {
            GuiDraw.fill(g, sx + 1, sy + 1, sx + 1 + fillW, sy + sh - 1,
                    GuiDraw.withAlpha(accent, (sHov || this.draggingGuiScaleSlider) ? 0x72 : 0x4E));
        }
        GuiDraw.border(g, sx, sy, sx + sw, sy + sh, (sHov || this.draggingGuiScaleSlider) ? accent : BORDER_DARK);
        String scaleLbl = "Масштаб GUI: " + shownScale + "%"
                + (this.pendingGuiScale != -1 && this.pendingGuiScale != ModConfig.guiScalePercent ? " (отпустите ЛКМ)" : "");
        GuiDraw.textCentered(g, this.font, scaleLbl, sx + sw / 2, sy + 7, TEXT_MAIN);

        // 2. Быстрые кнопки масштаба: -5%, 65%, 75%, 85%, 100%, +5%
        int qy = sy + 28;
        int[] presets = {-5, 65, 75, 85, 100, 5};
        String[] presetLabels = {"-5%", "65%", "75%", "85%", "100%", "+5%"};
        int gap = 4;
        int btnW = (sw - gap * (presets.length - 1)) / presets.length;
        for (int i = 0; i < presets.length; i++) {
            int qx = sx + i * (btnW + gap);
            int val = presets[i];
            boolean isCur = (val > 10 && ModConfig.guiScalePercent == val);
            boolean hov = mx >= qx && mx < qx + btnW && my >= qy && my < qy + 18;
            GuiDraw.fill(g, qx, qy, qx + btnW, qy + 18,
                    isCur ? GuiDraw.withAlpha(accent, 0x4E) : (hov ? ROW_HOVER : ROW_BG));
            GuiDraw.border(g, qx, qy, qx + btnW, qy + 18, (isCur || hov) ? accent : BORDER_DARK);
            GuiDraw.textCentered(g, this.font, presetLabels[i], qx + btnW / 2, qy + 5, isCur ? TEXT_MAIN : TEXT_MUTED);
            if (hov) {
                this.hoveredDesc = (val == -5 || val == 5)
                        ? "Мгновенно изменить масштаб ClickGUI на " + presetLabels[i]
                        : "Установить масштаб ClickGUI " + val + "%";
                if (lmbClick) {
                    int target = (val == -5 || val == 5) ? (ModConfig.guiScalePercent + val) : val;
                    applyGuiScale(target);
                }
            }
        }

        // 3. Цвет акцента
        int cy = qy + 26;
        boolean colHov = mx >= sx && mx < sx + sw && my >= cy && my < cy + 20;
        GuiDraw.fill(g, sx, cy, sx + sw, cy + 20, colHov ? ROW_HOVER : ROW_BG);
        GuiDraw.fill(g, sx + 1, cy + 1, sx + 5, cy + 19, accent);
        GuiDraw.border(g, sx, cy, sx + sw, cy + 20, colHov ? accent : BORDER_DARK);
        GuiDraw.text(g, this.font, "Акцент: " + ModConfig.getGuiAccentName(), sx + 10, cy + 6, TEXT_MAIN);
        if (colHov) {
            this.hoveredDesc = "Сменить цветовой акцент ClickGUI и HUD.";
            if (lmbClick) {
                ModConfig.cycleGuiAccent();
                ModConfig.save();
            }
        }

        // 4. Сброс раскладки колонок
        int ry = cy + 26;
        boolean rstHov = mx >= sx && mx < sx + sw && my >= ry && my < ry + 20;
        GuiDraw.fill(g, sx, ry, sx + sw, ry + 20, rstHov ? ROW_HOVER : ROW_BG);
        GuiDraw.border(g, sx, ry, sx + sw, ry + 20, rstHov ? accent : BORDER_DARK);
        GuiDraw.textCentered(g, this.font, "Сбросить расположение колонок", sx + sw / 2, ry + 6, TEXT_MAIN);
        if (rstHov) {
            this.hoveredDesc = "Развернуть все колонки ClickGUI и выстроить их в ровный ряд по центру.";
            if (lmbClick) {
                resetDefaultLayout(false);
                ModConfig.save();
            }
        }
    }

    private void drawSettingsModal(Object g, ModuleEntry mod, int mx, int my, boolean lmb, boolean lmbClick, int accent) {
        int vw = vWidth();
        int vh = vHeight();
        // Затемнение фона за модалкой
        GuiDraw.fill(g, 0, 0, vw + 4, vh - BOTTOM_BAR_H, 0xA80A0910);

        if (this.listeningForBind) {
            int polled = BindManager.pollListeningKey();
            if (polled == BindManager.POLL_CANCEL) {
                this.listeningForBind = false;
            } else if (polled == BindManager.POLL_CLEAR) {
                BindManager.setBind(mod.id, BindManager.UNBOUND);
                this.listeningForBind = false;
            } else if (polled != BindManager.POLL_NONE) {
                BindManager.setBind(mod.id, polled);
                this.listeningForBind = false;
            }
        }

        int modalW = Math.min(340, vw - 24);
        int totalRows = (mod.settings.size() + 1) / 2;
        int availH = Math.max(96, vh - TOP_BAR_H - BOTTOM_BAR_H - 12);
        int idealH = 62 + totalRows * 24 + (totalRows == 0 ? 12 : 10);
        boolean needSettingsScroll = idealH > availH && totalRows > 1;
        int modalH = Math.min(availH, idealH);
        int mx0 = (vw - modalW) / 2;
        int my0 = TOP_BAR_H + 6 + (availH - modalH) / 2;

        GuiDraw.fill(g, mx0, my0, mx0 + modalW, my0 + modalH, 0xF5171622);
        GuiDraw.border(g, mx0, my0, mx0 + modalW, my0 + modalH, accent);

        GuiDraw.fill(g, mx0 + 1, my0 + 1, mx0 + modalW - 1, my0 + 22, 0xFF231C2B);
        GuiDraw.fill(g, mx0 + 1, my0 + 1, mx0 + modalW - 1, my0 + 3, accent);
        GuiDraw.fill(g, mx0 + 1, my0 + 21, mx0 + modalW - 1, my0 + 22, GuiDraw.withAlpha(accent, 0x70));
        GuiDraw.text(g, this.font, mod.name, mx0 + 8, my0 + 8, 0xFFFFF7FB, false);

        String backTxt = "← Назад";
        int bw = this.font.width(backTxt) + 10;
        int bx = mx0 + modalW - bw - 4;
        int by = my0 + 3;
        boolean backHov = mx >= bx && mx < bx + bw && my >= by && my < by + 15;
        GuiDraw.fill(g, bx, by, bx + bw, by + 15, backHov ? 0xFF2B2434 : 0xFF1D1A26);
        GuiDraw.text(g, this.font, backTxt, bx + 5, by + 3, TEXT_MAIN);
        if (backHov && lmbClick) {
            this.listeningForBind = false;
            BindManager.stopListening();
            this.openedModule = null;
            this.draggingSlider = null;
            syncEditBoxVisibility();
            ModConfig.save();
            return;
        }

        if (lmbClick && (mx < mx0 || mx > mx0 + modalW || my < my0 || my > my0 + modalH)) {
            this.listeningForBind = false;
            BindManager.stopListening();
            this.openedModule = null;
            this.draggingSlider = null;
            syncEditBoxVisibility();
            ModConfig.save();
            return;
        }

        boolean blocked = mod.isBlocked();
        boolean enabled = !blocked && mod.isEnabled();
        int toggleY = my0 + 27;
        int topGap = 6;
        int halfW = (modalW - 16 - topGap) / 2;

        int stX = mx0 + 8;
        boolean togHov = mx >= stX && mx < stX + halfW && my >= toggleY && my < toggleY + 18;
        GuiDraw.fill(g, stX, toggleY, stX + halfW, toggleY + 18,
                enabled ? GuiDraw.withAlpha(accent, 0x45) : (togHov ? ROW_HOVER : ROW_BG));
        GuiDraw.border(g, stX, toggleY, stX + halfW, toggleY + 18, enabled ? accent : BORDER_DARK);
        String stLabel = "Модуль: " + (blocked ? "Заблокирован" : (enabled ? "ВКЛ" : "ВЫКЛ"));
        GuiDraw.textCentered(g, this.font, stLabel, stX + halfW / 2, toggleY + 5,
                blocked ? TEXT_BLOCKED : (enabled ? TEXT_MAIN : TEXT_MUTED));
        if (togHov) {
            this.hoveredDesc = mod.desc;
            this.hoveredBlocked = blocked;
            if (lmbClick && !blocked) {
                this.listeningForBind = false;
                BindManager.stopListening();
                mod.toggle();
                ModConfig.save();
            }
        }

        int holdW = 46;
        int bindX = stX + halfW + topGap;
        int bindW = Math.max(40, halfW - holdW - 4);
        int holdX = bindX + bindW + 4;
        int curBind = BindManager.getBind(mod.id);
        boolean bindHov = mx >= bindX && mx < bindX + bindW && my >= toggleY && my < toggleY + 18;
        boolean hasBind = curBind != BindManager.UNBOUND;
        GuiDraw.fill(g, bindX, toggleY, bindX + bindW, toggleY + 18,
                this.listeningForBind ? GuiDraw.withAlpha(accent, 0x6A)
                        : (hasBind ? GuiDraw.withAlpha(accent, 0x32) : (bindHov ? ROW_HOVER : ROW_BG)));
        GuiDraw.border(g, bindX, toggleY, bindX + bindW, toggleY + 18,
                (this.listeningForBind || hasBind || bindHov) ? accent : BORDER_DARK);
        String bindText = this.listeningForBind
                ? "Клавиша..."
                : ("Бинд: [" + BindManager.formatKey(curBind) + "]");
        GuiDraw.textCentered(g, this.font, GuiDraw.trimToWidth(this.font, bindText, bindW - 6),
                bindX + bindW / 2, toggleY + 5, this.listeningForBind || hasBind ? TEXT_MAIN : TEXT_MUTED);
        if (bindHov) {
            this.hoveredDesc = "ЛКМ — назначить клавишу/кнопку мыши (MB4/MB5) • ПКМ / Del — снять бинд";
            this.hoveredBlocked = false;
            if (lmbClick) {
                this.listeningForBind = !this.listeningForBind;
                if (this.listeningForBind) {
                    BindManager.beginListening();
                } else {
                    BindManager.stopListening();
                }
            } else if (frameRmbClick) {
                this.listeningForBind = false;
                BindManager.stopListening();
                BindManager.setBind(mod.id, BindManager.UNBOUND);
            }
        }

        boolean isHold = BindManager.isHoldMode(mod.id);
        boolean holdHov = mx >= holdX && mx < holdX + holdW && my >= toggleY && my < toggleY + 18;
        GuiDraw.fill(g, holdX, toggleY, holdX + holdW, toggleY + 18,
                isHold ? GuiDraw.withAlpha(accent, 0x45) : (holdHov ? ROW_HOVER : ROW_BG));
        GuiDraw.border(g, holdX, toggleY, holdX + holdW, toggleY + 18, (isHold || holdHov) ? accent : BORDER_DARK);
        GuiDraw.textCentered(g, this.font, isHold ? "Hold" : "Toggle", holdX + holdW / 2, toggleY + 5,
                isHold ? TEXT_MAIN : TEXT_MUTED);
        if (holdHov) {
            this.hoveredDesc = "Режим бинда: Toggle (нажатие вкл/выкл) или Hold (работает, пока зажата клавиша — удобно для Zoom/Blink).";
            this.hoveredBlocked = false;
            if (lmbClick) {
                BindManager.setHoldMode(mod.id, !isHold);
            }
        }

        // Сетка настроек в 2 столбца (с прокруткой, если не влезают на маленький экран)
        int gridY = my0 + 52;
        int scrollBarH = needSettingsScroll ? 14 : 0;
        int gridAvailH = Math.max(24, (my0 + modalH - 6 - scrollBarH) - gridY);
        int visibleRows = Math.max(1, gridAvailH / 24);
        int maxScrollRows = Math.max(0, totalRows - visibleRows);
        if (this.settingsScroll > maxScrollRows) this.settingsScroll = maxScrollRows;
        if (this.settingsScroll < 0) this.settingsScroll = 0;

        int gap = 6;
        int cellW = (modalW - 16 - gap) / 2;

        int startIdx = this.settingsScroll * 2;
        int endIdx = Math.min(mod.settings.size(), (this.settingsScroll + visibleRows) * 2);
        for (int i = startIdx; i < endIdx; i++) {
            SettingEntry s = mod.settings.get(i);
            int colIdx = i % 2;
            int rowIdx = (i / 2) - this.settingsScroll;
            int sx = mx0 + 8 + colIdx * (cellW + gap);
            int sy = gridY + rowIdx * 24;
            if (sy + 20 > my0 + modalH - 4 - scrollBarH) break;

            boolean hov = mx >= sx && mx < sx + cellW && my >= sy && my < sy + 20;
            if (hov) {
                this.hoveredDesc = s.desc;
                this.hoveredBlocked = s.isBlocked();
            }

            if (s.kind == SettingKind.TOGGLE) {
                boolean val = s.boolGetter.getAsBoolean();
                GuiDraw.fill(g, sx, sy, sx + cellW, sy + 20,
                        val ? GuiDraw.withAlpha(accent, 0x3D) : (hov ? ROW_HOVER : ROW_BG));
                GuiDraw.border(g, sx, sy, sx + cellW, sy + 20, val ? accent : BORDER_DARK);
                if (val) GuiDraw.fill(g, sx + 1, sy + 1, sx + 4, sy + 19, accent);
                String txt = GuiDraw.trimToWidth(this.font, s.label + ": " + (val ? "ВКЛ" : "ВЫКЛ"), cellW - 12);
                GuiDraw.text(g, this.font, txt, sx + 7, sy + 6, val ? TEXT_MAIN : TEXT_MUTED);
                if (hov && lmbClick && !s.isBlocked()) {
                    s.action.run();
                    ModConfig.save();
                }
            } else if (s.kind == SettingKind.CYCLE) {
                GuiDraw.fill(g, sx, sy, sx + cellW, sy + 20, hov ? ROW_HOVER : ROW_BG);
                GuiDraw.border(g, sx, sy, sx + cellW, sy + 20, hov ? accent : BORDER_DARK);
                String txt = GuiDraw.trimToWidth(this.font, s.cycleText.get(), cellW - 10);
                GuiDraw.text(g, this.font, txt, sx + 6, sy + 6, TEXT_MAIN);
                if (hov && lmbClick && !s.isBlocked()) {
                    s.action.run();
                    ModConfig.save();
                }
            } else if (s.kind == SettingKind.SLIDER) {
                int min = s.min;
                int max = s.maxSupplier != null ? s.maxSupplier.getAsInt() : s.max;
                int cur = ModConfig.clamp(s.intGetter.getAsInt(), min, max);
                double norm = (max > min) ? (double) (cur - min) / (double) (max - min) : 0.0;

                if (hov && lmbClick && !s.isBlocked()) {
                    this.draggingSlider = s;
                }
                if (this.draggingSlider == s && (lmb || lmbClick) && !s.isBlocked()) {
                    double frac = Math.max(0.0, Math.min(1.0, (double) (mx - sx) / (double) cellW));
                    int nv = min + (int) Math.round(frac * (max - min));
                    s.intSetter.accept(ModConfig.clamp(nv, min, max));
                    cur = ModConfig.clamp(s.intGetter.getAsInt(), min, max);
                    norm = (max > min) ? (double) (cur - min) / (double) (max - min) : 0.0;
                }

                GuiDraw.fill(g, sx, sy, sx + cellW, sy + 20, ROW_BG);
                int fillW = (int) Math.round((cellW - 2) * norm);
                if (fillW > 0) {
                    GuiDraw.fill(g, sx + 1, sy + 1, sx + 1 + fillW, sy + 19,
                            GuiDraw.withAlpha(accent, hov || draggingSlider == s ? 0x6E : 0x4E));
                }
                GuiDraw.border(g, sx, sy, sx + cellW, sy + 20, (hov || draggingSlider == s) ? accent : BORDER_DARK);
                String txt = GuiDraw.trimToWidth(this.font, s.formatter.apply(cur), cellW - 10);
                GuiDraw.text(g, this.font, txt, sx + 6, sy + 6, s.isBlocked() ? TEXT_BLOCKED : TEXT_MAIN);
            }
        }

        if (needSettingsScroll) {
            int sy = my0 + modalH - 16;
            int half = (modalW - 16) / 2;
            int lx = mx0 + 8;
            boolean upHov = mx >= lx && mx < lx + half && my >= sy && my < sy + 12;
            boolean dnHov = mx >= lx + half && mx < lx + half * 2 && my >= sy && my < sy + 12;
            GuiDraw.fill(g, lx, sy, lx + half * 2, sy + 12, 0xFF1A1826);
            GuiDraw.border(g, lx, sy, lx + half * 2, sy + 12, BORDER_DARK);
            GuiDraw.textCentered(g, this.font, "▲", lx + half / 2, sy + 2,
                    this.settingsScroll > 0 ? (upHov ? accent : TEXT_MAIN) : TEXT_BLOCKED, false);
            GuiDraw.textCentered(g, this.font, "▼", lx + half + half / 2, sy + 2,
                    this.settingsScroll < maxScrollRows ? (dnHov ? accent : TEXT_MAIN) : TEXT_BLOCKED, false);
            if (lmbClick && upHov && this.settingsScroll > 0) this.settingsScroll--;
            if (lmbClick && dnHov && this.settingsScroll < maxScrollRows) this.settingsScroll++;
        }
    }

    // =========================================================================
    // Окно пользовательских профилей (создать / загрузить / перезаписать / удалить)
    // =========================================================================

    private void drawProfilesModal(Object g, int mx, int my, boolean lmbClick, int accent) {
        int vw = vWidth();
        int vh = vHeight();
        GuiDraw.fill(g, 0, 0, vw + 4, vh - BOTTOM_BAR_H, 0xA80A0910);

        int modalW = Math.min(310, vw - 24);
        int availH = Math.max(80, vh - TOP_BAR_H - BOTTOM_BAR_H - 12);
        int modalH = Math.min(230, availH);
        int mx0 = (vw - modalW) / 2;
        int my0 = TOP_BAR_H + 6 + (availH - modalH) / 2;

        GuiDraw.fill(g, mx0, my0, mx0 + modalW, my0 + modalH, 0xF5171622);
        GuiDraw.border(g, mx0, my0, mx0 + modalW, my0 + modalH, accent);

        // Заголовок окна (тёмная основа + пастельно-розовая верхняя полоса + чёткий белый текст)
        GuiDraw.fill(g, mx0 + 1, my0 + 1, mx0 + modalW - 1, my0 + 22, 0xFF231C2B);
        GuiDraw.fill(g, mx0 + 1, my0 + 1, mx0 + modalW - 1, my0 + 3, accent);
        GuiDraw.fill(g, mx0 + 1, my0 + 21, mx0 + modalW - 1, my0 + 22, GuiDraw.withAlpha(accent, 0x70));
        GuiDraw.text(g, this.font, "Пользовательские профили", mx0 + 8, my0 + 8, 0xFFFFF7FB, false);

        // Кнопка «← Назад»
        String backTxt = "← Назад";
        int bw = this.font.width(backTxt) + 10;
        int bx = mx0 + modalW - bw - 4;
        int by = my0 + 4;
        boolean backHov = mx >= bx && mx < bx + bw && my >= by && my < by + 15;
        GuiDraw.fill(g, bx, by, bx + bw, by + 15, backHov ? 0xFF33263D : 0xFF1B1724);
        GuiDraw.border(g, bx, by, bx + bw, by + 15, backHov ? accent : BORDER_DARK);
        GuiDraw.text(g, this.font, backTxt, bx + 5, by + 3, TEXT_MAIN, false);
        if (backHov && lmbClick) {
            this.profilesModalOpen = false;
            syncEditBoxVisibility();
            return;
        }

        // Клик вне окна закрывает его
        if (lmbClick && (mx < mx0 || mx > mx0 + modalW || my < my0 || my > my0 + modalH)) {
            this.profilesModalOpen = false;
            syncEditBoxVisibility();
            return;
        }

        // Кнопка «Сохранить» справа от поля ввода имени профиля (сам EditBox рисуется ванилью поверх)
        int saveX = mx0 + modalW - 80;
        int saveY = my0 + 28;
        int saveW = 72;
        int saveH = 16;
        boolean saveHov = mx >= saveX && mx < saveX + saveW && my >= saveY && my < saveY + saveH;
        GuiDraw.fill(g, saveX, saveY, saveX + saveW, saveY + saveH,
                saveHov ? GuiDraw.withAlpha(accent, 0x62) : GuiDraw.withAlpha(accent, 0x3D));
        GuiDraw.border(g, saveX, saveY, saveX + saveW, saveY + saveH, accent);
        GuiDraw.textCentered(g, this.font, "Сохранить", saveX + saveW / 2, saveY + 4, TEXT_MAIN, false);
        if (saveHov) {
            this.hoveredDesc = "Сохранить текущие включённые функции и настройки в профиль с указанным именем.";
            if (lmbClick && this.profileNameBox != null) {
                String raw = this.profileNameBox.getValue();
                if ((raw == null || raw.isBlank()) && ModConfig.activeProfileName != null && !ModConfig.activeProfileName.isEmpty()) {
                    raw = ModConfig.activeProfileName;
                }
                String saved = ProfileManager.saveProfile(raw);
                if (saved != null) {
                    this.profileNameBox.setValue("");
                    ChatCommands.sendChat("§b[VVVariousTweaks] §fПрофиль §d" + saved + " §fсохранён.");
                } else {
                    ChatCommands.sendChat("§b[VVVariousTweaks] §cВведите имя профиля (буквы/цифры).");
                }
            }
        }

        // Список сохранённых профилей
        List<String> profiles = ProfileManager.listProfiles();
        int listY = my0 + 52;
        int listBottom = my0 + modalH - 8;
        int listH = Math.max(20, listBottom - listY);
        int rowStep = 21;

        GuiDraw.fill(g, mx0 + 8, listY, mx0 + modalW - 8, listBottom, 0xFF13121C);
        GuiDraw.border(g, mx0 + 8, listY, mx0 + modalW - 8, listBottom, BORDER_DARK);

        if (profiles.isEmpty()) {
            GuiDraw.textCentered(g, this.font, "Нет сохранённых профилей", mx0 + modalW / 2, listY + listH / 2 - 9, TEXT_MUTED, false);
            GuiDraw.textCentered(g, this.font, "Введите имя выше и нажмите «Сохранить»", mx0 + modalW / 2, listY + listH / 2 + 3, 0xFF7B7387, false);
            return;
        }

        int maxRows = Math.max(1, (listH - 4) / rowStep);
        boolean needScroll = profiles.size() > maxRows;
        int shown = needScroll ? Math.max(1, maxRows - 1) : profiles.size();
        if (this.profilesScroll > Math.max(0, profiles.size() - shown)) {
            this.profilesScroll = Math.max(0, profiles.size() - shown);
        }

        int rowX = mx0 + 11;
        int rowW = modalW - 22;
        for (int i = 0; i < shown; i++) {
            int idx = this.profilesScroll + i;
            if (idx >= profiles.size()) break;
            String pname = profiles.get(idx);
            int ry = listY + 3 + i * rowStep;
            boolean isActive = pname.equalsIgnoreCase(ModConfig.activeProfileName);

            int delW = 18;
            int ovrW = 46;
            int loadW = 42;
            int delX = rowX + rowW - delW;
            int ovrX = delX - ovrW - 3;
            int loadX = ovrX - loadW - 3;

            boolean rowHov = mx >= rowX && mx < loadX - 2 && my >= ry && my < ry + 18;
            boolean loadHov = mx >= loadX && mx < loadX + loadW && my >= ry && my < ry + 18;
            boolean ovrHov = mx >= ovrX && mx < ovrX + ovrW && my >= ry && my < ry + 18;
            boolean delHov = mx >= delX && mx < delX + delW && my >= ry && my < ry + 18;

            GuiDraw.fill(g, rowX, ry, rowX + rowW, ry + 18,
                    isActive ? GuiDraw.withAlpha(accent, 0x30) : (rowHov ? ROW_HOVER : ROW_BG));
            if (isActive) {
                GuiDraw.fill(g, rowX, ry, rowX + 3, ry + 18, accent);
            }
            GuiDraw.border(g, rowX, ry, rowX + rowW, ry + 18, isActive ? accent : BORDER_DARK);

            String disp = GuiDraw.trimToWidth(this.font, pname, Math.max(20, loadX - rowX - 10));
            GuiDraw.text(g, this.font, disp, rowX + 7, ry + 5, isActive ? TEXT_MAIN : TEXT_MUTED, false);

            // Кнопка «Загр.»
            GuiDraw.fill(g, loadX, ry + 1, loadX + loadW, ry + 17,
                    loadHov ? GuiDraw.withAlpha(accent, 0x55) : 0xFF242131);
            GuiDraw.textCentered(g, this.font, "Загр.", loadX + loadW / 2, ry + 5, TEXT_MAIN, false);

            // Кнопка «Сохр.» (перезаписать текущими настройками)
            GuiDraw.fill(g, ovrX, ry + 1, ovrX + ovrW, ry + 17,
                    ovrHov ? 0xFF3A3248 : 0xFF242131);
            GuiDraw.textCentered(g, this.font, "Сохр.", ovrX + ovrW / 2, ry + 5, TEXT_MUTED, false);

            // Кнопка «✕» (удалить)
            GuiDraw.fill(g, delX, ry + 1, delX + delW, ry + 17,
                    delHov ? 0xFF6B2B3A : 0xFF291D26);
            GuiDraw.textCentered(g, this.font, "✕", delX + delW / 2, ry + 5, delHov ? 0xFFFFFFFF : 0xFFFF8A9B, false);

            if (rowHov || loadHov) {
                this.hoveredDesc = "Загрузить профиль «" + pname + "» (переключает все функции и настройки).";
                if (lmbClick) {
                    String loaded = ProfileManager.loadProfile(pname);
                    if (loaded != null) {
                        ChatCommands.sendChat("§b[VVVariousTweaks] §fПрофиль §d" + loaded + " §fзагружен.");
                    }
                }
            } else if (ovrHov) {
                this.hoveredDesc = "Перезаписать профиль «" + pname + "» текущими включёнными модулями и настройками.";
                if (lmbClick) {
                    String saved = ProfileManager.saveProfile(pname);
                    if (saved != null) {
                        ChatCommands.sendChat("§b[VVVariousTweaks] §fПрофиль §d" + saved + " §fобновлён.");
                    }
                }
            } else if (delHov) {
                this.hoveredDesc = "Удалить профиль «" + pname + "».";
                if (lmbClick) {
                    if (ProfileManager.deleteProfile(pname)) {
                        ChatCommands.sendChat("§b[VVVariousTweaks] §7Профиль " + pname + " удалён.");
                    }
                }
            }
        }

        if (needScroll) {
            int sy = listBottom - 13;
            int half = (modalW - 18) / 2;
            boolean upHov = mx >= mx0 + 9 && mx < mx0 + 9 + half && my >= sy && my < listBottom - 1;
            boolean dnHov = mx >= mx0 + 9 + half && mx < mx0 + modalW - 9 && my >= sy && my < listBottom - 1;
            GuiDraw.fill(g, mx0 + 9, sy, mx0 + modalW - 9, listBottom - 1, 0xFF1A1826);
            GuiDraw.textCentered(g, this.font, "▲", mx0 + 9 + half / 2, sy + 2, upHov ? accent : TEXT_MUTED, false);
            GuiDraw.textCentered(g, this.font, "▼", mx0 + 9 + half + half / 2, sy + 2, dnHov ? accent : TEXT_MUTED, false);
            if (lmbClick && upHov && this.profilesScroll > 0) this.profilesScroll--;
            if (lmbClick && dnHov && this.profilesScroll < profiles.size() - shown) this.profilesScroll++;
        }
    }

    // =========================================================================
    // Каталог всех 7 категорий, модулей и их настроек
    // =========================================================================

    private void buildCatalog() {
        columns.clear();
        columns.add(buildCombatCategory());
        columns.add(buildElytraCategory());
        columns.add(buildMovementCategory());
        columns.add(buildFluidCategory());
        columns.add(buildDefenseCategory());
        columns.add(buildVisualCategory());
        columns.add(buildOtherCategory());
    }

    private static boolean isRiskyBlocked() {
        return ModConfig.antiMovedWronglyEnabled;
    }

    private CategoryCol buildCombatCategory() {
        CategoryCol c = new CategoryCol("Бой");

        ModuleEntry aura = c.add("killaura", "KillAura", "Автоатака с RotationManager, MoveFix, GCD и проверкой стен (клавиша или .aura).",
                () -> false, () -> ModConfig.auraEnabled, () -> { ModConfig.auraEnabled = !ModConfig.auraEnabled; if (!ModConfig.auraEnabled) KillAura.reset(); });
        aura.slider("Дистанция", 10, 60, () -> ModConfig.auraRangeTenths, v -> ModConfig.auraRangeTenths = v,
                v -> String.format("Дист.: %.1f бл.", v / 10.0), "Дальность атаки (для GrimAC держите <= 3.0 бл.).");
        aura.slider("Заряд удара", 0, 100, () -> ModConfig.auraDelayPercent, v -> ModConfig.auraDelayPercent = v,
                v -> "Заряд: " + v + "%", "Минимальный заряд атаки перед ударом (рекомендуется 92%).");
        String[] targetNames = {"Игроки+Мобы", "Игроки", "Мобы", "Все"};
        aura.cycle(() -> "Цели: " + targetNames[ModConfig.clamp(ModConfig.auraTargetMode, 0, 3)],
                () -> ModConfig.auraTargetMode = (ModConfig.auraTargetMode + 1) % 4, "Кого атакует KillAura.");
        String[] sortNames = {"Ближайший", "Мин. ХП", "По прицелу"};
        aura.cycle(() -> "Сорт.: " + sortNames[ModConfig.clamp(ModConfig.auraSortMode, 0, 2)],
                () -> ModConfig.auraSortMode = (ModConfig.auraSortMode + 1) % 3, "Приоритет выбора цели.");
        aura.slider("Макс. целей", 1, 5, () -> ModConfig.auraMaxTargets, v -> ModConfig.auraMaxTargets = v,
                v -> "Целей: " + v, "Сколько врагов атаковать за 1 удар (1 — строго GrimAC, 2–5 — мультиатака как в Meteor).");
        aura.slider("FOV угла", 30, 360, () -> ModConfig.auraFov, v -> ModConfig.auraFov = v,
                v -> v >= 360 ? "FOV: 360°" : "FOV: " + v + "°", "Максимальный угол обзора поиска целей (чтобы не дёргало за спину).");
        aura.slider("Сквозь стены", 0, 45, () -> ModConfig.auraWallRangeTenths, v -> ModConfig.auraWallRangeTenths = v,
                v -> v == 0 ? "Стены: выкл" : String.format("Стены: %.1f бл.", v / 10.0), "Отдельная дистанция атаки сквозь стены (0 = выкл, безопасно для GrimAC).");
        String[] rotNames = {"Silent", "Hold", "Выкл", "На удар"};
        aura.cycle(() -> "Поворот: " + rotNames[ModConfig.clamp(ModConfig.auraRotateMode, 0, 3)],
                () -> ModConfig.auraRotateMode = (ModConfig.auraRotateMode + 1) % 4, "Silent / Hold / Выкл / На удар (OnHit — поворот только в тик атаки).");
        String[] swapNames = {"Выкл", "С оружием", "Обычный", "Silent"};
        aura.cycle(() -> "Оружие: " + swapNames[ModConfig.clamp(ModConfig.auraSwapMode, 0, 3)],
                () -> ModConfig.auraSwapMode = (ModConfig.auraSwapMode + 1) % 4, "Автовыбор оружия из хотбара.");
        String[] sprintNames = {"Выкл", "W-tap"};
        aura.cycle(() -> "Стоп спринт: " + sprintNames[ModConfig.clamp(ModConfig.auraSprintMode, 0, 1)],
                () -> ModConfig.auraSprintMode = (ModConfig.auraSprintMode + 1) % 2, "Мягкий сброс спринта через SprintController.");
        String[] shieldNames = {"Обычный", "Игнор", "Ломать"};
        aura.cycle(() -> "Щит цели: " + shieldNames[ModConfig.clamp(ModConfig.auraShieldMode, 0, 2)],
                () -> ModConfig.auraShieldMode = (ModConfig.auraShieldMode + 1) % 3, "Поведение против игрока с поднятым щитом (Ломать — скрытый свап на топор).");
        aura.toggle("Без нейтралов", () -> ModConfig.auraIgnorePassive, () -> ModConfig.auraIgnorePassive = !ModConfig.auraIgnorePassive,
                "Не бить Эндерменов, Пиглинов, Зомби-пиглинов, Волков и NeutralMob без агрессии на вас.");
        aura.toggle("Без питомцев", () -> ModConfig.auraIgnoreTamed, () -> ModConfig.auraIgnoreTamed = !ModConfig.auraIgnoreTamed,
                "Не атаковать приручённых животных (OwnableEntity).");
        aura.toggle("Без имён", () -> ModConfig.auraIgnoreNamed, () -> ModConfig.auraIgnoreNamed = !ModConfig.auraIgnoreNamed,
                "Не атаковать мобов с биркой (CustomName).");
        aura.toggle("Без детёнышей", () -> ModConfig.auraIgnoreBabies, () -> ModConfig.auraIgnoreBabies = !ModConfig.auraIgnoreBabies,
                "Игнорировать детёнышей мобов и животных.");
        aura.toggle("Без невидимых", () -> ModConfig.auraIgnoreInvisible, () -> ModConfig.auraIgnoreInvisible = !ModConfig.auraIgnoreInvisible,
                "Не атаковать невидимых игроков и мобов.");
        aura.toggle("Auto-Unblock", () -> ModConfig.auraAutoUnblock, () -> ModConfig.auraAutoUnblock = !ModConfig.auraAutoUnblock,
                "Опускать собственный щит на тик удара, чтобы атака проходила в 26.3.");
        aura.toggle("Пауза Элитры", () -> ModConfig.auraPauseElytra, () -> ModConfig.auraPauseElytra = !ModConfig.auraPauseElytra,
                "Не атаковать во время полёта на элитрах.");
        aura.toggle("Пауза в GUI", () -> ModConfig.auraPauseGui, () -> ModConfig.auraPauseGui = !ModConfig.auraPauseGui,
                "Не атаковать, пока открыт инвентарь или сундук.");
        aura.toggle("StanceAbuse", () -> ModConfig.auraStanceAbuse, () -> ModConfig.auraStanceAbuse = !ModConfig.auraStanceAbuse,
                "Проверять альтернативные высоты глаз для лучшего доставания.");
        aura.toggle("Multitask", () -> ModConfig.auraMultitask, () -> ModConfig.auraMultitask = !ModConfig.auraMultitask,
                "Разрешить бить во время использования предмета в левой руке.");
        aura.toggle("Взмах", () -> ModConfig.auraSwing, () -> ModConfig.auraSwing = !ModConfig.auraSwing,
                "Отправлять анимацию взмаха рукой.");
        aura.toggle("TPS-синк", () -> ModConfig.auraTpsSync, () -> ModConfig.auraTpsSync = !ModConfig.auraTpsSync,
                "Синхронизировать заряд удара с реальным TPS сервера (TickManager).");
        aura.toggle("Smart Crits", () -> ModConfig.auraSmartCrits, () -> ModConfig.auraSmartCrits = !ModConfig.auraSmartCrits,
                "Если вы уже в прыжке — ждёт начала падения для гарантированного критического удара.");
        aura.toggle("Lead Aim", () -> ModConfig.rotLeadAim, () -> ModConfig.rotLeadAim = !ModConfig.rotLeadAim,
                "Упреждение скорости цели на 1 тик вперёд (меньше промахов на стрейфах).");
        aura.toggle("Deadzone", () -> ModConfig.rotDeadzone, () -> ModConfig.rotDeadzone = !ModConfig.rotDeadzone,
                "Не дёргать камеру лишними микроповоротами, если серверный луч уже в хитбоксе цели.");
        aura.toggle("Голова F5", () -> ModConfig.rotVisualSync, () -> ModConfig.rotVisualSync = !ModConfig.rotVisualSync,
                "Визуально синхронизировать поворот головы/тела в 3-м лице (F5) с RotationManager.");
        aura.toggle("Гуманиз. рот.", () -> ModConfig.rotHumanizeEnabled, () -> ModConfig.rotHumanizeEnabled = !ModConfig.rotHumanizeEnabled,
                "Плавное нелинейное сглаживание и анти-паттерн дельт в RotationManager.");
        aura.slider("Скор. рот.", 15, 90, () -> ModConfig.rotSmoothSpeed, v -> ModConfig.rotSmoothSpeed = v,
                v -> "Скор. рот.: " + v + "°", "Максимальный шаг гуманизированного поворота за тик.");

        ModuleEntry ca = c.add("crystalaura", "CrystalAura", "Гибридная кристаллаура (Nami + Shoreline + BepHax): точный урон, StrictDirection и NoSelfPop (кл. / .ca).",
                () -> false, () -> ModConfig.crystalAuraEnabled, () -> { ModConfig.crystalAuraEnabled = !ModConfig.crystalAuraEnabled; if (!ModConfig.crystalAuraEnabled) CrystalAura.reset(); });
        ca.toggle("Ставить", () -> ModConfig.crystalDoPlace, () -> ModConfig.crystalDoPlace = !ModConfig.crystalDoPlace, "Автоматически ставить кристаллы.");
        ca.toggle("Взрывать", () -> ModConfig.crystalDoBreak, () -> ModConfig.crystalDoBreak = !ModConfig.crystalDoBreak, "Автоматически взрывать кристаллы.");
        ca.slider("Дальн. станд.", 20, 60, () -> ModConfig.crystalPlaceRangeTenths, v -> ModConfig.crystalPlaceRangeTenths = v,
                v -> String.format("Ставить: %.1f бл.", v / 10.0), "Дальность установки кристаллов (для GrimAC держите <= 4.4 бл.).");
        ca.slider("Дальн. взрыва", 20, 60, () -> ModConfig.crystalBreakRangeTenths, v -> ModConfig.crystalBreakRangeTenths = v,
                v -> String.format("Взрыв: %.1f бл.", v / 10.0), "Дальность атаки кристалла (для GrimAC держите <= 3.0 бл.).");
        ca.slider("Мин. урон", 1, 36, () -> ModConfig.crystalMinDmg, v -> ModConfig.crystalMinDmg = v,
                v -> "Мин. урон: " + v, "Минимальный урон по врагу.");
        ca.slider("Макс. себе", 1, 36, () -> ModConfig.crystalMaxSelfDmg, v -> ModConfig.crystalMaxSelfDmg = v,
                v -> "Макс. себе: " + v, "Максимальный допустимый урон по себе.");
        ca.toggle("NoSelfPop", () -> ModConfig.crystalNoSelfPop, () -> ModConfig.crystalNoSelfPop = !ModConfig.crystalNoSelfPop,
                "Защита от самоподрыва / слива тотема.");
        ca.toggle("FacePlace", () -> ModConfig.crystalFacePlace, () -> ModConfig.crystalFacePlace = !ModConfig.crystalFacePlace,
                "Снижать порог урона до 2.0, когда у врага мало ХП.");
        ca.slider("FacePlace ХП", 2, 20, () -> ModConfig.crystalFacePlaceHp, v -> ModConfig.crystalFacePlaceHp = v,
                v -> "FP ХП: <=" + v, "Здоровье цели для включения FacePlace.");
        ca.slider("Задерж. уст.", 0, 10, () -> ModConfig.crystalPlaceDelay, v -> ModConfig.crystalPlaceDelay = v,
                v -> "КД уст.: " + v + "т", "Пауза в тиках между установками.");
        ca.slider("Задерж. взр.", 0, 10, () -> ModConfig.crystalBreakDelay, v -> ModConfig.crystalBreakDelay = v,
                v -> "КД взр.: " + v + "т", "Пауза в тиках между взрывами.");
        ca.slider("Inhibit", 1, 15, () -> ModConfig.crystalInhibitTicks, v -> ModConfig.crystalInhibitTicks = v,
                v -> "Inhibit: " + v + "т", "Не бить один и тот же кристалл повторно N тиков.");
        ca.toggle("Повороты", () -> ModConfig.crystalRotate, () -> ModConfig.crystalRotate = !ModConfig.crystalRotate, "Серверные повороты через RotationManager.");
        ca.toggle("StrictDir", () -> ModConfig.crystalStrictDirection, () -> ModConfig.crystalStrictDirection = !ModConfig.crystalStrictDirection, "Выбор видимой грани под GrimAC.");
        ca.toggle("AutoSwap", () -> ModConfig.crystalAutoSwap, () -> ModConfig.crystalAutoSwap = !ModConfig.crystalAutoSwap, "Скрытый свап на кристалл из хотбара.");
        ca.toggle("AntiWeak", () -> ModConfig.crystalAntiWeak, () -> ModConfig.crystalAntiWeak = !ModConfig.crystalAntiWeak, "Свап на оружие при эффекте Слабости.");
        ca.toggle("Multitask", () -> ModConfig.crystalMultitask, () -> ModConfig.crystalMultitask = !ModConfig.crystalMultitask, "Разрешить ставить/взрывать кристаллы во время использования предмета.");
        ca.toggle("Взмах", () -> ModConfig.crystalSwing, () -> ModConfig.crystalSwing = !ModConfig.crystalSwing, "Отправлять анимацию взмаха рукой.");
        ca.toggle("InstantBreak", () -> ModConfig.crystalInstantBreak, () -> ModConfig.crystalInstantBreak = !ModConfig.crystalInstantBreak,
                "Мгновенно взрывать кристалл прямо по пакету его спавна (и ставить по слому блока).");
        ca.slider("Extrapolate", 0, 4, () -> ModConfig.crystalExtrapolateTicks, v -> ModConfig.crystalExtrapolateTicks = v,
                v -> "Прогноз: " + v + "т", "Прогноз движения врага на 0–4 тика вперёд при расчёте урона.");
        ca.toggle("BasePlace", () -> ModConfig.crystalBasePlace, () -> ModConfig.crystalBasePlace = !ModConfig.crystalBasePlace,
                "Подставлять обсидиан рядом с врагом, если нет готовой опоры под кристалл.");
        ca.toggle("MineIgnore", () -> ModConfig.crystalMineIgnore, () -> ModConfig.crystalMineIgnore = !ModConfig.crystalMineIgnore,
                "Считать доламываемые SpeedMine / чужие блоки прозрачными при расчёте урона.");
        ca.slider("DamageRatio", 0, 30, () -> ModConfig.crystalMinRatioTenths, v -> ModConfig.crystalMinRatioTenths = v,
                v -> v == 0 ? "Ratio: выкл" : String.format("Ratio: %.1fx", v / 10.0), "Минимальное отношение урона врагу к урону по себе.");
        ca.toggle("NoFriendPop", () -> ModConfig.crystalNoFriendPop, () -> ModConfig.crystalNoFriendPop = !ModConfig.crystalNoFriendPop,
                "Защита друзей от сплеша кристаллов (не ставить/взрывать, если заденет друга).");
        ca.slider("ArmorBreak %", 0, 30, () -> ModConfig.crystalArmorBreakPct, v -> ModConfig.crystalArmorBreakPct = v,
                v -> v == 0 ? "ArmorFP: выкл" : "ArmorFP: <=" + v + "%", "Авто-FacePlace (мин. урон 2.0), если любая часть брони цели ниже % прочности.");
        ca.toggle("Sequential", () -> ModConfig.crystalSequential, () -> ModConfig.crystalSequential = !ModConfig.crystalSequential,
                "Мгновенно переставлять новый кристалл сразу после взрыва старого в тот же тик.");

        ModuleEntry sur = c.add("surround", "Surround", "Обстройка ног (Mio FeetPlace): Sequential Pre-Replace, сбивание кристаллов, Extend и DoubleHeight (.surround).",
                () -> false, () -> ModConfig.surroundEnabled, Surround::toggle);
        sur.toggle("Автоцентр", () -> ModConfig.surroundAutoCenter, () -> ModConfig.surroundAutoCenter = !ModConfig.surroundAutoCenter,
                "Центрироваться в середине блока при включении.");
        sur.toggle("Выкл. прыжок", () -> ModConfig.surroundAutoDisableJump, () -> ModConfig.surroundAutoDisableJump = !ModConfig.surroundAutoDisableJump,
                "Автоматически выключаться при прыжке вверх.");
        sur.toggle("Повороты", () -> ModConfig.surroundRotate, () -> ModConfig.surroundRotate = !ModConfig.surroundRotate,
                "Поворачивать серверный взгляд на ставимый блок.");
        sur.toggle("Extend", () -> ModConfig.surroundExtend, () -> ModConfig.surroundExtend = !ModConfig.surroundExtend,
                "Расширять обстройку на весь реальный хитбокс игрока, если вы на стыке блоков.");
        sur.toggle("Бить крист.", () -> ModConfig.surroundBreakCrystals, () -> ModConfig.surroundBreakCrystals = !ModConfig.surroundBreakCrystals,
                "Сбивать кристаллы, мешающие постановке обсидиана (с защитой NoSelfPop).");
        sur.toggle("Sequential", () -> ModConfig.surroundSequential, () -> ModConfig.surroundSequential = !ModConfig.surroundSequential,
                "Мгновенно восстанавливать сломанную стену в тот же тик по пакету обновления блока.");
        sur.toggle("DoubleHeight", () -> ModConfig.surroundDoubleHeight, () -> ModConfig.surroundDoubleHeight = !ModConfig.surroundDoubleHeight,
                "Достраивать второй ряд обсидиана на уровне головы от FacePlace.");

        ModuleEntry blk = c.add("blocker", "Blocker", "Защита ломаемого surround и потолка (Anti-City + Anti-CEV) по прогрессу копания врагов (.blocker).",
                () -> false, () -> ModConfig.blockerEnabled, Blocker::toggle);
        blk.toggle("Стены (City)", () -> ModConfig.blockerSurround, () -> ModConfig.blockerSurround = !ModConfig.blockerSurround,
                "Ставить внешний обсидиан при копании вашего surround.");
        blk.toggle("Лицо (Face)", () -> ModConfig.blockerFace, () -> ModConfig.blockerFace = !ModConfig.blockerFace,
                "Ставить блок сверху над ломаемой стеной.");
        blk.toggle("Anti-CEV", () -> ModConfig.blockerAntiCev, () -> ModConfig.blockerAntiCev = !ModConfig.blockerAntiCev,
                "Ставить блок выше потолка, когда враг копает блок над вашей головой.");
        blk.slider("Порог трещ.", 1, 9, () -> ModConfig.blockerMinStage, v -> ModConfig.blockerMinStage = v,
                v -> "Стадия: " + v + "/9", "Стадия разрушения блока, на которой Blocker реагирует.");

        ModuleEntry tb = c.add("triggerbot", "TriggerBot", "Легитная автоатака строго по цели под прицелом без поворотов (LiquidBounce + Nurik / .trigger).",
                () -> false, () -> ModConfig.triggerBotEnabled, TriggerBot::toggle);
        tb.slider("Заряд удара", 50, 100, () -> ModConfig.triggerBotDelayPercent, v -> ModConfig.triggerBotDelayPercent = v,
                v -> "Заряд: " + v + "%", "Минимальный заряд оружия перед ударом.");
        String[] tbTargets = {"Игроки+Мобы", "Игроки", "Мобы", "Все"};
        tb.cycle(() -> "Цели: " + tbTargets[ModConfig.clamp(ModConfig.triggerBotTargetMode, 0, 3)],
                () -> ModConfig.triggerBotTargetMode = (ModConfig.triggerBotTargetMode + 1) % 4, "Кого атакует TriggerBot.");
        tb.toggle("Только криты", () -> ModConfig.triggerBotCritsOnly, () -> ModConfig.triggerBotCritsOnly = !ModConfig.triggerBotCritsOnly,
                "Бить только на спаде прыжка (критические удары).");
        tb.toggle("Только оружие", () -> ModConfig.triggerBotOnlyWeapon, () -> ModConfig.triggerBotOnlyWeapon = !ModConfig.triggerBotOnlyWeapon,
                "Срабатывать только с мечом/топором/булавой/трезубцем в руке.");
        tb.toggle("Multitask", () -> ModConfig.triggerBotMultitask, () -> ModConfig.triggerBotMultitask = !ModConfig.triggerBotMultitask,
                "Разрешить атаку во время использования предмета.");

        ModuleEntry ks = c.add("keepsprint", "KeepSprint", "Не гасит спринт и скорость бега до 60% при ударе по цели (LiquidBounce 26.3 / .keepsprint).",
                () -> false, () -> ModConfig.keepSprintEnabled, () -> {
                    ModConfig.keepSprintEnabled = !ModConfig.keepSprintEnabled;
                    if (!ModConfig.keepSprintEnabled) KeepSprint.reset();
                });
        ks.slider("Скорость", 60, 100, () -> ModConfig.keepSprintMotionPercent, v -> ModConfig.keepSprintMotionPercent = v,
                v -> "Скорость: " + v + "%", "Сохраняемая горизонтальная скорость при ударе (ваниль 60%).");
        ks.slider("При уроне", 60, 100, () -> ModConfig.keepSprintHurtPercent, v -> ModConfig.keepSprintHurtPercent = v,
                v -> "В бою: " + v + "%", "Сохраняемая скорость, когда вы сами получаете урон.");

        ModuleEntry nmc = c.add("nomisscooldown", "NoMissCooldown", "Убирает 10-тиковый штраф промаха (missTime) и/или отменяет взмах в воздух (LiquidBounce 26.3).",
                () -> false, () -> ModConfig.noMissCooldownEnabled, () -> ModConfig.noMissCooldownEnabled = !ModConfig.noMissCooldownEnabled);
        nmc.toggle("Без штрафа", () -> ModConfig.noMissRemoveDelay, () -> ModConfig.noMissRemoveDelay = !ModConfig.noMissRemoveDelay,
                "Убирает задержку 10 тиков при промахе ЛКМ.");
        nmc.toggle("Анти-промах", () -> ModConfig.noMissCancelAirSwing, () -> ModConfig.noMissCancelAirSwing = !ModConfig.noMissCancelAirSwing,
                "Отменяет взмах ЛКМ в воздух, если под прицелом нет цели/блока.");

        ModuleEntry sk = c.add("spearkill", "SpearKill", "Атака и разгон копьём 26.3 (KineticWeapon): рывок к цели под прицелом или SpearBoost (.spear).", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.spearKillEnabled, SpearKill::toggle);
        sk.slider("Дальность", 6, 120, () -> ModConfig.spearMaxRange, v -> ModConfig.spearMaxRange = v,
                v -> "Дист.: " + v + " бл.", "Максимальная дистанция поиска цели для рывка копьём.");
        sk.slider("Скорость", 20, 100, () -> ModConfig.spearMaxSpeedTenths, v -> ModConfig.spearMaxSpeedTenths = v,
                v -> String.format("Скор.: %.1f", v / 10.0), "Максимальная скорость рывка копьём за тик.");
        sk.toggle("SpearBoost", () -> ModConfig.spearBoostMode, () -> ModConfig.spearBoostMode = !ModConfig.spearBoostMode,
                "ВКЛ — ускорение по взгляду вместо телепорт-рывка туда-обратно.");

        ModuleEntry aa = c.add("anchoraura", "AnchorAura", "Автоустановка, зарядка светящимся камнем и подрыв якорей возрождения вне Незера (.anchor).", () -> false,
                () -> ModConfig.anchorAuraEnabled, AnchorAura::toggle);
        aa.slider("Дистанция", 25, 55, () -> ModConfig.anchorRangeTenths, v -> ModConfig.anchorRangeTenths = v,
                v -> String.format("Дист.: %.1f бл.", v / 10.0), "Дальность установки и подрыва якорей.");
        aa.slider("Мин. урон", 1, 36, () -> ModConfig.anchorMinDmg, v -> ModConfig.anchorMinDmg = v,
                v -> "Мин. урон: " + v, "Минимальный урон якоря по врагу.");
        aa.slider("Макс. себе", 1, 36, () -> ModConfig.anchorMaxSelfDmg, v -> ModConfig.anchorMaxSelfDmg = v,
                v -> "Макс. себе: " + v, "Максимальный допустимый урон себе.");
        aa.slider("Задержка", 0, 8, () -> ModConfig.anchorDelayTicks, v -> ModConfig.anchorDelayTicks = v,
                v -> "Пауза: " + v + "т", "Пауза в тиках между действиями AnchorAura.");
        aa.toggle("Повороты", () -> ModConfig.anchorRotate, () -> ModConfig.anchorRotate = !ModConfig.anchorRotate,
                "Серверные повороты на якорь через RotationManager.");
        aa.toggle("NoFriendPop", () -> ModConfig.anchorNoFriendPop, () -> ModConfig.anchorNoFriendPop = !ModConfig.anchorNoFriendPop,
                "Защита друзей от взрыва якоря возрождения.");
        aa.toggle("StrictDir", () -> ModConfig.anchorStrictDirection, () -> ModConfig.anchorStrictDirection = !ModConfig.anchorStrictDirection,
                "Выбор видимой грани якоря под GrimAC (работает и под потолком).");

        c.add("autotrap", "AutoTrap", "Автоматически застраивает ближайшего врага обсидианом (стены + крыша).", () -> false,
                () -> ModConfig.autoTrapEnabled, () -> ModConfig.autoTrapEnabled = !ModConfig.autoTrapEnabled);
        c.add("selftrap", "SelfTrap", "Автоматически закрывает вашу голову обсидианом сверху от кристаллов и булавы.", () -> false,
                () -> ModConfig.selfTrapEnabled, () -> ModConfig.selfTrapEnabled = !ModConfig.selfTrapEnabled);
        c.add("holefiller", "HoleFiller", "Автоматически заливает обсидианом свободные холки рядом с врагом.", () -> false,
                () -> ModConfig.holeFillerEnabled, () -> ModConfig.holeFillerEnabled = !ModConfig.holeFillerEnabled);
        c.add("antiphase", "AntiPhase", "Ставит блок/лестницу в ноги врага, пытающегося зафазиться в стену.", () -> false,
                () -> ModConfig.antiPhaseEnabled, () -> ModConfig.antiPhaseEnabled = !ModConfig.antiPhaseEnabled);
        c.add("antipearl", "AntiPearl", "Прогнозирует траекторию вражеского жемчуга и ставит обсидиан в точку прилёта.", () -> false,
                () -> ModConfig.antiPearlEnabled, () -> {
                    ModConfig.antiPearlEnabled = !ModConfig.antiPearlEnabled;
                    if (!ModConfig.antiPearlEnabled) TacticalTrap.reset();
                });

        ModuleEntry abr = c.add("autobow", "AutoBowRelease", "Автоматически отпускает тетиву лука на заданном натяжении + автовыстрел арбалета.", () -> false,
                () -> ModConfig.autoBowReleaseEnabled, () -> {
                    ModConfig.autoBowReleaseEnabled = !ModConfig.autoBowReleaseEnabled;
                    if (!ModConfig.autoBowReleaseEnabled) AutoBowRelease.reset();
                });
        abr.slider("Натяжение", 3, 20, () -> ModConfig.autoBowChargeTicks, v -> ModConfig.autoBowChargeTicks = v,
                v -> "Тиков: " + v, "Число тиков натяжения лука перед автовыстрелом.");
        abr.toggle("Арбалет", () -> ModConfig.autoBowCrossbow, () -> ModConfig.autoBowCrossbow = !ModConfig.autoBowCrossbow,
                "Автоматически выстреливать уже заряженный арбалет в руке.");

        ModuleEntry bt = c.add("backtrack", "Backtrack", "Задерживает входящие пакеты позиции цели в бою (LiquidBounce) для стабильных комбо под GrimAC.",
                () -> false, () -> ModConfig.backtrackEnabled, () -> {
                    ModConfig.backtrackEnabled = !ModConfig.backtrackEnabled;
                    if (!ModConfig.backtrackEnabled) Backtrack.reset(true);
                });
        bt.slider("Задержка мс", 20, 350, () -> ModConfig.backtrackDelayMs, v -> ModConfig.backtrackDelayMs = v,
                v -> "Задерж.: " + v + " мс", "Время удержания пакетов цели (рекомендуется 100–150 мс).");
        bt.slider("Дистанция", 20, 60, () -> ModConfig.backtrackRangeTenths, v -> ModConfig.backtrackRangeTenths = v,
                v -> String.format("Дист.: %.1f бл.", v / 10.0), "Максимальная дальность удержания цели.");
        bt.toggle("Только в бою", () -> ModConfig.backtrackAttackOnly, () -> ModConfig.backtrackAttackOnly = !ModConfig.backtrackAttackOnly,
                "ВКЛ — включается после удара по цели; ВЫКЛ — срабатывает по дистанции.");

        c.add("criticals", "Пакет-криты", "Критические удары 1.5x с места без прыжка.", () -> false,
                () -> ModConfig.packetCriticalsEnabled, () -> ModConfig.packetCriticalsEnabled = !ModConfig.packetCriticalsEnabled);
        ModuleEntry skb = c.add("superkb", "Супер-откид", "Усиленный откид с каждого удара (поддерживает легитный W-tap для GrimAC и пакетный режим).", () -> false,
                () -> ModConfig.superKnockbackEnabled, () -> ModConfig.superKnockbackEnabled = !ModConfig.superKnockbackEnabled);
        skb.toggle("Легит W-tap", () -> ModConfig.superKbLegit, () -> ModConfig.superKbLegit = !ModConfig.superKbLegit,
                "ВКЛ — легитная пауза спринта (для GrimAC); ВЫКЛ — пакетный STOP/START спринта.");

        ModuleEntry mace = c.add("macesmash", "Удар булавой", "Пакетный скачок вверх + автосвап на булаву при пикировании с элитр/падении.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.maceSmashEnabled, () -> ModConfig.maceSmashEnabled = !ModConfig.maceSmashEnabled);
        mace.slider("Высота", 5, 19, () -> ModConfig.maceSmashHeight, v -> ModConfig.maceSmashHeight = v,
                v -> "Высота: " + v + " бл.", "Высота виртуального падения булавой.");
        mace.toggle("Элитры-свап", () -> ModConfig.maceElytraSwap, () -> ModConfig.maceElytraSwap = !ModConfig.maceElytraSwap,
                "Скрыто подставлять булаву из хотбара при атаке в падении или полёте на элитрах.");

        ModuleEntry tpHit = c.add("tphit", "TP-Hit", "Удар по врагам и клик по рычагам/дверям до 16 блоков за 1 тик.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.tpHitEnabled, () -> ModConfig.tpHitEnabled = !ModConfig.tpHitEnabled);
        tpHit.slider("Дальность", 5, 16, () -> ModConfig.tpHitRange, v -> ModConfig.tpHitRange = v,
                v -> "Дальность: " + v + " бл.", "Максимальная дистанция TP-Hit.");

        ModuleEntry bomb = c.add("bowbomb", "Bow/Pearl Bomb", "Пакетный рывок при выстреле из лука/трезубца или броске жемчуга.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.bowPearlBombEnabled, () -> ModConfig.bowPearlBombEnabled = !ModConfig.bowPearlBombEnabled);
        bomb.slider("Сила", 1, 10, () -> ModConfig.bowPearlBombPower, v -> ModConfig.bowPearlBombPower = v,
                v -> "Сила: " + v + "/10", "Мощность импульса стрелы / жемчуга.");

        c.add("shieldbreaker", "Ломатель щитов", "Скрыто подставляет топор против врага со щитом.", () -> false,
                () -> ModConfig.shieldBreakerEnabled, () -> ModConfig.shieldBreakerEnabled = !ModConfig.shieldBreakerEnabled);
        c.add("breachswap", "Свап на удар", "Скрыто подставляет булаву с Пробиванием или меч с Огнём.", () -> false,
                () -> ModConfig.breachSwapEnabled, () -> ModConfig.breachSwapEnabled = !ModConfig.breachSwapEnabled);
        c.add("autolooting", "Авто-добыча", "Скрыто подставляет меч с Добычей при добивании мобов.", () -> false,
                () -> ModConfig.autoLootingEnabled, () -> ModConfig.autoLootingEnabled = !ModConfig.autoLootingEnabled);
        c.add("blink", "Блинк (Blink)", "Замораживает пакеты движения до выключения (.blink).", ConfigScreen::isRiskyBlocked,
                () -> BlinkState.active, () -> BlinkState.toggle(Minecraft.getInstance().player));
        return c;
    }

    private CategoryCol buildElytraCategory() {
        CategoryCol c = new CategoryCol("Элитры");
        c.add("autodeploy", "Автораскрытие", "Раскрывает элитры в последний момент перед землёй.", () -> false,
                () -> ModConfig.autoDeployEnabled, () -> ModConfig.autoDeployEnabled = !ModConfig.autoDeployEnabled);
        c.add("autoelytraswap", "Авто-броня", "Надевает элитры в прыжке и возвращает нагрудник при приземлении.", () -> false,
                () -> ModConfig.autoElytraSwapEnabled, () -> ModConfig.autoElytraSwapEnabled = !ModConfig.autoElytraSwapEnabled);
        ModuleEntry er = c.add("elytrareplace", "Замена элитр", "Автоматически меняет изношенные элитры на целые из инвентаря прямо в полёте.", () -> false,
                () -> ModConfig.elytraReplaceEnabled, () -> {
                    ModConfig.elytraReplaceEnabled = !ModConfig.elytraReplaceEnabled;
                    if (!ModConfig.elytraReplaceEnabled) ElytraReplace.reset();
                });
        er.slider("Порог прочн.", 2, 100, () -> ModConfig.elytraReplaceDurability, v -> ModConfig.elytraReplaceDurability = v,
                v -> "Ост.: <=" + v, "Остаток прочности элитр, при котором они заменяются на новые.");
        c.add("autoboost", "Авто-ракета", "Запускает фейерверк из руки при падении скорости.", () -> false,
                () -> ModConfig.autoBoostEnabled, () -> ModConfig.autoBoostEnabled = !ModConfig.autoBoostEnabled);
        c.add("pitch40", "Pitch40", "Бесконечный полёт без ракет (+38° / -42°). Зажмите Shift для снижения.", () -> false,
                () -> ModConfig.elytraPitchEnabled, () -> ModConfig.elytraPitchEnabled = !ModConfig.elytraPitchEnabled);

        ModuleEntry fw = c.add("fireworkspeed", "Ракеты", "Своя скорость фейерверков (5–100 бл/с или без лимита).", () -> false,
                () -> ModConfig.uncapFireworkSpeed, () -> ModConfig.uncapFireworkSpeed = !ModConfig.uncapFireworkSpeed);
        fw.sliderDynamic("Скорость", ModConfig.MIN_FIREWORK_BPS,
                () -> ModConfig.antiMovedWronglyEnabled ? ModConfig.SAFE_MAX_FIREWORK_BPS : ModConfig.MAX_FIREWORK_BPS,
                () -> ModConfig.maxFireworkSpeedBps <= 0 ? ModConfig.MAX_FIREWORK_BPS : ModConfig.maxFireworkSpeedBps,
                v -> ModConfig.maxFireworkSpeedBps = v,
                v -> "Скорость: " + v + " бл/с", "Целевая скорость полёта на фейерверке.");

        ModuleEntry re = c.add("rocketextender", "RocketExtender", "Продлевает полёт одной ракеты удержанием ping-пакетов (Open-Zio / .rocket).", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.rocketExtenderEnabled, RocketExtender::toggle);
        re.slider("Таймаут с", 3, 55, () -> ModConfig.rocketExtenderTimeoutSec, v -> ModConfig.rocketExtenderTimeoutSec = v,
                v -> "Лимит: " + v + "с", "Максимальное время продления одной ракеты.");
        re.toggle("Держать без эл.", () -> ModConfig.rocketExtenderHold, () -> ModConfig.rocketExtenderHold = !ModConfig.rocketExtenderHold,
                "Не сбрасывать продление при кратком выходе из полёта.");

        c.add("elytrarecast", "ElytraRecast", "Моментально перезапускает элитры при касании земли, если зажат пробел (LiquidBounce 26.3).", () -> false,
                () -> ModConfig.elytraRecastEnabled, () -> ModConfig.elytraRecastEnabled = !ModConfig.elytraRecastEnabled);

        c.add("nokinetic", "Анти-удар стен", "Гасит скорость перед столкновением со стеной.", () -> false,
                () -> ModConfig.noKineticDamageEnabled, () -> ModConfig.noKineticDamageEnabled = !ModConfig.noKineticDamageEnabled);
        c.add("elytrabounce", "Элитры-прыжки", "Разгон на элитрах под скрытым углом по удержанию пробела.", () -> false,
                () -> ModConfig.elytraBounceEnabled, () -> ModConfig.elytraBounceEnabled = !ModConfig.elytraBounceEnabled);

        ModuleEntry lava = c.add("lavaspoof", "Взлёт в лаве", "Пакетный VClip-взлёт из глубины лавы.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.lavaSpoofEnabled, () -> ModConfig.lavaSpoofEnabled = !ModConfig.lavaSpoofEnabled);
        lava.cycle(() -> "Задержка: " + ModConfig.holdTicks + "т", ModConfig::cycleHoldTicks,
                "Время удержания позиции в воздухе при спуфе.");

        c.add("surfacetakeoff", "С воды/лавы", "Взлёт с поверхности воды/лавы по ПКМ фейерверком.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.surfaceTakeoffEnabled, () -> ModConfig.surfaceTakeoffEnabled = !ModConfig.surfaceTakeoffEnabled);
        c.add("airbrake", "Тормоз (Shift)", "Плавное зависание в воздухе при зажатии Shift.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.airBrakeEnabled, () -> ModConfig.airBrakeEnabled = !ModConfig.airBrakeEnabled);

        ModuleEntry ctrl = c.add("elytracontrol", "Контроль полёта", "Свободный полёт WASD + Пробел/Shift без ракет.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.elytraControlEnabled, () -> ModConfig.elytraControlEnabled = !ModConfig.elytraControlEnabled);
        ctrl.slider("Скорость", 10, 60, () -> ModConfig.elytraControlSpeedBps, v -> ModConfig.elytraControlSpeedBps = v,
                v -> "Полёт: " + v + " бл/с", "Скорость свободного полёта.");
        return c;
    }

    private CategoryCol buildMovementCategory() {
        CategoryCol c = new CategoryCol("Движ.");
        c.add("alwayssprint", "Всегда спринт", "Ванильный автоспринт через KeyboardInput (как реальный Ctrl — без откатов на GrimAC).", () -> false,
                () -> ModConfig.alwaysSprintEnabled, () -> ModConfig.alwaysSprintEnabled = !ModConfig.alwaysSprintEnabled);
        c.add("nojumpdelay", "Прыжок без кд", "Убирает паузу между прыжками при удержании пробела.", () -> false,
                () -> ModConfig.noJumpDelayEnabled, () -> ModConfig.noJumpDelayEnabled = !ModConfig.noJumpDelayEnabled);
        ModuleEntry sw = c.add("safewalk", "SafeWalk", "Не даёт упасть с края блока (обычный или легитный авто-Shift для GrimAC).", () -> false,
                () -> ModConfig.safeWalkEnabled, () -> ModConfig.safeWalkEnabled = !ModConfig.safeWalkEnabled);
        sw.toggle("Авто-Shift (Grim)", () -> ModConfig.safeWalkLegitShift, () -> ModConfig.safeWalkLegitShift = !ModConfig.safeWalkLegitShift,
                "ВКЛ — зажимает настоящий Shift на краю блока (обход GrimAC); ВЫКЛ — классический SafeWalk.");
        c.add("grimscaffold", "GrimScaffold", "Подставка блоков под ноги с поворотами RotationManager и реальным sequence.", () -> false,
                () -> ModConfig.grimScaffoldEnabled, () -> ModConfig.grimScaffoldEnabled = !ModConfig.grimScaffoldEnabled);
        c.add("grimairplace", "GrimAirPlace", "Установка блоков в воздухе по ПКМ на серверах GrimAC.", () -> false,
                () -> ModConfig.grimAirPlaceEnabled, () -> ModConfig.grimAirPlaceEnabled = !ModConfig.grimAirPlaceEnabled);

        c.add("snaptap", "SnapTap (SOCD)", "При одновременном нажатии A+D или W+S приоритет у последней клавиши (мгновенный стрейф, 100% легит).", () -> false,
                () -> ModConfig.snapTapEnabled, () -> {
                    ModConfig.snapTapEnabled = !ModConfig.snapTapEnabled;
                    if (!ModConfig.snapTapEnabled) SnapTap.reset();
                });

        ModuleEntry wh = c.add("windhop", "WindHop", "Авто-прыжок и рывок Зарядом ветра при удержании пробела (LiquidBounce + Nurik / .windhop).", () -> false,
                () -> ModConfig.windHopEnabled, AutoWindCharge::toggle);
        wh.toggle("Гориз. рывок", () -> ModConfig.windHopHorizontal, () -> ModConfig.windHopHorizontal = !ModConfig.windHopHorizontal,
                "На спринте бросать заряд назад-вниз для дальнего рывка вперёд.");
        wh.slider("Угол броска", 55, 90, () -> ModConfig.windHopPitch, v -> ModConfig.windHopPitch = v,
                v -> "Угол: " + v + "°", "Угол наклона камеры для горизонтального рывка.");

        ModuleEntry hs = c.add("holesnap", "HoleSnap", "Быстрый затяг в ближайшую безопасную холку 1×1 (Open-Zio / .holesnap).", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.holeSnapEnabled, HoleSnap::toggle);
        hs.slider("Радиус", 2, 8, () -> ModConfig.holeSnapRange, v -> ModConfig.holeSnapRange = v,
                v -> "Радиус: " + v + " бл.", "Максимальная дистанция поиска безопасной холки.");
        hs.toggle("Автовыкл.", () -> ModConfig.holeSnapAutoDisable, () -> ModConfig.holeSnapAutoDisable = !ModConfig.holeSnapAutoDisable,
                "Автоматически выключаться после попадания в центр холки.");
        c.add("guimove", "Gui Move", "Ходьба и прыжки в открытом инвентаре (автопауза при вводе текста и перетаскивании в GrimAC).", () -> false,
                () -> ModConfig.guiMoveEnabled, () -> ModConfig.guiMoveEnabled = !ModConfig.guiMoveEnabled);

        ModuleEntry step = c.add("step", "Авто-шаг (Step)", "Плавный заход на блоки без прыжка.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.stepEnabled, () -> ModConfig.stepEnabled = !ModConfig.stepEnabled);
        step.slider("Высота шага", 10, 20, () -> ModConfig.stepHeightTenths, v -> ModConfig.stepHeightTenths = v,
                v -> String.format("Шаг: %.1f бл.", v / 10.0), "Высота автоматического шага.");

        ModuleEntry hj = c.add("highjump", "Высокий прыжок", "Увеличивает высоту обычного прыжка.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.highJumpEnabled, () -> ModConfig.highJumpEnabled = !ModConfig.highJumpEnabled);
        hj.slider("Множитель", 100, 250, () -> ModConfig.highJumpPercent, v -> ModConfig.highJumpPercent = v,
                v -> String.format("Прыжок: %.2fx", v / 100.0), "Высота прыжка.");

        c.add("fastsneak", "Быстр. присед", "Движение на Shift со скоростью ходьбы.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.fastSneakEnabled, () -> ModConfig.fastSneakEnabled = !ModConfig.fastSneakEnabled);
        c.add("fastclimb", "Быстр. лестницы", "Ускоренный подъём и зависание на лестницах.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.fastClimbEnabled, () -> ModConfig.fastClimbEnabled = !ModConfig.fastClimbEnabled);
        c.add("airstrafe", "Контр. воздуха", "Мгновенный разворот и остановка в прыжке (AirStrafe).", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.airStrafeEnabled, () -> ModConfig.airStrafeEnabled = !ModConfig.airStrafeEnabled);
        c.add("spider", "Паук (стены)", "Подъём по вертикальным стенам.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.spiderEnabled, () -> ModConfig.spiderEnabled = !ModConfig.spiderEnabled);
        c.add("reversestep", "Быстр. спуск", "Притягивание к земле при сходе со ступенек.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.reverseStepEnabled, () -> ModConfig.reverseStepEnabled = !ModConfig.reverseStepEnabled);
        c.add("airfreeze", "Air Freeze", "Зависание в воздухе заморозкой пакетов (.freeze).", ConfigScreen::isRiskyBlocked,
                () -> AirFreezeState.active, () -> AirFreezeState.toggle(Minecraft.getInstance().player));
        return c;
    }

    private CategoryCol buildFluidCategory() {
        CategoryCol c = new CategoryCol("Вода");
        c.add("fastswim", "Быстр. плавание", "Ванильный вход в позу плавания в воде через sprint-ввод (без спуфа и триггеров GrimAC).", () -> false,
                () -> ModConfig.autoFastSwimEnabled, () -> ModConfig.autoFastSwimEnabled = !ModConfig.autoFastSwimEnabled);
        c.add("fastsink", "Быстр. погруж.", "Быстрое погружение в воде и лаве на Shift.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.fastSinkEnabled, () -> ModConfig.fastSinkEnabled = !ModConfig.fastSinkEnabled);
        c.add("jesus", "Ходьба по воде", "Ходьба по поверхности воды и лавы (Shift — нырнуть).", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.jesusEnabled, () -> ModConfig.jesusEnabled = !ModConfig.jesusEnabled);
        c.add("nofluidpush", "Нет течения", "Отключает снос потоками воды и лавы.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.noFluidPushEnabled, () -> ModConfig.noFluidPushEnabled = !ModConfig.noFluidPushEnabled);

        ModuleEntry fs = c.add("fluidspeed", "Скор. жидкостей", "Ускоряет плавание в воде и лаве.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.fluidSpeedEnabled, () -> ModConfig.fluidSpeedEnabled = !ModConfig.fluidSpeedEnabled);
        fs.slider("Множитель", 100, 300, () -> ModConfig.fluidSpeedPercent, v -> ModConfig.fluidSpeedPercent = v,
                v -> String.format("Скорость: %.1fx", v / 100.0), "Множитель скорости в жидкостях.");

        c.add("waterdip", "Тягун на суше", "Water-Dip Riptide: пакетный нырок в ближайшую воду при отпускании трезубца.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.waterDipRiptideEnabled, () -> ModConfig.waterDipRiptideEnabled = !ModConfig.waterDipRiptideEnabled);
        return c;
    }

    private CategoryCol buildDefenseCategory() {
        CategoryCol c = new CategoryCol("Защита");

        ModuleEntry totem = c.add("autototem", "AutoTotem", "AutoTotem v2: Lethal Crystal/Fall, TotemMaceDive, Mainhand Totem и Offhand Gapple/Crystal.", () -> false,
                () -> ModConfig.autoTotemEnabled, () -> ModConfig.autoTotemEnabled = !ModConfig.autoTotemEnabled);
        totem.slider("Порог ХП", 4, 20, () -> ModConfig.autoTotemHealth, v -> ModConfig.autoTotemHealth = v,
                v -> "Тотем ХП: <=" + v, "Ставить тотем при здоровье не выше порога.");
        String[] offModes = {"Тотем", "Гэппл (ПКМ)", "Гэппл", "Кристалл"};
        totem.cycle(() -> "Левая: " + offModes[ModConfig.clamp(ModConfig.autoTotemOffhandMode, 0, 3)],
                () -> ModConfig.autoTotemOffhandMode = (ModConfig.autoTotemOffhandMode + 1) % 4,
                "Предмет в левой руке при безопасном ХП (при угрозе мгновенно ставится тотем).");
        totem.toggle("Lethal Check", () -> ModConfig.autoTotemLethal, () -> ModConfig.autoTotemLethal = !ModConfig.autoTotemLethal,
                "Мгновенно ставить тотем при смертельном кристалле рядом или опасном падении.");
        totem.toggle("MaceDive", () -> ModConfig.autoTotemMaceDive, () -> ModConfig.autoTotemMaceDive = !ModConfig.autoTotemMaceDive,
                "Ставить тотем, если сверху на вас пикирует враг с булавой (LiquidBounce).");
        totem.toggle("Mainhand", () -> ModConfig.autoTotemMainhand, () -> ModConfig.autoTotemMainhand = !ModConfig.autoTotemMainhand,
                "Аварийно переключить хотбар на тотем в основной руке, если оффхэнд пуст.");
        totem.toggle("Crapple", () -> ModConfig.autoTotemCrapple, () -> ModConfig.autoTotemCrapple = !ModConfig.autoTotemCrapple,
                "Использовать обычное золотое яблоко при активном поглощении вместо чаренного.");
        totem.toggle("Grim-свап", () -> ModConfig.autoTotemStrict, () -> ModConfig.autoTotemStrict = !ModConfig.autoTotemStrict,
                "Использовать F-свап из хотбара и 1-кликовый SWAP с паузой спринта (для GrimAC).");

        ModuleEntry armor = c.add("autoarmor", "AutoArmor", "Автоподбор лучшей брони по чарам/прочности + BlastProt штаны + SaveArmor.", () -> false,
                () -> ModConfig.autoArmorEnabled, () -> {
                    ModConfig.autoArmorEnabled = !ModConfig.autoArmorEnabled;
                    if (!ModConfig.autoArmorEnabled) AutoArmor.reset();
                });
        String[] armorPrios = {"Защита", "Взрывоуст."};
        armor.cycle(() -> "Приор.: " + armorPrios[ModConfig.clamp(ModConfig.autoArmorPriorityMode, 0, 1)],
                () -> ModConfig.autoArmorPriorityMode = (ModConfig.autoArmorPriorityMode + 1) % 2,
                "Приоритетное зачарование брони.");
        armor.toggle("Штаны Взрыв.", () -> ModConfig.autoArmorBlastLeggings, () -> ModConfig.autoArmorBlastLeggings = !ModConfig.autoArmorBlastLeggings,
                "Предпочитать Взрывоустойчивость на поножах (стандарт для кристального PvP).");
        armor.toggle("ElytraPrio", () -> ModConfig.autoArmorElytraPriority, () -> ModConfig.autoArmorElytraPriority = !ModConfig.autoArmorElytraPriority,
                "Не снимать надетые элитры ради нагрудника.");
        armor.toggle("SaveArmor", () -> ModConfig.autoArmorSaveArmor, () -> ModConfig.autoArmorSaveArmor = !ModConfig.autoArmorSaveArmor,
                "Снимать/менять броню до поломки, чтобы не потерять незерит.");
        armor.slider("Мин. прочн.", 0, 50, () -> ModConfig.autoArmorMinDurability, v -> ModConfig.autoArmorMinDurability = v,
                v -> "Прочн.: " + v + "%", "Порог прочности (%) для замены или снятия брони (SaveArmor).");
        armor.toggle("Без прокл.", () -> ModConfig.autoArmorNoBinding, () -> ModConfig.autoArmorNoBinding = !ModConfig.autoArmorNoBinding,
                "Игнорировать броню с Проклятием несъёмности.");
        armor.slider("Задержка", 1, 20, () -> ModConfig.autoArmorDelayTicks, v -> ModConfig.autoArmorDelayTicks = v,
                v -> "Пауза: " + v + "т", "Пауза в тиках между заменами слотов брони.");

        ModuleEntry pop = c.add("totempop", "Учёт тотемов", "Считает срабатывания тотемов у игроков (оповещения в чат + счётчик [-N] в никах).", () -> false,
                () -> ModConfig.totemPopTrackerEnabled, () -> ModConfig.totemPopTrackerEnabled = !ModConfig.totemPopTrackerEnabled);
        pop.toggle("Писать в чат", () -> ModConfig.totemPopChatNotify, () -> ModConfig.totemPopChatNotify = !ModConfig.totemPopChatNotify,
                "Выводить в чат каждый слитый тотем и смерть игрока.");

        ModuleEntry eat = c.add("autoeat", "AutoEat", "Автоматически ест лучшую еду (сначала оффхэнд, затем хотбар), ставя ауры на паузу.", () -> false,
                () -> ModConfig.autoEatEnabled, () -> { ModConfig.autoEatEnabled = !ModConfig.autoEatEnabled; if (!ModConfig.autoEatEnabled) AutoEat.reset(); });
        eat.slider("Голод", 2, 19, () -> ModConfig.autoEatHunger, v -> ModConfig.autoEatHunger = v,
                v -> "Голод: <=" + v, "Порог сытости для авто-еды.");
        eat.slider("Здоровье", 2, 19, () -> ModConfig.autoEatHealth, v -> ModConfig.autoEatHealth = v,
                v -> "ХП: <=" + v, "Порог ХП (предпочитает золотые яблоки).");

        ModuleEntry log = c.add("autolog", "AutoLog", "AutoLog v2 (Lambda): выход по ХП, окончанию тотемов, врагу рядом или битой броне.", () -> false,
                () -> ModConfig.autoLogEnabled, () -> ModConfig.autoLogEnabled = !ModConfig.autoLogEnabled);
        log.slider("Выход ХП", 2, 18, () -> ModConfig.autoLogHealth, v -> ModConfig.autoLogHealth = v,
                v -> "Выход: <=" + v + " ХП", "Порог здоровья для отключения.");
        log.toggle("0 тотемов", () -> ModConfig.autoLogNoTotems, () -> ModConfig.autoLogNoTotems = !ModConfig.autoLogNoTotems,
                "Выйти, если в сессии были тотемы и они полностью закончились.");
        log.toggle("Враг рядом", () -> ModConfig.autoLogOnEnemy, () -> ModConfig.autoLogOnEnemy = !ModConfig.autoLogOnEnemy,
                "Выйти при приближении игрока не из списка друзей.");
        log.slider("Радиус врага", 8, 96, () -> ModConfig.autoLogEnemyRange, v -> ModConfig.autoLogEnemyRange = v,
                v -> "Дист.: " + v + "м", "Дистанция срабатывания триггера «Враг рядом».");
        log.toggle("Битая броня", () -> ModConfig.autoLogLowArmor, () -> ModConfig.autoLogLowArmor = !ModConfig.autoLogLowArmor,
                "Выйти, если любой элемент брони упал ниже 10% прочности.");

        ModuleEntry vel = c.add("velocity", "Анти-откид.", "Уменьшает или отменяет откидывание (Обычный %, Grim 2.3.71, GRIM_SKIP, Mio Grim, JumpReset).", () -> false,
                () -> ModConfig.antiVelocityEnabled, () -> ModConfig.antiVelocityEnabled = !ModConfig.antiVelocityEnabled);
        String[] velModes = {"Обычный (%)", "Grim 2.3.71", "GRIM_SKIP", "Mio Grim", "JumpReset"};
        vel.cycle(() -> "Режим: " + velModes[ModConfig.clamp(ModConfig.velocityMode, 0, 4)],
                () -> ModConfig.velocityMode = (ModConfig.velocityMode + 1) % 5,
                "Mio Grim — STOP_DESTROY без фриза; JumpReset — 100% легитный прыжок на hurtTime=9.");
        vel.slider("Процент", 0, 100, () -> ModConfig.velocityPercent, v -> ModConfig.velocityPercent = v,
                v -> "Откид: " + v + "%", "Процент оставляемого откидывания (для режима «Обычный (%)»).");
        vel.slider("Шанс Jump", 10, 100, () -> ModConfig.velocityJumpChance, v -> ModConfig.velocityJumpChance = v,
                v -> "Шанс: " + v + "%", "Шанс срабатывания легитного JumpReset при ударе.");

        ModuleEntry ns = c.add("noslow", "NoSlow", "Убирает замедление при еде, в паутине, на слизи/мёде/снегу (Обычный, Grim 2.3.71, DutyCycle, Mio Grim, 2b2t).", () -> false,
                () -> ModConfig.noSlowEnabled, () -> ModConfig.noSlowEnabled = !ModConfig.noSlowEnabled);
        String[] nsModes = {"Обычный", "Grim 2.3.71", "DutyCycle", "Mio Grim", "2b2t Swap"};
        ns.cycle(() -> "Режим: " + nsModes[ModConfig.clamp(ModConfig.noSlowMode, 0, 4)],
                () -> ModConfig.noSlowMode = (ModConfig.noSlowMode + 1) % 5,
                "Mio Grim — пакет второй рукой; 2b2t Swap — двойной свап слота; Grim 2.3.71 / DutyCycle.");
        ns.toggle("Слизь/Мёд/Снег/Паутина", () -> ModConfig.noSlowBlocksEnabled, () -> ModConfig.noSlowBlocksEnabled = !ModConfig.noSlowBlocksEnabled,
                "Снимать замедление со слизи, мёда, песка душ, рыхлого снега и паутины.");

        c.add("norotate", "NoRotate", "Запрещает серверу дёргать камеру при телепортах и откатах.", () -> false,
                () -> ModConfig.noRotateEnabled, () -> ModConfig.noRotateEnabled = !ModConfig.noRotateEnabled);
        c.add("noserverslot", "NoServerSlot", "Запрещает серверу принудительно переключать активный слот хотбара (LiquidBounce / Mio).", () -> false,
                () -> ModConfig.noServerSlotEnabled, () -> ModConfig.noServerSlotEnabled = !ModConfig.noServerSlotEnabled);
        ModuleEntry pl = c.add("packetlimiter", "PacketLimiter", "Глобальный предохранитель частоты пакетов (Mio AntiCheat), защищает от кика за спам пакетами.", () -> false,
                () -> ModConfig.packetLimiterEnabled, () -> {
                    ModConfig.packetLimiterEnabled = !ModConfig.packetLimiterEnabled;
                    if (!ModConfig.packetLimiterEnabled) PacketRateLimiter.reset();
                });
        pl.slider("Макс. пак/с", 120, 450, () -> ModConfig.packetLimiterMaxPerSec, v -> ModConfig.packetLimiterMaxPerSec = v,
                v -> "Лимит: " + v + "/с", "Максимальное число исходящих пакетов действий в секунду (рекомендуется 280).");
        c.add("visualrange", "Радар игроков", "VisualRangeNotifier: оповещает в чат и звуком о появлении игроков рядом.", () -> false,
                () -> ModConfig.visualRangeNotifierEnabled, () -> ModConfig.visualRangeNotifierEnabled = !ModConfig.visualRangeNotifierEnabled);
        c.add("friendprotect", "Защита друзей", "Запрещает бить друзей (" + ModConfig.getFriends().size() + " в списке .friend).", () -> false,
                () -> ModConfig.friendProtectEnabled, () -> ModConfig.friendProtectEnabled = !ModConfig.friendProtectEnabled);
        c.add("nohunger", "Нет голода", "Снижает трату сытости на бегу.", () -> false,
                () -> ModConfig.noHungerEnabled, () -> ModConfig.noHungerEnabled = !ModConfig.noHungerEnabled);
        c.add("nocollision", "Нет коллизии", "Отключает выталкивание игроками и мобами.", () -> false,
                () -> ModConfig.noCollisionEnabled, () -> ModConfig.noCollisionEnabled = !ModConfig.noCollisionEnabled);
        ModuleEntry nf = c.add("nofall", "Без ур. падения", "Отменяет урон от падения (Пакетный или обход Grim 2.3.71).", () -> false,
                () -> ModConfig.noFallEnabled, () -> ModConfig.noFallEnabled = !ModConfig.noFallEnabled);
        String[] nfModes = {"Пакетный", "Grim 2.3.71"};
        nf.cycle(() -> "Режим: " + nfModes[ModConfig.clamp(ModConfig.noFallMode, 0, 1)],
                () -> ModConfig.noFallMode = (ModConfig.noFallMode + 1) % 2,
                "Пакетный — подмена onGround; Grim 2.3.71 — StatusOnly + прыжок при приземлении.");
        c.add("noslip", "Нет скольжения", "Убирает скольжение на льду.", () -> false,
                () -> ModConfig.noSlipEnabled, () -> ModConfig.noSlipEnabled = !ModConfig.noSlipEnabled);
        return c;
    }

    private CategoryCol buildVisualCategory() {
        CategoryCol c = new CategoryCol("Визуал");

        ModuleEntry guiEntry = c.add("clickgui", "ClickGUI", "Масштаб интерфейса ClickGUI (50%–100%), цвет акцента и раскладка колонок.", () -> false,
                () -> ModConfig.guiScalePercent != 100, () -> {
                    this.guiModalOpen = true;
                    this.openedModule = null;
                    this.profilesModalOpen = false;
                    syncEditBoxVisibility();
                });
        guiEntry.slider("Масштаб GUI", 50, 100,
                () -> this.pendingGuiScale != -1 ? this.pendingGuiScale : ModConfig.guiScalePercent,
                v -> this.pendingGuiScale = ModConfig.clamp(((v + 2) / 5) * 5, 50, 100),
                v -> "Масштаб: " + v + "%", "Масштаб интерфейса ClickGUI (50%–100%, шаг 5%). Применяется при отпускании ЛКМ.");
        guiEntry.cycle(() -> "Акцент: " + ModConfig.getGuiAccentName(), ModConfig::cycleGuiAccent,
                "Цветовой акцент ClickGUI и HUD.");

        ModuleEntry cam = c.add("freecam3p", "3-е лицо (своб.)", "Свободная камера в 3-м лице с плавным поворотом тела.", () -> false,
                () -> ModConfig.freeThirdPersonEnabled, () -> {
                    ModConfig.freeThirdPersonEnabled = !ModConfig.freeThirdPersonEnabled;
                    if (!ModConfig.freeThirdPersonEnabled) FreeCameraState.reset();
                });
        cam.slider("Порог угла", 15, 180, () -> ModConfig.freeCamFollowAngle, v -> ModConfig.freeCamFollowAngle = v,
                v -> v >= 180 ? "Поворот: 360° (выкл)" : "Поворот: >" + v + "°", "Угол следования головы/тела за камерой.");

        c.add("skipfrontf5", "Без 2-го F5", "Убирает вид спереди из переключения F5.", () -> false,
                () -> ModConfig.skipFrontThirdPersonEnabled, () -> ModConfig.skipFrontThirdPersonEnabled = !ModConfig.skipFrontThirdPersonEnabled);

        ModuleEntry names = c.add("nametags", "Имена игроков", "Крупные ники игроков на любом расстоянии и сквозь стены.", () -> false,
                () -> ModConfig.playerNamesEnabled, () -> ModConfig.playerNamesEnabled = !ModConfig.playerNamesEnabled);
        names.slider("Масштаб", 50, 200, () -> ModConfig.playerNameScalePercent, v -> ModConfig.playerNameScalePercent = v,
                v -> "Размер: " + v + "%", "Масштаб ников игроков.");
        names.toggle("ХП в никах", () -> ModConfig.playerNamesHealthEnabled, () -> ModConfig.playerNamesHealthEnabled = !ModConfig.playerNamesHealthEnabled,
                "Показывать здоровье и золотые сердца.");
        names.toggle("Дистанция", () -> ModConfig.playerNamesDistEnabled, () -> ModConfig.playerNamesDistEnabled = !ModConfig.playerNamesDistEnabled,
                "Показывать расстояние в блоках.");
        names.toggle("Тотемы [-N]", () -> ModConfig.playerNamesPopsEnabled, () -> ModConfig.playerNamesPopsEnabled = !ModConfig.playerNamesPopsEnabled,
                "Показывать счётчик слитых тотемов игрока в нике.");

        ModuleEntry glow = c.add("playerglow", "Подсветка игр.", "Спектральный контур игроков (друзья — бирюзовые).", () -> false,
                () -> ModConfig.playerGlowEnabled, () -> ModConfig.playerGlowEnabled = !ModConfig.playerGlowEnabled);
        glow.cycle(() -> "Цвет: " + ModConfig.getGlowColorName(), ModConfig::cycleGlowColor, "Цвет спектрального контура.");

        ModuleEntry tr = c.add("tracers", "Трейсеры игр.", "Линии от центра экрана ко всем игрокам сквозь стены.", () -> false,
                () -> ModConfig.playerTracersEnabled, () -> ModConfig.playerTracersEnabled = !ModConfig.playerTracersEnabled);
        tr.cycle(() -> "Линия: " + ModConfig.getTracerColorName(), ModConfig::cycleTracerColor, "Цвет линий трейсеров.");

        ModuleEntry hud = c.add("hud", "Инфо-HUD", "Панель скорости, координат, прочности брони, FPS/пинга и зелий.", () -> false,
                () -> ModConfig.hudEnabled, () -> ModConfig.hudEnabled = !ModConfig.hudEnabled);
        hud.toggle("Скор./Угол", () -> ModConfig.hudSpeedEnabled, () -> ModConfig.hudSpeedEnabled = !ModConfig.hudSpeedEnabled, "Скорость в бл/с и угол камеры.");
        hud.toggle("Координаты", () -> ModConfig.hudCoordsEnabled, () -> ModConfig.hudCoordsEnabled = !ModConfig.hudCoordsEnabled, "XYZ и пересчёт Незер ↔ Обычный мир.");
        hud.toggle("Броня/Элитры", () -> ModConfig.hudArmorEnabled, () -> ModConfig.hudArmorEnabled = !ModConfig.hudArmorEnabled, "Прочность брони и элитр.");
        hud.toggle("FPS/Пинг/TPS", () -> ModConfig.hudFpsPingEnabled, () -> ModConfig.hudFpsPingEnabled = !ModConfig.hudFpsPingEnabled, "Отображение FPS, пинга и реального TPS сервера.");
        hud.toggle("Зелья", () -> ModConfig.hudPotionsEnabled, () -> ModConfig.hudPotionsEnabled = !ModConfig.hudPotionsEnabled, "Активные эффекты с таймерами.");

        ModuleEntry al = c.add("arraylist", "ArrayList", "Список активных модулей в правом верхнем углу в стиле ClickGUI.", () -> false,
                () -> ModConfig.arrayListEnabled, () -> ModConfig.arrayListEnabled = !ModConfig.arrayListEnabled);
        al.toggle("Режимы [tag]", () -> ModConfig.arrayListSuffixes, () -> ModConfig.arrayListSuffixes = !ModConfig.arrayListSuffixes,
                "Показывать активный режим/значение рядом с модулем (Velocity [Mio Grim], SpeedMine [95%]).");
        c.add("fullbright", "Fullbright", "Максимальная яркость в темноте и пещерах (нативная Gamma 15.0 без мерцания и эффектов).", () -> false,
                () -> ModConfig.fullbrightEnabled, () -> ModConfig.fullbrightEnabled = !ModConfig.fullbrightEnabled);

        ModuleEntry zm = c.add("zoom", "Zoom", "Плавное приближение камеры (удобно назначить бинд ПКМ).", () -> false,
                () -> ModConfig.zoomEnabled, () -> ModConfig.zoomEnabled = !ModConfig.zoomEnabled);
        zm.slider("Кратность", 15, 80, () -> ModConfig.zoomFactorTenths, v -> ModConfig.zoomFactorTenths = v,
                v -> String.format("Зум: %.1fx", v / 10.0), "Сила приближения камеры.");
        zm.toggle("Плавн. сенса", () -> ModConfig.zoomSmoothCamera, () -> ModConfig.zoomSmoothCamera = !ModConfig.zoomSmoothCamera,
                "Включать плавную кинематографичную камеру при приближении.");

        ModuleEntry nr = c.add("norender", "NoRender", "Отключает мешающие эффекты экрана (огонь, вода, тряска от урона, тошнота, портал, виньетка).", () -> false,
                () -> ModConfig.noRenderEnabled, () -> ModConfig.noRenderEnabled = !ModConfig.noRenderEnabled);
        nr.toggle("Без огня", () -> ModConfig.noRenderFire, () -> ModConfig.noRenderFire = !ModConfig.noRenderFire, "Убирает оверлей огня и удушья в блоках.");
        nr.toggle("Без воды", () -> ModConfig.noRenderWater, () -> ModConfig.noRenderWater = !ModConfig.noRenderWater, "Убирает подводный оверлей.");
        nr.toggle("Без тряски", () -> ModConfig.noRenderHurtCam, () -> ModConfig.noRenderHurtCam = !ModConfig.noRenderHurtCam, "Убирает тряску камеры при получении урона.");
        nr.toggle("Без тошноты", () -> ModConfig.noRenderNausea, () -> ModConfig.noRenderNausea = !ModConfig.noRenderNausea, "Убирает искажение экрана от тошноты.");
        nr.toggle("Без портала", () -> ModConfig.noRenderPortal, () -> ModConfig.noRenderPortal = !ModConfig.noRenderPortal, "Убирает фиолетовый оверлей портала Незера.");
        nr.toggle("Без виньетки", () -> ModConfig.noRenderVignette, () -> ModConfig.noRenderVignette = !ModConfig.noRenderVignette, "Убирает затемнение по краям экрана.");
        nr.toggle("Без тыквы/трубы", () -> ModConfig.noRenderPumpkin, () -> ModConfig.noRenderPumpkin = !ModConfig.noRenderPumpkin, "Убирает оверлей резной тыквы и рамку подзорной трубы.");
        nr.toggle("Без тотема", () -> ModConfig.noRenderTotem, () -> ModConfig.noRenderTotem = !ModConfig.noRenderTotem, "Убирает анимацию срабатывания тотема на весь экран.");
        nr.toggle("Без слепоты", () -> ModConfig.noRenderBlindness, () -> ModConfig.noRenderBlindness = !ModConfig.noRenderBlindness, "Убирает туман Слепоты/Тьмы и пульсацию экрана (Blindness / Darkness).");

        ModuleEntry bt = c.add("bettertooltips", "BetterTooltips", "Предпросмотр шалкеров, сундуков, Эндер-сундука (сетка 9×3), книг, пчёл, еды, рагу, карт и прочности (как в Meteor).", () -> false,
                () -> ModConfig.betterTooltipsEnabled, () -> ModConfig.betterTooltipsEnabled = !ModConfig.betterTooltipsEnabled);
        bt.toggle("Контейнеры", () -> ModConfig.tooltipsContainers, () -> ModConfig.tooltipsContainers = !ModConfig.tooltipsContainers,
                "Визуальная сетка 9×3 с точными слотами для шалкеров, сундуков, бочек и раздатчиков.");
        bt.toggle("Мешки (Bundle)", () -> ModConfig.tooltipsBundles, () -> ModConfig.tooltipsBundles = !ModConfig.tooltipsBundles,
                "Визуальный предпросмотр содержимого мешков (Bundle).");
        bt.toggle("Эндер-сундук", () -> ModConfig.tooltipsEnderChest, () -> ModConfig.tooltipsEnderChest = !ModConfig.tooltipsEnderChest,
                "Показывать кэшированное содержимое Эндер-сундука при наведении.");
        bt.toggle("Доп. инфо", () -> ModConfig.tooltipsExtraInfo, () -> ModConfig.tooltipsExtraInfo = !ModConfig.tooltipsExtraInfo,
                "Прочность %, сытость еды, эффекты рагу, 1-я страница книг, пчёлы и ID карт.");
        return c;
    }

    private CategoryCol buildOtherCategory() {
        CategoryCol c = new CategoryCol("Прочее");

        ModuleEntry sm = c.add("speedmine", "SpeedMine", "Пакетный майнер (Open-Zio + Meteor 26.3): PacketMine, Grim, DoubleBreak, Instant Rebreak и Silent AutoSwap (.sm).", () -> false,
                () -> ModConfig.speedMineEnabled, () -> {
                    ModConfig.speedMineEnabled = !ModConfig.speedMineEnabled;
                    if (!ModConfig.speedMineEnabled) SpeedMine.reset();
                });
        String[] smModes = {"Пакетный (Mio)", "Долом (Клас.)"};
        sm.cycle(() -> "Режим: " + smModes[ModConfig.clamp(ModConfig.speedMineMode, 0, 1)],
                () -> { ModConfig.speedMineMode = (ModConfig.speedMineMode + 1) % 2; SpeedMine.reset(); },
                "Пакетный — полноценный PacketMine без удержания ЛКМ; Долом — классический режим.");
        sm.slider("Порог %", 70, 100, () -> ModConfig.speedMinePercent, v -> ModConfig.speedMinePercent = v,
                v -> "Порог: " + v + "%", "Процент прогресса для завершения добычи (рекомендуется 95–100% под GrimAC).");
        sm.slider("Дистанция", 30, 60, () -> ModConfig.speedMineRangeTenths, v -> ModConfig.speedMineRangeTenths = v,
                v -> String.format("Дист.: %.1f бл.", v / 10.0), "Максимальная дистанция пакетного копания.");
        sm.toggle("Grim режим", () -> ModConfig.speedMineGrim, () -> ModConfig.speedMineGrim = !ModConfig.speedMineGrim,
                "Чистая GrimAC-последовательность пакетов STOP/START/STOP/ABORT.");
        sm.toggle("DoubleBreak", () -> ModConfig.speedMineDoubleBreak, () -> ModConfig.speedMineDoubleBreak = !ModConfig.speedMineDoubleBreak,
                "Параллельное копание 2 блоков одновременно (Mio ExtraBreak).");
        sm.toggle("InstantRebreak", () -> ModConfig.speedMineInstantRebreak, () -> ModConfig.speedMineInstantRebreak = !ModConfig.speedMineInstantRebreak,
                "Мгновенный перекоп блока, если враг поставил новый на ту же точку.");
        sm.toggle("AutoSwap", () -> ModConfig.speedMineAutoSwap, () -> ModConfig.speedMineAutoSwap = !ModConfig.speedMineAutoSwap,
                "Скрытый свап на лучшую кирку в момент завершения копания.");
        sm.toggle("Повороты", () -> ModConfig.speedMineRotate, () -> ModConfig.speedMineRotate = !ModConfig.speedMineRotate,
                "Серверные повороты на копаемый блок через RotationManager.");
        sm.toggle("TPS-синк", () -> ModConfig.speedMineTpsSync, () -> ModConfig.speedMineTpsSync = !ModConfig.speedMineTpsSync,
                "Учитывать реальный TPS сервера при подсчёте прогресса.");
        sm.toggle("Multitask", () -> ModConfig.speedMineMultitask, () -> ModConfig.speedMineMultitask = !ModConfig.speedMineMultitask,
                "Завершать копание, даже если вы едите или используете предмет.");

        ModuleEntry am = c.add("automine", "AutoMine", "Автовыбор целей для SpeedMine: Auto-City врага, Burrow, Anti-Crawl, AvoidSelf и AntiRegear (.am).", () -> false,
                () -> ModConfig.autoMineEnabled, AutoMine::toggle);
        am.slider("Дистанция", 30, 60, () -> ModConfig.autoMineRangeTenths, v -> ModConfig.autoMineRangeTenths = v,
                v -> String.format("Дист.: %.1f бл.", v / 10.0), "Дальность поиска блоков врага.");
        am.toggle("Anti-Crawl", () -> ModConfig.autoMineAntiCrawl, () -> ModConfig.autoMineAntiCrawl = !ModConfig.autoMineAntiCrawl,
                "Автоматически выкапывать блок над головой, если вас загнали в ползание.");
        am.toggle("AvoidSelf", () -> ModConfig.autoMineAvoidSelf, () -> ModConfig.autoMineAvoidSelf = !ModConfig.autoMineAvoidSelf,
                "Не копать блоки собственного surround.");
        am.toggle("AntiRegear", () -> ModConfig.autoMineAntiRegear, () -> ModConfig.autoMineAntiRegear = !ModConfig.autoMineAntiRegear,
                "Ломать вражеские шалкеры поблизости.");

        ModuleEntry gbf = c.add("ghostblockfixer", "GhostBlockFixer", "Автоматически убирает фантомные блоки после SpeedMine и рассинхронов GrimAC.", () -> false,
                () -> ModConfig.ghostBlockFixerEnabled, () -> { ModConfig.ghostBlockFixerEnabled = !ModConfig.ghostBlockFixerEnabled; if (!ModConfig.ghostBlockFixerEnabled) GhostBlockFixer.reset(); });
        gbf.slider("Задержка мс", 20, 250, () -> ModConfig.ghostFixDelayMs, v -> ModConfig.ghostFixDelayMs = v,
                v -> "Пауза: " + v + " мс", "Интервал отправки ABORT_DESTROY_BLOCK.");

        ModuleEntry xp = c.add("autoxp", "AutoXP", "Быстрая починка брони пузырьками опыта под ноги (.xp) с автовыключением на 100%.", () -> false,
                () -> ModConfig.autoXpEnabled, AutoXP::toggle);
        xp.slider("Бутылок/тик", 1, 4, () -> ModConfig.autoXpBottlesPerTick, v -> ModConfig.autoXpBottlesPerTick = v,
                v -> "Шт./тик: " + v, "Сколько пузырьков опыта бросать за тик.");
        xp.slider("Задержка", 0, 5, () -> ModConfig.autoXpDelayTicks, v -> ModConfig.autoXpDelayTicks = v,
                v -> "Пауза: " + v + "т", "Пауза в тиках между бросками.");
        xp.toggle("Выкл на 100%", () -> ModConfig.autoXpDurabilityCheck, () -> ModConfig.autoXpDurabilityCheck = !ModConfig.autoXpDurabilityCheck,
                "Автоматически выключаться, когда вся броня с Починкой цела.");
        xp.toggle("Поворот вниз", () -> ModConfig.autoXpRotate, () -> ModConfig.autoXpRotate = !ModConfig.autoXpRotate,
                "Скрытно смотреть вниз (90°) через RotationManager.");
        xp.toggle("Multitask", () -> ModConfig.autoXpMultitask, () -> ModConfig.autoXpMultitask = !ModConfig.autoXpMultitask,
                "Разрешить бросать опыт во время использования предмета.");
        xp.toggle("Взмах", () -> ModConfig.autoXpSwing, () -> ModConfig.autoXpSwing = !ModConfig.autoXpSwing,
                "Отправлять анимацию взмаха рукой.");

        ModuleEntry rep = c.add("replenish", "Replenish", "Автопополнение хотбара из инвентаря при расходе стака ниже порога %.", () -> false,
                () -> ModConfig.replenishEnabled, () -> {
                    ModConfig.replenishEnabled = !ModConfig.replenishEnabled;
                    if (!ModConfig.replenishEnabled) Replenish.reset();
                });
        rep.slider("Порог %", 5, 80, () -> ModConfig.replenishPercent, v -> ModConfig.replenishPercent = v,
                v -> "Порог: <=" + v + "%", "Процент остатка стака для пополнения.");
        rep.slider("Задержка", 1, 10, () -> ModConfig.replenishDelayTicks, v -> ModConfig.replenishDelayTicks = v,
                v -> "Пауза: " + v + "т", "Пауза в тиках между пополнениями.");
        rep.toggle("AllowResistant", () -> ModConfig.replenishAllowResistant, () -> ModConfig.replenishAllowResistant = !ModConfig.replenishAllowResistant,
                "Заменять обсидиан плачущим обсидианом или энд-сундуками, если он кончился.");

        ModuleEntry at = c.add("autotool", "AutoTool", "Мгновенно выбирает лучший инструмент в хотбаре под ломаемый блок (и меч для паутины).", () -> false,
                () -> ModConfig.autoToolEnabled, () -> {
                    ModConfig.autoToolEnabled = !ModConfig.autoToolEnabled;
                    if (!ModConfig.autoToolEnabled) ToolHelper.reset();
                });
        at.toggle("Возврат слота", () -> ModConfig.autoToolSwitchBack, () -> ModConfig.autoToolSwitchBack = !ModConfig.autoToolSwitchBack,
                "Возвращать предыдущий слот после окончания копания.");

        ModuleEntry ts = c.add("toolsaver", "ToolSaver", "Защищает дорогие инструменты и оружие от поломки в ноль, уводя слот.", () -> false,
                () -> ModConfig.toolSaverEnabled, () -> ModConfig.toolSaverEnabled = !ModConfig.toolSaverEnabled);
        ts.slider("Порог %", 1, 30, () -> ModConfig.toolSaverPercent, v -> ModConfig.toolSaverPercent = v,
                v -> "Защита: <=" + v + "%", "Минимальный остаток прочности, при котором срабатывает защита.");

        ModuleEntry res = c.add("invresync", "InvResync", "Периодическая пересинхронизация слотов инвентаря с сервером (Lambda / .resync).", () -> false,
                () -> ModConfig.invResyncEnabled, () -> ModConfig.invResyncEnabled = !ModConfig.invResyncEnabled);
        res.slider("Интервал", 40, 600, () -> ModConfig.invResyncDelayTicks, v -> ModConfig.invResyncDelayTicks = v,
                v -> "Каждые " + (v / 20) + "с", "Период автоматического ресинка инвентаря.");

        c.add("clutch", "Clutch (MLG)", "Авто-MLG при падении: ставит воду (и подбирает обратно), паутину, рыхлый снег или сено.", () -> false,
                () -> ModConfig.clutchEnabled, () -> ModConfig.clutchEnabled = !ModConfig.clutchEnabled);
        c.add("choruscontrol", "ChorusControl", "Удерживает телепорт плода хоруса до нажатия Shift.", () -> false,
                () -> ModConfig.chorusControlEnabled, () -> {
                    ModConfig.chorusControlEnabled = !ModConfig.chorusControlEnabled;
                    if (!ModConfig.chorusControlEnabled) UtilityModules.releaseChorus(true);
                });
        ModuleEntry av = c.add("avoid", "Avoid", "Не даёт зайти в огонь, костры, магму, кактусы, ягоды, розы визера и падать в пустоту.", () -> false,
                () -> ModConfig.avoidEnabled, () -> ModConfig.avoidEnabled = !ModConfig.avoidEnabled);
        av.toggle("Без пустоты", () -> ModConfig.avoidVoid, () -> ModConfig.avoidVoid = !ModConfig.avoidVoid,
                "Останавливаться на краю, если под ногами пустота до самого низа мира.");
        c.add("antilevitation", "AntiLevitation", "Отменяет эффект левитации от шалкеров.", () -> false,
                () -> ModConfig.antiLevitationEnabled, () -> ModConfig.antiLevitationEnabled = !ModConfig.antiLevitationEnabled);
        c.add("nopacketkick", "NoPacketKick", "Защита от вылета с сервера при битых или некорректных пакетах.", () -> false,
                () -> ModConfig.noPacketKickEnabled, () -> ModConfig.noPacketKickEnabled = !ModConfig.noPacketKickEnabled);

        ModuleEntry ar = c.add("autoreconnect", "AutoReconnect", "Автоматически переподключается к последнему серверу после дисконнекта.", () -> false,
                () -> ModConfig.autoReconnectEnabled, () -> ModConfig.autoReconnectEnabled = !ModConfig.autoReconnectEnabled);
        ar.slider("Задержка с", 2, 60, () -> ModConfig.autoReconnectDelaySec, v -> ModConfig.autoReconnectDelaySec = v,
                v -> "Через " + v + "с", "Пауза перед переподключением.");

        c.add("autorespawn", "AutoRespawn", "Мгновенно нажимает «Возродиться» на экране смерти.", () -> false,
                () -> ModConfig.autoRespawnEnabled, () -> ModConfig.autoRespawnEnabled = !ModConfig.autoRespawnEnabled);
        c.add("antiafk", "AntiAFK", "Защита от кика за АФК (периодический прыжок и взмах).", () -> false,
                () -> ModConfig.antiAfkEnabled, () -> ModConfig.antiAfkEnabled = !ModConfig.antiAfkEnabled);
        c.add("autowalk", "AutoWalk", "Автоматическая ходьба вперёд без удержания W.", () -> false,
                () -> ModConfig.autoWalkEnabled, () -> ModConfig.autoWalkEnabled = !ModConfig.autoWalkEnabled);

        ModuleEntry ls = c.add("lockslots", "LockSlots", "Запрещает выбрасывать предметы клавишей Q из выбранных слотов хотбара (.lock <1-9>).", () -> false,
                () -> ModConfig.lockSlotsEnabled, () -> ModConfig.lockSlotsEnabled = !ModConfig.lockSlotsEnabled);
        for (int sIdx = 0; sIdx < 9; sIdx++) {
            final int slot = sIdx;
            ls.toggle("Слот " + (slot + 1),
                    () -> (ModConfig.lockedSlotsMask & (1 << slot)) != 0,
                    () -> UtilityModules.toggleSlotLock(slot),
                    "Заблокировать слот хотбара #" + (slot + 1) + " от выброса (Q).");
        }

        c.add("fastplace", "FastPlace", "Убирает задержку при удержании ПКМ.", () -> false,
                () -> ModConfig.fastPlaceEnabled, () -> ModConfig.fastPlaceEnabled = !ModConfig.fastPlaceEnabled);
        c.add("nobreakdelay", "NoBreakDelay", "Убирает ванильную паузу между ломанием соседних блоков.", () -> false,
                () -> ModConfig.noBreakDelayEnabled, () -> ModConfig.noBreakDelayEnabled = !ModConfig.noBreakDelayEnabled);

        ModuleEntry mce = c.add("middleclick", "Средн. клик", "Мгновенное действие по нажатию колёсика мыши (ракета/жемчуг/тотем/фаза).", () -> false,
                () -> ModConfig.middleClickExtraEnabled, () -> ModConfig.middleClickExtraEnabled = !ModConfig.middleClickExtraEnabled);
        mce.cycle(() -> "МКМ: " + ModConfig.getMiddleClickModeName(), ModConfig::cycleMiddleClickMode, "Действие на среднюю кнопку мыши.");

        c.add("xcarry", "XCarry (4 слота)", "Сохраняет предметы в сетке крафта 2×2 после закрытия инвентаря.", () -> false,
                () -> ModConfig.xCarryEnabled, () -> ModConfig.xCarryEnabled = !ModConfig.xCarryEnabled);
        c.add("bedrockbreaker", "Ломатель бедрока", "Запускает ломание бедрока под прицелом (или назначьте бинд ПКМ / команда .bb).", () -> false,
                BedrockBreaker::isActive, () -> {
                    var lp = Minecraft.getInstance().player;
                    if (lp == null) return;
                    if (BedrockBreaker.isActive()) {
                        BedrockBreaker.reset();
                        ChatCommands.sendChat("§b[VVVariousTweaks] §7Ломатель бедрока остановлен.");
                    } else {
                        if (this.minecraft != null) this.minecraft.gui.setScreen(null);
                        BedrockBreaker.tryStart(lp);
                    }
                });
        c.add("pearlphase", "Авто-фаза", "Мгновенная фаза сквозь стену эндер-жемчугом (удобно на бинд ПКМ или .phase).", () -> false,
                () -> false, () -> {
                    var lp = Minecraft.getInstance().player;
                    if (lp == null) return;
                    if (this.minecraft != null) this.minecraft.gui.setScreen(null);
                    if (!MovementFeatures.performPearlPhase(lp)) {
                        ChatCommands.sendChat("§b[VVVariousTweaks] §cНет эндер-жемчуга в инвентаре.");
                    }
                });
        c.add("globalevents", "Радар событий", "Координаты Визера, Дракона, портала в Энд и молний в чат.", () -> false,
                () -> ModConfig.globalEventsEnabled, () -> ModConfig.globalEventsEnabled = !ModConfig.globalEventsEnabled);
        c.add("portalgui", "GUI в портале", "Открытие инвентаря и чата внутри портала Незера.", () -> false,
                () -> ModConfig.portalGuiEnabled, () -> ModConfig.portalGuiEnabled = !ModConfig.portalGuiEnabled);
        c.add("horsejump", "Прыжок лошади", "Всегда заряжает прыжок лошади на 100%.", () -> false,
                () -> ModConfig.maxHorseJumpEnabled, () -> ModConfig.maxHorseJumpEnabled = !ModConfig.maxHorseJumpEnabled);

        ModuleEntry es = c.add("entityspeed", "Скор. транспорта", "Ускорение лодок, лошадей и страйдеров.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.entitySpeedEnabled, () -> ModConfig.entitySpeedEnabled = !ModConfig.entitySpeedEnabled);
        es.slider("Множитель", 100, 400, () -> ModConfig.entitySpeedPercent, v -> ModConfig.entitySpeedPercent = v,
                v -> String.format("Трансп.: %.1fx", v / 100.0), "Скорость транспорта.");

        c.add("entitystep", "Шаг транспорта", "Плавный заезд лодок и лошадей на 1 блок.", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.entityStepEnabled, () -> ModConfig.entityStepEnabled = !ModConfig.entityStepEnabled);
        c.add("boatfly", "Полёт на лодке", "Свободный полёт на лодке (Пробел / Shift).", ConfigScreen::isRiskyBlocked,
                () -> ModConfig.boatFlyEnabled, () -> ModConfig.boatFlyEnabled = !ModConfig.boatFlyEnabled);

        ModuleEntry spf = c.add("striderfly", "Strider/Pig Fly", "GrimAC 2.3.75 v3 полёт на Страйдере/Свинье (удочка в руке): прогрев при посадке, Smart Ground, Adaptive Boost, Water Skim (.sf).",
                () -> false, () -> ModConfig.striderPigFlyEnabled, StriderPigFly::toggle);
        spf.toggle("Только воздух/вода", () -> ModConfig.striderFlySmartGround, () -> ModConfig.striderFlySmartGround = !ModConfig.striderFlySmartGround,
                "На земле (и лаве у страйдера) едет ванильно (0 откатов и ступеньки), при сходе с края/на воде — полёт.");
        spf.slider("Шаг X/Z", 15, 43, () -> ModConfig.striderFlyStepHundredths, v -> ModConfig.striderFlyStepHundredths = v,
                v -> String.format("Шаг: %.2f бл.", v / 100.0), "Квадратный шаг ребейза за цикл (0.42 — стабильный максимум без флагов GrimAC).");
        spf.slider("Пауза (Dummy)", 1, 5, () -> ModConfig.striderFlyDummyTicks, v -> ModConfig.striderFlyDummyTicks = v,
                v -> "Dummy: " + v + "т", "1т — быстрый цикл 1:1 (в Climb автоматически ≥2т под 3-тиковый трекер).");
        spf.toggle("Импульс (Boost)", () -> ModConfig.striderFlyMomentum, () -> ModConfig.striderFlyMomentum = !ModConfig.striderFlyMomentum,
                "Адаптивный разгон в коридоре Grim (сброс на земле/при резких поворотах и после откатов).");
        spf.slider("Макс. разгон", 0, 50, () -> ModConfig.striderFlyMaxMomentum, v -> ModConfig.striderFlyMaxMomentum = v,
                v -> String.format("Разгон: +%.2f", v / 100.0), "Добавка к шагу за счёт импульса (0.22 — стабильные ~6.4–9.0 бл/с без откатов).");
        spf.toggle("Не топить (Water Skim)", () -> ModConfig.striderFlyWaterSkim, () -> ModConfig.striderFlyWaterSkim = !ModConfig.striderFlyWaterSkim,
                "Держит моба по реальной высоте воды (не скидывает со свиньи) + держит SwimHop наготове.");
        spf.toggle("Плавная камера", () -> ModConfig.striderFlySmoothVisual, () -> ModConfig.striderFlySmoothVisual = !ModConfig.striderFlySmoothVisual,
                "Интерполяция позиции на dummy-тиках — убирает рывки и дёрганье картинки.");
        spf.toggle("Авто-шаг 1.0", () -> ModConfig.striderFlyAutoStep, () -> ModConfig.striderFlyAutoStep = !ModConfig.striderFlyAutoStep,
                "Ванильная передача на 2 тика при упоре в ступеньку ≤1.0 бл. (без телепорт-отката).");
        spf.toggle("Набор высоты", () -> ModConfig.striderFlyClimb, () -> ModConfig.striderFlyClimb = !ModConfig.striderFlyClimb,
                "Взлёт по пробелу: подтверждённый Auto-SwimHop у воды/лавы, лестницы/лианы/подмостки, слизь.");
        spf.toggle("Спуск взглядом", () -> ModConfig.striderFlyPitchDescend, () -> ModConfig.striderFlyPitchDescend = !ModConfig.striderFlyPitchDescend,
                "Бесфлаговый плавный спуск при взгляде вниз (>35°) на W — без нажатия Shift.");
        spf.toggle("Анти-кик", () -> ModConfig.striderFlyAntiKick, () -> ModConfig.striderFlyAntiKick = !ModConfig.striderFlyAntiKick,
                "Микроспуск -0.04 каждые 35 тиков в воздухе против кика за allow-flight: false.");
        return c;
    }

    // =========================================================================
    // Модели категорий, модулей и настроек
    // =========================================================================

    private enum SettingKind { TOGGLE, CYCLE, SLIDER }

    private static final class CategoryCol {
        final String title;
        final List<ModuleEntry> modules = new ArrayList<>();
        int scroll = 0;

        CategoryCol(String title) {
            this.title = title;
        }

        ModuleEntry add(String id, String name, String desc, BooleanSupplier blocked, BooleanSupplier getter, Runnable toggle) {
            ModuleEntry e = new ModuleEntry(id, name, desc, blocked, getter, toggle);
            modules.add(e);
            return e;
        }
    }

    private static final class ModuleEntry {
        final String id;
        final String name;
        final String desc;
        final BooleanSupplier blocked;
        final BooleanSupplier getter;
        final Runnable toggleAction;
        final List<SettingEntry> settings = new ArrayList<>();

        ModuleEntry(String id, String name, String desc, BooleanSupplier blocked, BooleanSupplier getter, Runnable toggleAction) {
            this.id = id;
            this.name = name;
            this.desc = desc;
            this.blocked = blocked;
            this.getter = getter;
            this.toggleAction = toggleAction;
        }

        boolean isBlocked() { return blocked.getAsBoolean(); }
        boolean isEnabled() { return getter.getAsBoolean(); }
        void toggle() { toggleAction.run(); }

        void toggle(String label, BooleanSupplier get, Runnable act, String desc) {
            settings.add(SettingEntry.ofToggle(label, get, act, desc));
        }

        void cycle(Supplier<String> text, Runnable act, String desc) {
            settings.add(SettingEntry.ofCycle(text, act, desc));
        }

        void slider(String label, int min, int max, IntSupplier get, IntConsumer set, IntFunction<String> fmt, String desc) {
            settings.add(SettingEntry.ofSlider(label, min, max, null, get, set, fmt, desc));
        }

        void sliderDynamic(String label, int min, IntSupplier maxSup, IntSupplier get, IntConsumer set, IntFunction<String> fmt, String desc) {
            settings.add(SettingEntry.ofSlider(label, min, 100, maxSup, get, set, fmt, desc));
        }
    }

    private static final class SettingEntry {
        final SettingKind kind;
        final String label;
        final String desc;
        BooleanSupplier boolGetter;
        Runnable action;
        Supplier<String> cycleText;
        int min;
        int max;
        IntSupplier maxSupplier;
        IntSupplier intGetter;
        IntConsumer intSetter;
        IntFunction<String> formatter;

        private SettingEntry(SettingKind kind, String label, String desc) {
            this.kind = kind;
            this.label = label;
            this.desc = desc;
        }

        boolean isBlocked() { return false; }

        static SettingEntry ofToggle(String label, BooleanSupplier get, Runnable act, String desc) {
            SettingEntry s = new SettingEntry(SettingKind.TOGGLE, label, desc);
            s.boolGetter = get;
            s.action = act;
            return s;
        }

        static SettingEntry ofCycle(Supplier<String> text, Runnable act, String desc) {
            SettingEntry s = new SettingEntry(SettingKind.CYCLE, "", desc);
            s.cycleText = text;
            s.action = act;
            return s;
        }

        static SettingEntry ofSlider(
                String label, int min, int max, IntSupplier maxSup,
                IntSupplier get, IntConsumer set, IntFunction<String> fmt, String desc
        ) {
            SettingEntry s = new SettingEntry(SettingKind.SLIDER, label, desc);
            s.min = min;
            s.max = max;
            s.maxSupplier = maxSup;
            s.intGetter = get;
            s.intSetter = set;
            s.formatter = fmt;
            return s;
        }
    }
}
