package org.lavaelytraunfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lavaelytraunfix.ModuleCatalog.CategoryCol;
import org.lavaelytraunfix.ModuleCatalog.ModuleEntry;
import org.lavaelytraunfix.ModuleCatalog.SettingEntry;
import org.lavaelytraunfix.ModuleCatalog.SettingKind;
import org.lavaelytraunfix.core.BindManager;
import org.lavaelytraunfix.core.ProfileManager;
import org.lavaelytraunfix.gui.GuiDraw;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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
        columns.clear();
        columns.addAll(ModuleCatalog.buildAll(this));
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
    // Методы-мосты для ModuleCatalog
    // =========================================================================

    void openGuiSettingsModal() {
        this.guiModalOpen = true;
        this.openedModule = null;
        this.profilesModalOpen = false;
        syncEditBoxVisibility();
    }

    int getPendingGuiScale() {
        return this.pendingGuiScale != -1 ? this.pendingGuiScale : ModConfig.guiScalePercent;
    }

    void setPendingGuiScale(int value) {
        this.pendingGuiScale = ModConfig.clamp(((value + 2) / 5) * 5, 50, 100);
    }

    void closeGuiScreen() {
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(null);
        }
    }
}
