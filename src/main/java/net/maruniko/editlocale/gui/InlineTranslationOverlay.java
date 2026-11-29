package net.maruniko.editlocale.gui;

import net.maruniko.editlocale.EditLocale;
import net.maruniko.editlocale.api.TranslationService;
import net.maruniko.editlocale.core.TranslationOverlayStore;
import net.maruniko.editlocale.core.TranslationStatusResolver;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionException;

/**
 * インベントリ等の画面を開いたまま、アイテム横にツールチップ風の編集オーバーレイを重ねて表示するコントローラ。
 * ツールチップに含まれる全翻訳キーと複数行対応テキストボックス（右側に対象ごとの翻訳・リセットボタン）を
 * 一覧で表示し、長文時はテキストボックスが自動改行・縦拡張される。
 * ドラッグ移動・外周エッジリサイズ・縦スクロールに対応。
 */
public final class InlineTranslationOverlay {
    public static final InlineTranslationOverlay INSTANCE = new InlineTranslationOverlay();

    private static final int DEFAULT_WIDTH = 284;
    private static final int MIN_WIDTH = 220;
    private static final int MAX_WIDTH = 520;
    private static final int MIN_HEIGHT = 112;
    private static final int MAX_HEIGHT = 340;
    private static final int PADDING = 6;
    private static final int Z_OFFSET = 500;
    private static final int EDGE_MARGIN = 4;
    private static final int HEADER_HEIGHT = 20;
    private static final int STATUS_LINE_HEIGHT = 10;
    private static final int LINE_HEIGHT = 9;
    private static final int MIN_INPUT_HEIGHT = 18;
    private static final int MAX_INPUT_HEIGHT = 72;
    private static final int TRANSLATE_BTN_W = 34;
    private static final int RESET_BTN_W = 44;
    private static final int ROW_BTN_GAP = 3;

    private static final int EDGE_LEFT = 1;
    private static final int EDGE_RIGHT = 2;
    private static final int EDGE_TOP = 4;
    private static final int EDGE_BOTTOM = 8;

    private static final class EntryRow {
        final String key;
        final String baseEnglish;
        @Nullable
        final String initialTranslation;
        String draftText;
        boolean translating;

        MultiLineEditBox inputBox;
        Button translateButton;
        Button resetButton;

        // レイアウト計算済みキャッシュ（スクロール適用前のローカル座標）
        int relY;
        int rowHeight;
        int inputHeight;
        List<FormattedCharSequence> wrappedEnglish = List.of();

        EntryRow(String key) {
            this.key = key;
            this.baseEnglish = TranslationStatusResolver.getBaseEnglish(key);
            this.initialTranslation = TranslationStatusResolver.getCurrentTranslation(key);
            this.draftText = this.initialTranslation != null ? this.initialTranslation : "";
        }
    }

    private boolean active = false;
    private Screen hostScreen;
    private ItemStack targetStack = ItemStack.EMPTY;
    private final List<EntryRow> entries = new ArrayList<>();
    private int focusedEntryIndex = 0;
    private int scrollOffset = 0;
    private int totalContentHeight = 0;

    private long openedAtMillis = 0L;
    private boolean ignoreInitialChar = true;

    private int panelX;
    private int panelY;
    private int panelWidth = DEFAULT_WIDTH;
    private int panelHeight = 140;
    private int customHeight = 0;

    // 移動・リサイズ状態
    private boolean draggingMove = false;
    private int resizeEdges = 0;
    private double dragStartMouseX;
    private double dragStartMouseY;
    private int dragStartX;
    private int dragStartY;
    private int dragStartW;
    private int dragStartH;

    private Button settingsButton;
    private Button saveButton;
    private Button closeButton;

    private String statusMessage = "";
    private int statusColor = 0xAAAAAA;

    private InlineTranslationOverlay() {
    }

    public boolean isActive() {
        return active;
    }

    public void open(Screen screen, ItemStack stack, int anchorX, int anchorY) {
        List<String> keys = (stack != null && !stack.isEmpty())
                ? List.of(stack.getDescriptionId())
                : List.of();
        open(screen, stack, keys, anchorX, anchorY);
    }

    public void open(Screen screen, ItemStack stack, List<String> translationKeys, int anchorX, int anchorY) {
        if (translationKeys == null || translationKeys.isEmpty()) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;

        this.hostScreen = screen;
        this.targetStack = (stack != null && !stack.isEmpty()) ? stack.copy() : ItemStack.EMPTY;
        this.entries.clear();
        for (String key : translationKeys) {
            this.entries.add(new EntryRow(key));
        }
        this.focusedEntryIndex = 0;
        this.scrollOffset = 0;

        this.openedAtMillis = Util.getMillis();
        this.ignoreInitialChar = true;
        this.draggingMove = false;
        this.resizeEdges = 0;
        this.statusMessage = "";

        int maxAllowedW = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, screen.width - 12));
        this.panelWidth = Math.max(MIN_WIDTH, Math.min(this.panelWidth, maxAllowedW));

        createStaticButtons();
        rebuildEntryWidgets(font);

        EntryRow first = this.entries.get(0);
        boolean firstRegistered = TranslationStatusResolver.isRegistered(first.key);
        int desiredH = computeDesiredPanelHeight(firstRegistered ? 0 : 1);
        int maxAllowedH = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, screen.height - 12));
        this.panelHeight = Math.max(MIN_HEIGHT, Math.min(Math.max(desiredH, this.customHeight), maxAllowedH));

        int x = anchorX + 12;
        if (x + this.panelWidth > screen.width - 6) {
            x = anchorX - this.panelWidth - 12;
        }
        this.panelX = Math.max(6, Math.min(x, screen.width - this.panelWidth - 6));

        int y = anchorY - 12;
        if (y + this.panelHeight > screen.height - 6) {
            y = screen.height - this.panelHeight - 6;
        }
        this.panelY = Math.max(6, y);

        syncAllBounds(font, false);
        setFocusedEntry(0);
        this.active = true;

        // 初回オープン時に先頭キーが未登録の場合は自動でAPI翻訳を開始する
        if (!firstRegistered) {
            triggerApiTranslation(first);
        }
    }

    public void close() {
        this.active = false;
        this.draggingMove = false;
        this.resizeEdges = 0;
        this.hostScreen = null;
        this.targetStack = ItemStack.EMPTY;
        this.entries.clear();
        this.focusedEntryIndex = 0;
        this.scrollOffset = 0;
        this.statusMessage = "";
    }

    private void createStaticButtons() {
        this.settingsButton = Button.builder(Component.literal("⚙"), btn -> openConfigScreen())
                .bounds(0, 0, 16, 16)
                .tooltip(Tooltip.create(Component.translatable("screen.editlocale.edit.open_settings")))
                .build();

        this.saveButton = Button.builder(
                Component.translatable("screen.editlocale.edit.save"),
                btn -> saveAllAndClose()
        ).bounds(0, 0, 60, 18).build();

        this.closeButton = Button.builder(
                Component.translatable("screen.editlocale.edit.close"),
                btn -> close()
        ).bounds(0, 0, 60, 18).build();
    }

    private void rebuildEntryWidgets(Font font) {
        int inputW = getEntryInputWidth();
        for (int i = 0; i < this.entries.size(); i++) {
            EntryRow row = this.entries.get(i);
            row.inputHeight = computeInputHeight(font, row.draftText, inputW);
            row.inputBox = createMultiLineInput(font, row, inputW, row.inputHeight);
            row.translateButton = Button.builder(
                    Component.translatable("screen.editlocale.edit.translate_api"),
                    btn -> triggerApiTranslation(row)
            ).bounds(0, 0, TRANSLATE_BTN_W, 18).build();
            row.resetButton = Button.builder(
                    Component.translatable("screen.editlocale.edit.reset"),
                    btn -> resetEntry(row)
            ).bounds(0, 0, RESET_BTN_W, 18).build();
        }
        updateAllButtonStates();
    }

    private MultiLineEditBox createMultiLineInput(Font font, EntryRow row, int width, int height) {
        MultiLineEditBox box = new MultiLineEditBox(
                font, 0, 0, width, height,
                Component.empty(),
                Component.translatable("screen.editlocale.edit.input")
        );
        box.setCharacterLimit(1024);
        box.setValue(row.draftText);
        box.setValueListener(newVal -> {
            row.draftText = newVal;
            Font f = Minecraft.getInstance().font;
            int newH = computeInputHeight(f, newVal, getEntryInputWidth());
            if (newH != row.inputHeight) {
                row.inputHeight = newH;
                box.setHeight(newH);
                relayoutAfterContentChange(f);
            }
        });
        return box;
    }

    private int getInnerWidth() {
        return this.panelWidth - PADDING * 2;
    }

    private int getScrollbarReserve() {
        return isScrollable() ? 5 : 0;
    }

    private int getEntryAreaWidth() {
        return Math.max(120, getInnerWidth() - getScrollbarReserve());
    }

    private int getEntryInputWidth() {
        return Math.max(70, getEntryAreaWidth() - TRANSLATE_BTN_W - RESET_BTN_W - ROW_BTN_GAP * 2);
    }

    private int computeInputHeight(Font font, String text, int boxWidth) {
        int textAreaW = Math.max(24, boxWidth - 10);
        int visualLines = 1;
        if (text != null && !text.isEmpty()) {
            String[] hardLines = text.split("\n", -1);
            int total = 0;
            for (String hard : hardLines) {
                if (hard.isEmpty()) {
                    total += 1;
                } else {
                    total += Math.max(1, font.split(Component.literal(hard), textAreaW).size());
                }
            }
            visualLines = Math.max(1, total);
        }
        int h = MIN_INPUT_HEIGHT + (visualLines - 1) * LINE_HEIGHT;
        return Math.max(MIN_INPUT_HEIGHT, Math.min(h, MAX_INPUT_HEIGHT));
    }

    private int getListTopY() {
        return this.panelY + PADDING + HEADER_HEIGHT + 4;
    }

    private int getStatusLineCount() {
        if (isAnyTranslating()) {
            return 1;
        }
        if (this.statusMessage.isEmpty()) {
            return 0;
        }
        return this.statusMessage.split("\n", -1).length;
    }

    private int getFooterHeight(int statusLines) {
        int base = 4 + 18 + PADDING; // divider + buttons + bottom padding
        if (statusLines > 0) {
            base += 4 + statusLines * STATUS_LINE_HEIGHT;
        }
        return base;
    }

    private int getListBottomY() {
        return this.panelY + this.panelHeight - getFooterHeight(getStatusLineCount());
    }

    private int getViewportHeight() {
        return Math.max(24, getListBottomY() - getListTopY());
    }

    private boolean isScrollable() {
        return this.totalContentHeight > getViewportHeight();
    }

    private int computeDesiredPanelHeight(int statusLines) {
        int headerAndDiv = PADDING + HEADER_HEIGHT + 4;
        int footer = getFooterHeight(statusLines);
        int contentH = Math.max(48, this.totalContentHeight);
        return headerAndDiv + contentH + footer;
    }

    private void layoutEntries(Font font, boolean recreateInputs) {
        int areaW = getEntryAreaWidth();
        int inputW = getEntryInputWidth();
        int curY = 0;

        for (EntryRow row : this.entries) {
            row.relY = curY;
            // 原文 (en_us) は最大2行まで折り返し
            List<FormattedCharSequence> wrapped = font.split(Component.literal("en_us: " + row.baseEnglish), areaW);
            row.wrappedEnglish = wrapped.size() > 2 ? wrapped.subList(0, 2) : wrapped;

            int newInputH = computeInputHeight(font, row.draftText, inputW);
            row.inputHeight = newInputH;

            if (recreateInputs || row.inputBox == null) {
                boolean wasFocused = row.inputBox != null && row.inputBox.isFocused();
                row.inputBox = createMultiLineInput(font, row, inputW, newInputH);
                row.inputBox.setFocused(wasFocused);
            } else {
                row.inputBox.setWidth(inputW);
                row.inputBox.setHeight(newInputH);
            }

            int keyH = 10;
            int enH = Math.max(1, row.wrappedEnglish.size()) * LINE_HEIGHT + 2;
            int rowH = keyH + enH + Math.max(newInputH, 18) + 6;
            row.rowHeight = rowH;
            curY += rowH;
        }
        this.totalContentHeight = Math.max(0, curY - 2);
    }

    private void syncAllBounds(Font font, boolean recreateInputs) {
        layoutEntries(font, recreateInputs);

        int maxScroll = Math.max(0, this.totalContentHeight - getViewportHeight());
        this.scrollOffset = Math.max(0, Math.min(this.scrollOffset, maxScroll));

        if (this.settingsButton != null) {
            this.settingsButton.setPosition(this.panelX + this.panelWidth - PADDING - 16, this.panelY + PADDING);
        }

        int listTop = getListTopY();
        int contentX = this.panelX + PADDING;
        int inputW = getEntryInputWidth();

        for (EntryRow row : this.entries) {
            int rowTop = listTop + row.relY - this.scrollOffset;
            int inputY = rowTop + 10 + Math.max(1, row.wrappedEnglish.size()) * LINE_HEIGHT + 2;

            if (row.inputBox != null) {
                row.inputBox.setPosition(contentX, inputY);
            }
            int btnX = contentX + inputW + ROW_BTN_GAP;
            if (row.translateButton != null) {
                row.translateButton.setPosition(btnX, inputY);
            }
            if (row.resetButton != null) {
                row.resetButton.setPosition(btnX + TRANSLATE_BTN_W + ROW_BTN_GAP, inputY);
            }
        }

        // フッターボタン（保存 / 閉じる）
        int footerTop = getListBottomY() + 4;
        int innerW = getInnerWidth();
        int gap = 6;
        int btnW = (innerW - gap) / 2;
        if (this.saveButton != null) {
            this.saveButton.setPosition(contentX, footerTop);
            this.saveButton.setWidth(btnW);
        }
        if (this.closeButton != null) {
            this.closeButton.setPosition(contentX + btnW + gap, footerTop);
            this.closeButton.setWidth(innerW - btnW - gap);
        }
    }

    private void relayoutAfterContentChange(Font font) {
        if (this.hostScreen == null) {
            return;
        }
        layoutEntries(font, false);
        int desired = computeDesiredPanelHeight(getStatusLineCount());
        int maxH = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, this.hostScreen.height - 12));
        this.panelHeight = Math.max(MIN_HEIGHT, Math.min(Math.max(desired, this.customHeight), maxH));
        if (this.panelY + this.panelHeight > this.hostScreen.height - 6) {
            this.panelY = Math.max(6, this.hostScreen.height - this.panelHeight - 6);
        }
        syncAllBounds(font, false);
    }

    private void setFocusedEntry(int index) {
        if (this.entries.isEmpty()) {
            return;
        }
        int clamped = Math.max(0, Math.min(index, this.entries.size() - 1));
        this.focusedEntryIndex = clamped;
        for (int i = 0; i < this.entries.size(); i++) {
            EntryRow row = this.entries.get(i);
            if (row.inputBox != null) {
                row.inputBox.setFocused(i == clamped);
            }
        }
        ensureEntryVisible(clamped);
    }

    private void ensureEntryVisible(int index) {
        if (index < 0 || index >= this.entries.size()) {
            return;
        }
        EntryRow row = this.entries.get(index);
        int viewH = getViewportHeight();
        if (row.relY < this.scrollOffset) {
            this.scrollOffset = row.relY;
        } else if (row.relY + row.rowHeight > this.scrollOffset + viewH) {
            this.scrollOffset = (row.relY + row.rowHeight) - viewH;
        }
        int maxScroll = Math.max(0, this.totalContentHeight - viewH);
        this.scrollOffset = Math.max(0, Math.min(this.scrollOffset, maxScroll));
        syncAllBounds(Minecraft.getInstance().font, false);
    }

    private boolean isAnyTranslating() {
        for (EntryRow row : this.entries) {
            if (row.translating) {
                return true;
            }
        }
        return false;
    }

    private void updateAllButtonStates() {
        boolean anyTranslating = isAnyTranslating();
        if (this.saveButton != null) {
            this.saveButton.active = !anyTranslating;
        }
        for (EntryRow row : this.entries) {
            if (row.translateButton != null) {
                row.translateButton.active = !row.translating;
            }
            if (row.resetButton != null) {
                row.resetButton.active = !row.translating && TranslationOverlayStore.INSTANCE.has(row.key);
            }
        }
    }

    private void saveAllAndClose() {
        if (isAnyTranslating()) {
            return;
        }
        int savedCount = 0;
        for (EntryRow row : this.entries) {
            String value = row.draftText.trim();
            if (value.isEmpty()) {
                continue;
            }
            String initial = row.initialTranslation != null ? row.initialTranslation : "";
            if (!value.equals(initial) || !TranslationStatusResolver.isRegistered(row.key)) {
                TranslationOverlayStore.INSTANCE.put(row.key, value);
                savedCount++;
            }
        }
        if (savedCount == 0 && this.entries.size() == 1 && this.entries.get(0).draftText.trim().isEmpty()) {
            setStatus(Component.translatable("screen.editlocale.status.empty_error").getString(), 0xFF6666);
            relayoutAfterContentChange(Minecraft.getInstance().font);
            return;
        }
        close();
    }

    private void resetEntry(EntryRow row) {
        if (row.translating) {
            return;
        }
        TranslationOverlayStore.INSTANCE.remove(row.key);
        String restored = TranslationStatusResolver.getCurrentTranslation(row.key);
        row.draftText = restored != null ? restored : "";
        if (row.inputBox != null) {
            row.inputBox.setValue(row.draftText);
        }
        updateAllButtonStates();
        relayoutAfterContentChange(Minecraft.getInstance().font);
    }

    private void triggerApiTranslation(EntryRow row) {
        if (row.translating) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        row.translating = true;
        updateAllButtonStates();
        setStatus(Component.translatable("screen.editlocale.status.translating").getString(), 0xFFD966);
        relayoutAfterContentChange(mc.font);

        String keySnapshot = row.key;
        TranslationService.INSTANCE.translate(keySnapshot, row.baseEnglish)
                .whenComplete((translated, throwable) -> mc.execute(() -> {
                    if (!this.active || !this.entries.contains(row)) {
                        return;
                    }
                    row.translating = false;
                    updateAllButtonStates();

                    if (throwable != null) {
                        Throwable cause = throwable instanceof CompletionException && throwable.getCause() != null
                                ? throwable.getCause()
                                : throwable;
                        String msg = cause.getMessage() != null && !cause.getMessage().isBlank()
                                ? cause.getMessage()
                                : cause.getClass().getSimpleName();
                        EditLocale.LOGGER.warn("Inline translation failed for '{}': {}", keySnapshot, msg);
                        setStatus(Component.translatable("screen.editlocale.status.api_error", msg).getString(), 0xFF6666);
                        relayoutAfterContentChange(mc.font);
                    } else {
                        String trimmed = translated != null ? translated.trim() : "";
                        if (trimmed.isEmpty()) {
                            setStatus(Component.translatable("screen.editlocale.status.api_error", "Empty response").getString(), 0xFF6666);
                            relayoutAfterContentChange(mc.font);
                            return;
                        }
                        row.draftText = trimmed;
                        if (row.inputBox != null) {
                            row.inputBox.setValue(trimmed);
                        }
                        if (!isAnyTranslating()) {
                            setStatus(Component.translatable("screen.editlocale.status.api_done").getString(), 0x93C47D);
                        }
                        relayoutAfterContentChange(mc.font);
                    }
                }));
    }

    private void openConfigScreen() {
        Minecraft mc = Minecraft.getInstance();
        Screen parent = this.hostScreen;
        close();
        if (parent != null) {
            mc.setScreen(new EditLocaleConfigScreen(parent));
        }
    }

    private void setStatus(String message, int color) {
        this.statusMessage = message;
        this.statusColor = color;
    }

    private int detectResizeEdges(double mouseX, double mouseY) {
        int x0 = this.panelX;
        int y0 = this.panelY;
        int x1 = this.panelX + this.panelWidth;
        int y1 = this.panelY + this.panelHeight;

        if (mouseX < x0 - EDGE_MARGIN || mouseX > x1 + EDGE_MARGIN
                || mouseY < y0 - EDGE_MARGIN || mouseY > y1 + EDGE_MARGIN) {
            return 0;
        }

        int edges = 0;
        if (Math.abs(mouseX - x0) <= EDGE_MARGIN) {
            edges |= EDGE_LEFT;
        } else if (Math.abs(mouseX - x1) <= EDGE_MARGIN) {
            edges |= EDGE_RIGHT;
        }
        if (Math.abs(mouseY - y0) <= EDGE_MARGIN) {
            edges |= EDGE_TOP;
        } else if (Math.abs(mouseY - y1) <= EDGE_MARGIN) {
            edges |= EDGE_BOTTOM;
        }
        return edges;
    }

    // ===== Event Handlers =====

    public static void onScreenRenderPost(ScreenEvent.Render.Post event) {
        INSTANCE.render(event);
    }

    public static void onRenderTooltipPre(RenderTooltipEvent.Pre event) {
        if (INSTANCE.active) {
            event.setCanceled(true);
        }
    }

    public static void onKeyPressedPre(ScreenEvent.KeyPressed.Pre event) {
        INSTANCE.handleKeyPressed(event);
    }

    public static void onCharTypedPre(ScreenEvent.CharacterTyped.Pre event) {
        INSTANCE.handleCharTyped(event);
    }

    public static void onMousePressedPre(ScreenEvent.MouseButtonPressed.Pre event) {
        INSTANCE.handleMousePressed(event);
    }

    public static void onMouseDraggedPre(ScreenEvent.MouseDragged.Pre event) {
        INSTANCE.handleMouseDragged(event);
    }

    public static void onMouseReleasedPre(ScreenEvent.MouseButtonReleased.Pre event) {
        INSTANCE.handleMouseReleased(event);
    }

    public static void onMouseScrolledPre(ScreenEvent.MouseScrolled.Pre event) {
        INSTANCE.handleMouseScrolled(event);
    }

    public static void onScreenClosing(ScreenEvent.Closing event) {
        if (INSTANCE.active && event.getScreen() == INSTANCE.hostScreen) {
            INSTANCE.close();
        }
    }

    private void render(ScreenEvent.Render.Post event) {
        if (!active || event.getScreen() != hostScreen) {
            return;
        }

        GuiGraphics guiGraphics = event.getGuiGraphics();
        Font font = Minecraft.getInstance().font;
        int mouseX = event.getMouseX();
        int mouseY = event.getMouseY();
        float partialTick = event.getPartialTick();

        int hoverEdges = this.resizeEdges != 0 ? this.resizeEdges : detectResizeEdges(mouseX, mouseY);

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(0.0F, 0.0F, Z_OFFSET);

        int x0 = panelX;
        int y0 = panelY;
        int x1 = panelX + panelWidth;
        int y1 = panelY + panelHeight;

        // Minecraft ツールチップ風のダーク背景 + 紫枠グラデーション（リサイズ対象エッジはハイライト）
        guiGraphics.fill(x0 - 1, y0, x1 + 1, y1, 0xF0100010);
        guiGraphics.fill(x0, y0 - 1, x1, y1 + 1, 0xF0100010);

        int topColor = (hoverEdges & EDGE_TOP) != 0 ? 0xFF7CC4FF : 0xFF5000FF;
        int bottomColor = (hoverEdges & EDGE_BOTTOM) != 0 ? 0xFF7CC4FF : 0xFF28007F;
        int leftTopColor = (hoverEdges & EDGE_LEFT) != 0 ? 0xFF7CC4FF : 0xFF5000FF;
        int leftBottomColor = (hoverEdges & EDGE_LEFT) != 0 ? 0xFF7CC4FF : 0xFF28007F;
        int rightTopColor = (hoverEdges & EDGE_RIGHT) != 0 ? 0xFF7CC4FF : 0xFF5000FF;
        int rightBottomColor = (hoverEdges & EDGE_RIGHT) != 0 ? 0xFF7CC4FF : 0xFF28007F;

        guiGraphics.fillGradient(x0, y0, x1, y0 + 1, topColor, topColor);
        guiGraphics.fillGradient(x0, y1 - 1, x1, y1, bottomColor, bottomColor);
        guiGraphics.fillGradient(x0, y0, x0 + 1, y1, leftTopColor, leftBottomColor);
        guiGraphics.fillGradient(x1 - 1, y0, x1, y1, rightTopColor, rightBottomColor);

        if ((hoverEdges & EDGE_TOP) != 0) {
            guiGraphics.fill(x0, y0, x1, y0 + 2, 0xCC7CC4FF);
        }
        if ((hoverEdges & EDGE_BOTTOM) != 0) {
            guiGraphics.fill(x0, y1 - 2, x1, y1, 0xCC7CC4FF);
        }
        if ((hoverEdges & EDGE_LEFT) != 0) {
            guiGraphics.fill(x0, y0, x0 + 2, y1, 0xCC7CC4FF);
        }
        if ((hoverEdges & EDGE_RIGHT) != 0) {
            guiGraphics.fill(x1 - 2, y0, x1, y1, 0xCC7CC4FF);
        }

        // 右下コーナーのリサイズグリップ
        int gripColor = hoverEdges != 0 ? 0xFF7CC4FF : 0x808E92A4;
        guiGraphics.fill(x1 - 5, y1 - 2, x1 - 2, y1 - 1, gripColor);
        guiGraphics.fill(x1 - 2, y1 - 5, x1 - 1, y1 - 2, gripColor);

        int contentX = x0 + PADDING;
        int innerW = getInnerWidth();

        // ===== ヘッダー =====
        boolean hasItemIcon = !targetStack.isEmpty();
        if (hasItemIcon) {
            guiGraphics.renderItem(targetStack, contentX, y0 + PADDING);
        }
        int titleX = hasItemIcon ? contentX + 20 : contentX;
        int titleMaxW = Math.max(40, innerW - (hasItemIcon ? 20 : 0) - 20);
        EntryRow first = this.entries.get(0);
        String headerName = !first.draftText.isBlank() ? first.draftText : first.baseEnglish;
        if (this.entries.size() > 1) {
            headerName = headerName + " (" + this.entries.size() + ")";
        }
        guiGraphics.drawString(
                font,
                truncate(font, headerName, titleMaxW),
                titleX,
                y0 + PADDING + 4,
                0xFFFFFF,
                false
        );

        if (this.settingsButton != null) {
            this.settingsButton.render(guiGraphics, mouseX, mouseY, partialTick);
        }

        int listTop = getListTopY();
        int listBottom = getListBottomY();
        guiGraphics.fill(contentX, listTop - 3, x1 - PADDING, listTop - 2, 0x40A0A8C0);

        // ===== 全キー一覧エリア（スクロール・クリッピング対応） =====
        guiGraphics.enableScissor(x0 + 2, listTop, x1 - 2, listBottom);
        int areaW = getEntryAreaWidth();
        int inputW = getEntryInputWidth();

        for (int i = 0; i < this.entries.size(); i++) {
            EntryRow row = this.entries.get(i);
            int rowTop = listTop + row.relY - this.scrollOffset;
            int rowBottom = rowTop + row.rowHeight;
            if (rowBottom < listTop || rowTop > listBottom) {
                continue;
            }

            // キー名
            guiGraphics.drawString(
                    font,
                    truncate(font, row.key, areaW),
                    contentX,
                    rowTop,
                    0x8E92A4,
                    false
            );

            // 原文 (en_us: 最大2行)
            int enY = rowTop + 10;
            for (FormattedCharSequence line : row.wrappedEnglish) {
                guiGraphics.drawString(font, line, contentX, enY, 0xA8C7FA, false);
                enY += LINE_HEIGHT;
            }

            // 複数行テキストボックス + 右側の翻訳・リセットボタン
            if (row.inputBox != null) {
                row.inputBox.render(guiGraphics, mouseX, mouseY, partialTick);
            }
            if (row.translateButton != null) {
                row.translateButton.render(guiGraphics, mouseX, mouseY, partialTick);
            }
            if (row.resetButton != null) {
                row.resetButton.render(guiGraphics, mouseX, mouseY, partialTick);
            }

            // 該当行の翻訳中インジケータ（シマーバー）
            if (row.translating && row.inputBox != null) {
                int barY = row.inputBox.getY() + row.inputBox.getHeight() + 1;
                guiGraphics.fill(contentX, barY, contentX + inputW, barY + 2, 0xFF2A2640);
                int segW = Math.min(44, Math.max(20, inputW / 4));
                long periodMs = 1200L;
                double phase = (Util.getMillis() % periodMs) / (double) periodMs;
                double pos = phase < 0.5 ? (phase * 2.0) : ((1.0 - phase) * 2.0);
                int segX = contentX + (int) Math.round(pos * (inputW - segW));
                guiGraphics.fill(segX, barY, segX + segW, barY + 2, 0xFF56D39A);
            }

            // エントリ間区切り線
            if (i < this.entries.size() - 1) {
                guiGraphics.fill(contentX, rowBottom - 2, contentX + areaW, rowBottom - 1, 0x28A0A8C0);
            }
        }
        guiGraphics.disableScissor();

        // スクロールバー
        if (isScrollable()) {
            int trackH = listBottom - listTop;
            int barX = x1 - PADDING - 2;
            guiGraphics.fill(barX, listTop, barX + 2, listBottom, 0x35FFFFFF);
            int thumbH = Math.max(14, trackH * trackH / Math.max(1, this.totalContentHeight));
            int maxScroll = Math.max(1, this.totalContentHeight - trackH);
            int thumbY = listTop + (trackH - thumbH) * this.scrollOffset / maxScroll;
            guiGraphics.fill(barX, thumbY, barX + 2, thumbY + thumbH, 0xCC7CC4FF);
        }

        // ===== フッター =====
        guiGraphics.fill(contentX, listBottom + 1, x1 - PADDING, listBottom + 2, 0x40A0A8C0);
        if (this.saveButton != null) {
            this.saveButton.render(guiGraphics, mouseX, mouseY, partialTick);
        }
        if (this.closeButton != null) {
            this.closeButton.render(guiGraphics, mouseX, mouseY, partialTick);
        }

        // ステータス表示（\n 改行対応 + 翻訳中ドットアニメーション）
        int statusY = listBottom + 4 + 18 + 4;
        if (isAnyTranslating()) {
            int dots = (int) ((Util.getMillis() / 350L) % 4);
            String baseText = statusMessage.endsWith("...")
                    ? statusMessage.substring(0, statusMessage.length() - 3)
                    : statusMessage;
            String animated = baseText + ".".repeat(dots);
            guiGraphics.drawString(font, truncate(font, animated, innerW), contentX, statusY, 0xFFD966, false);
        } else if (!statusMessage.isEmpty()) {
            String[] lines = statusMessage.split("\n", -1);
            int lineY = statusY;
            for (String line : lines) {
                if (lineY + STATUS_LINE_HEIGHT > y1 - 2) {
                    break;
                }
                guiGraphics.drawString(font, truncate(font, line, innerW), contentX, lineY, statusColor, false);
                lineY += STATUS_LINE_HEIGHT;
            }
        }

        guiGraphics.pose().popPose();
    }

    private void handleKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (!active || event.getScreen() != hostScreen) {
            return;
        }

        int keyCode = event.getKeyCode();
        int modifiers = event.getModifiers();
        boolean shift = (modifiers & GLFW.GLFW_MOD_SHIFT) != 0;

        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && !shift) {
            saveAllAndClose();
            event.setCanceled(true);
            return;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            close();
            event.setCanceled(true);
            return;
        }
        if (keyCode == GLFW.GLFW_KEY_TAB && this.entries.size() > 1) {
            int size = this.entries.size();
            int next = (this.focusedEntryIndex + (shift ? -1 : 1) + size) % size;
            setFocusedEntry(next);
            event.setCanceled(true);
            return;
        }

        if (this.focusedEntryIndex >= 0 && this.focusedEntryIndex < this.entries.size()) {
            EntryRow row = this.entries.get(this.focusedEntryIndex);
            if (row.inputBox != null) {
                row.inputBox.keyPressed(keyCode, event.getScanCode(), modifiers);
            }
        }
        event.setCanceled(true);
    }

    private void handleCharTyped(ScreenEvent.CharacterTyped.Pre event) {
        if (!active || event.getScreen() != hostScreen) {
            return;
        }
        if (this.ignoreInitialChar) {
            this.ignoreInitialChar = false;
            if (Util.getMillis() - this.openedAtMillis < 50L) {
                event.setCanceled(true);
                return;
            }
        }
        if (this.focusedEntryIndex >= 0 && this.focusedEntryIndex < this.entries.size()) {
            EntryRow row = this.entries.get(this.focusedEntryIndex);
            if (row.inputBox != null) {
                row.inputBox.charTyped(event.getCodePoint(), event.getModifiers());
            }
        }
        event.setCanceled(true);
    }

    private void handleMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!active || event.getScreen() != hostScreen) {
            return;
        }

        double mouseX = event.getMouseX();
        double mouseY = event.getMouseY();
        int button = event.getButton();

        // 1. 外周エッジ上ならリサイズ開始
        int edges = detectResizeEdges(mouseX, mouseY);
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && edges != 0) {
            this.resizeEdges = edges;
            this.draggingMove = false;
            this.dragStartMouseX = mouseX;
            this.dragStartMouseY = mouseY;
            this.dragStartX = this.panelX;
            this.dragStartY = this.panelY;
            this.dragStartW = this.panelWidth;
            this.dragStartH = this.panelHeight;
            event.setCanceled(true);
            return;
        }

        boolean inside = mouseX >= panelX && mouseX <= panelX + panelWidth
                && mouseY >= panelY && mouseY <= panelY + panelHeight;

        if (!inside) {
            close();
            event.setCanceled(true);
            return;
        }

        // 2. 固定ボタン（⚙ / 保存 / 閉じる）
        if (this.settingsButton != null && this.settingsButton.mouseClicked(mouseX, mouseY, button)) {
            event.setCanceled(true);
            return;
        }
        if (this.saveButton != null && this.saveButton.mouseClicked(mouseX, mouseY, button)) {
            event.setCanceled(true);
            return;
        }
        if (this.closeButton != null && this.closeButton.mouseClicked(mouseX, mouseY, button)) {
            event.setCanceled(true);
            return;
        }

        // 3. スクロール領域内のエントリ操作（各行の入力欄・翻訳・リセットボタン）
        int listTop = getListTopY();
        int listBottom = getListBottomY();
        if (mouseY >= listTop && mouseY <= listBottom) {
            for (int i = 0; i < this.entries.size(); i++) {
                EntryRow row = this.entries.get(i);
                if (row.translateButton != null && row.translateButton.mouseClicked(mouseX, mouseY, button)) {
                    setFocusedEntry(i);
                    event.setCanceled(true);
                    return;
                }
                if (row.resetButton != null && row.resetButton.mouseClicked(mouseX, mouseY, button)) {
                    setFocusedEntry(i);
                    event.setCanceled(true);
                    return;
                }
                if (row.inputBox != null && row.inputBox.mouseClicked(mouseX, mouseY, button)) {
                    setFocusedEntry(i);
                    event.setCanceled(true);
                    return;
                }
            }
        }

        // 4. パネル内の空き領域（ヘッダーや余白）の左ドラッグで移動開始
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            this.draggingMove = true;
            this.resizeEdges = 0;
            this.dragStartMouseX = mouseX;
            this.dragStartMouseY = mouseY;
            this.dragStartX = this.panelX;
            this.dragStartY = this.panelY;
        }

        event.setCanceled(true);
    }

    private void handleMouseDragged(ScreenEvent.MouseDragged.Pre event) {
        if (!active || event.getScreen() != hostScreen) {
            return;
        }

        double mouseX = event.getMouseX();
        double mouseY = event.getMouseY();

        if (this.draggingMove) {
            int dx = (int) Math.round(mouseX - this.dragStartMouseX);
            int dy = (int) Math.round(mouseY - this.dragStartMouseY);
            this.panelX = Math.max(6, Math.min(this.dragStartX + dx, hostScreen.width - this.panelWidth - 6));
            this.panelY = Math.max(6, Math.min(this.dragStartY + dy, hostScreen.height - this.panelHeight - 6));
            syncAllBounds(Minecraft.getInstance().font, false);
            event.setCanceled(true);
            return;
        }

        if (this.resizeEdges != 0) {
            int dx = (int) Math.round(mouseX - this.dragStartMouseX);
            int dy = (int) Math.round(mouseY - this.dragStartMouseY);

            int maxW = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, hostScreen.width - 12));
            int maxH = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, hostScreen.height - 12));

            int newX = this.dragStartX;
            int newY = this.dragStartY;
            int newW = this.dragStartW;
            int newH = this.dragStartH;

            if ((this.resizeEdges & EDGE_RIGHT) != 0) {
                int availW = Math.min(maxW, hostScreen.width - 6 - this.dragStartX);
                newW = Math.max(MIN_WIDTH, Math.min(this.dragStartW + dx, availW));
            } else if ((this.resizeEdges & EDGE_LEFT) != 0) {
                int rightEdge = this.dragStartX + this.dragStartW;
                int minX = Math.max(6, rightEdge - maxW);
                int maxX = rightEdge - MIN_WIDTH;
                newX = Math.max(minX, Math.min(this.dragStartX + dx, maxX));
                newW = rightEdge - newX;
            }

            if ((this.resizeEdges & EDGE_BOTTOM) != 0) {
                int availH = Math.min(maxH, hostScreen.height - 6 - this.dragStartY);
                newH = Math.max(MIN_HEIGHT, Math.min(this.dragStartH + dy, availH));
                this.customHeight = newH;
            } else if ((this.resizeEdges & EDGE_TOP) != 0) {
                int bottomEdge = this.dragStartY + this.dragStartH;
                int minY = Math.max(6, bottomEdge - maxH);
                int maxY = bottomEdge - MIN_HEIGHT;
                newY = Math.max(minY, Math.min(this.dragStartY + dy, maxY));
                newH = bottomEdge - newY;
                this.customHeight = newH;
            }

            boolean widthChanged = (newW != this.panelWidth);
            this.panelX = newX;
            this.panelY = newY;
            this.panelWidth = newW;
            this.panelHeight = newH;
            syncAllBounds(Minecraft.getInstance().font, widthChanged);
            event.setCanceled(true);
            return;
        }

        // テキスト選択ドラッグをフォーカス中入力欄へ転送
        if (this.focusedEntryIndex >= 0 && this.focusedEntryIndex < this.entries.size()) {
            EntryRow row = this.entries.get(this.focusedEntryIndex);
            if (row.inputBox != null && row.inputBox.mouseDragged(
                    mouseX, mouseY, event.getMouseButton(), event.getDragX(), event.getDragY())) {
                event.setCanceled(true);
            }
        }
    }

    private void handleMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        if (!active || event.getScreen() != hostScreen) {
            return;
        }
        if (this.draggingMove || this.resizeEdges != 0) {
            this.draggingMove = false;
            this.resizeEdges = 0;
            event.setCanceled(true);
            return;
        }
        if (this.focusedEntryIndex >= 0 && this.focusedEntryIndex < this.entries.size()) {
            EntryRow row = this.entries.get(this.focusedEntryIndex);
            if (row.inputBox != null) {
                row.inputBox.mouseReleased(event.getMouseX(), event.getMouseY(), event.getButton());
            }
        }
    }

    private void handleMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        if (!active || event.getScreen() != hostScreen) {
            return;
        }
        double mouseX = event.getMouseX();
        double mouseY = event.getMouseY();
        boolean inside = mouseX >= panelX && mouseX <= panelX + panelWidth
                && mouseY >= panelY && mouseY <= panelY + panelHeight;
        if (inside && isScrollable()) {
            double deltaY = event.getScrollDeltaY();
            int maxScroll = Math.max(0, this.totalContentHeight - getViewportHeight());
            int step = 18;
            if (deltaY > 0) {
                this.scrollOffset = Math.max(0, this.scrollOffset - step);
            } else if (deltaY < 0) {
                this.scrollOffset = Math.min(maxScroll, this.scrollOffset + step);
            }
            syncAllBounds(Minecraft.getInstance().font, false);
            event.setCanceled(true);
        }
    }

    private String truncate(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) {
            return text;
        }
        return font.plainSubstrByWidth(text, Math.max(0, maxWidth - font.width("..."))) + "...";
    }
}
