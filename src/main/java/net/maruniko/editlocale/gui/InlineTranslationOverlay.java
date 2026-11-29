package net.maruniko.editlocale.gui;

import net.maruniko.editlocale.EditLocale;
import net.maruniko.editlocale.api.TranslationService;
import net.maruniko.editlocale.core.LanguageSnapshotManager;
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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;

/**
 * インベントリ等の画面を開いたまま、アイテム横にツールチップ風の編集オーバーレイを重ねて表示するコントローラ。
 * - ヘッダー: アイコン / アイテム名 / アイテムID / [P](プレビュー切替) [⚙](設定) [×](閉じる)
 * - メイン項目: 英語名（自動折り返し） + 自動改行拡張テキストボックス（文字数制限表示なし） + [翻訳] [リセット]
 * - サブ項目(複数キー時): ドロップダウン枠（全翻訳済み=緑矢印 / 未翻訳あり=オレンジ矢印）＋ 枠外に件数 (1/N)
 *   ドロップダウン展開時はオーバーレイ全体の高さを自動拡張し、必要に応じてクリック＆ドラッグ操作可能なスクロールバーを表示
 * - プレビュー別枠: オーバーレイの横（右、狭ければ左）に保存前の編集内容を反映したツールチップをリアルタイム表示
 * - フッター: 左下 modId / 右下 [保存]
 * - ドラッグ移動・外周エッジリサイズに対応
 */
public final class InlineTranslationOverlay {
    public static final InlineTranslationOverlay INSTANCE = new InlineTranslationOverlay();

    private static final int DEFAULT_WIDTH = 286;
    private static final int MIN_WIDTH = 224;
    private static final int MAX_WIDTH = 540;
    private static final int PADDING = 6;
    private static final int Z_OFFSET = 500;
    private static final int EDGE_MARGIN = 4;
    private static final int LINE_HEIGHT = 9;
    private static final int MIN_INPUT_HEIGHT = 18;
    private static final int MAX_INPUT_HEIGHT = 108;
    private static final int TRANSLATE_BTN_W = 34;
    private static final int RESET_BTN_W = 44;
    private static final int ROW_BTN_GAP = 3;
    private static final int DROPDOWN_HEADER_H = 16;
    private static final int DROPDOWN_SCROLLBAR_W = 6;
    private static final int MAX_DROPDOWN_VIEW_H = 120;
    private static final int STATUS_LINE_HEIGHT = 10;
    private static final int PREVIEW_GAP = 6;
    private static final int PREVIEW_MAX_WIDTH = 220;

    private static final int COLOR_TRANSLATED_BAR = 0xFF56D39A;   // 緑
    private static final int COLOR_UNTRANSLATED_BAR = 0xFFFFA94D; // オレンジ

    private static final int EDGE_LEFT = 1;
    private static final int EDGE_RIGHT = 2;
    private static final int EDGE_TOP = 4;
    private static final int EDGE_BOTTOM = 8;

    private static final class KeyEntry {
        final String key;
        final String baseEnglish;
        @Nullable
        final String initialTranslation;
        String draftText;
        boolean translating;

        int dropdownRelY;
        int dropdownRowH;
        List<FormattedCharSequence> dropdownWrappedLabel = List.of();

        KeyEntry(String key) {
            this.key = key;
            this.baseEnglish = TranslationStatusResolver.getBaseEnglish(key);
            this.initialTranslation = TranslationStatusResolver.getCurrentTranslation(key);
            this.draftText = this.initialTranslation != null ? this.initialTranslation : "";
        }

        boolean isEffectivelyTranslated() {
            return TranslationStatusResolver.isRegistered(this.key) || !this.draftText.trim().isEmpty();
        }
    }

    private boolean active = false;
    private Screen hostScreen;
    private ItemStack targetStack = ItemStack.EMPTY;
    private String itemIdDisplay = "";
    private String modIdDisplay = "";

    private KeyEntry primaryEntry;
    private final List<KeyEntry> subEntries = new ArrayList<>();
    private List<FormattedText> previewSourceLines = List.of();
    private int selectedSubIndex = 0;
    private boolean dropdownOpen = false;
    private int dropdownScrollOffset = 0;
    private int dropdownTotalContentH = 0;
    private int dropdownViewH = 0;

    // プレビュー表示状態（セッション中維持）
    private boolean previewEnabled = true;
    private int lastPreviewX;
    private int lastPreviewY;
    private int lastPreviewW;
    private int lastPreviewH;

    // フォーカス対象: 0 = メイン入力欄, 1 = サブ入力欄
    private int activeInputSlot = 0;

    private long openedAtMillis = 0L;
    private boolean ignoreInitialChar = true;

    private int panelX;
    private int panelY;
    private int panelWidth = DEFAULT_WIDTH;
    private int panelHeight = 130;
    private int customHeight = 0;

    // 移動・リサイズ・スクロールバードラッグ状態
    private boolean draggingMove = false;
    private boolean draggingScrollbar = false;
    private int resizeEdges = 0;
    private double dragStartMouseX;
    private double dragStartMouseY;
    private int dragStartX;
    private int dragStartY;
    private int dragStartW;
    private int dragStartH;
    private int dragStartScroll;

    // ウィジェット
    private Button previewButton;
    private Button settingsButton;
    private Button closeXButton;
    private Button saveButton;

    private MultiLineEditBox primaryInput;
    private Button primaryTranslateBtn;
    private Button primaryResetBtn;
    private int primaryInputHeight = MIN_INPUT_HEIGHT;
    private List<FormattedCharSequence> wrappedPrimaryEnglish = List.of();

    private MultiLineEditBox subInput;
    private Button subTranslateBtn;
    private Button subResetBtn;
    private int subInputHeight = MIN_INPUT_HEIGHT;
    private List<FormattedCharSequence> wrappedSubEnglish = List.of();

    // レイアウト計算済み座標
    private int primaryEnglishY;
    private int primaryInputY;
    private int dropdownHeaderY;
    private int dropdownBoxWidth;
    private int dropdownListY;
    private int subEnglishY;
    private int subInputY;
    private int footerY;
    private int statusY;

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
        open(screen, stack, keys, List.of(), anchorX, anchorY);
    }

    public void open(
            Screen screen,
            ItemStack stack,
            List<String> translationKeys,
            List<FormattedText> previewLines,
            int anchorX,
            int anchorY
    ) {
        if (translationKeys == null || translationKeys.isEmpty()) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;

        this.hostScreen = screen;
        this.targetStack = (stack != null && !stack.isEmpty()) ? stack.copy() : ItemStack.EMPTY;
        this.primaryEntry = new KeyEntry(translationKeys.get(0));
        this.subEntries.clear();
        for (int i = 1; i < translationKeys.size(); i++) {
            this.subEntries.add(new KeyEntry(translationKeys.get(i)));
        }
        if (previewLines != null && !previewLines.isEmpty()) {
            this.previewSourceLines = List.copyOf(previewLines);
        } else {
            List<FormattedText> fallback = new ArrayList<>();
            for (String key : translationKeys) {
                fallback.add(Component.translatable(key));
            }
            this.previewSourceLines = List.copyOf(fallback);
        }

        this.selectedSubIndex = 0;
        this.dropdownOpen = false;
        this.dropdownScrollOffset = 0;
        this.activeInputSlot = 0;
        this.lastPreviewW = 0;
        this.lastPreviewH = 0;

        resolveItemAndModIds();

        this.openedAtMillis = Util.getMillis();
        this.ignoreInitialChar = true;
        this.draggingMove = false;
        this.draggingScrollbar = false;
        this.resizeEdges = 0;
        this.statusMessage = "";

        int maxAllowedW = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, screen.width - 12));
        this.panelWidth = Math.max(MIN_WIDTH, Math.min(this.panelWidth, maxAllowedW));

        createWidgets(font);

        boolean primaryRegistered = TranslationStatusResolver.isRegistered(this.primaryEntry.key);
        int desiredH = computeRequiredPanelHeight(font, primaryRegistered ? 0 : 1, screen.height - 12);
        int maxAllowedH = Math.max(desiredH, screen.height - 12);
        this.panelHeight = Math.max(desiredH, Math.min(Math.max(desiredH, this.customHeight), maxAllowedH));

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

        syncLayout(font, false);
        focusInputSlot(0);
        this.active = true;

        if (!primaryRegistered) {
            triggerApiTranslation(this.primaryEntry);
        }
    }

    public void close() {
        TranslationOverlayStore.INSTANCE.clearPreviewOverrides();
        this.active = false;
        this.draggingMove = false;
        this.draggingScrollbar = false;
        this.resizeEdges = 0;
        this.dropdownOpen = false;
        this.hostScreen = null;
        this.targetStack = ItemStack.EMPTY;
        this.primaryEntry = null;
        this.subEntries.clear();
        this.previewSourceLines = List.of();
        this.primaryInput = null;
        this.subInput = null;
        this.statusMessage = "";
        this.lastPreviewW = 0;
        this.lastPreviewH = 0;
    }

    private void resolveItemAndModIds() {
        if (!this.targetStack.isEmpty()) {
            ResourceLocation itemKey = BuiltInRegistries.ITEM.getKey(this.targetStack.getItem());
            this.itemIdDisplay = itemKey.toString();
            this.modIdDisplay = itemKey.getNamespace();
            return;
        }
        this.itemIdDisplay = this.primaryEntry.key;
        String ns = LanguageSnapshotManager.INSTANCE.getNamespaceForKey(this.primaryEntry.key);
        if (ns != null && !ns.isBlank()) {
            this.modIdDisplay = ns;
        } else {
            String[] parts = this.primaryEntry.key.split("\\.");
            this.modIdDisplay = parts.length >= 2 ? parts[1] : "minecraft";
        }
    }

    private boolean hasSubEntries() {
        return !this.subEntries.isEmpty();
    }

    @Nullable
    private KeyEntry getSelectedSubEntry() {
        if (!hasSubEntries()) {
            return null;
        }
        int idx = Math.max(0, Math.min(this.selectedSubIndex, this.subEntries.size() - 1));
        return this.subEntries.get(idx);
    }

    private boolean areAllSubEntriesTranslated() {
        for (KeyEntry entry : this.subEntries) {
            if (!entry.isEffectivelyTranslated()) {
                return false;
            }
        }
        return true;
    }

    private int getInnerWidth() {
        return this.panelWidth - PADDING * 2;
    }

    private int getInputWidth() {
        return Math.max(76, getInnerWidth() - TRANSLATE_BTN_W - RESET_BTN_W - ROW_BTN_GAP * 2);
    }

    private String getSubCounterText() {
        return (this.selectedSubIndex + 1) + "/" + this.subEntries.size();
    }

    private int computeDropdownBoxWidth(Font font) {
        int innerW = getInnerWidth();
        int counterW = font.width(getSubCounterText()) + 6;
        return Math.max(80, innerW - counterW);
    }

    private void createWidgets(Font font) {
        this.previewButton = Button.builder(Component.literal("P"), btn -> {
                    this.previewEnabled = !this.previewEnabled;
                    if (!this.previewEnabled) {
                        this.lastPreviewW = 0;
                        this.lastPreviewH = 0;
                    }
                })
                .bounds(0, 0, 16, 16)
                .tooltip(Tooltip.create(Component.translatable("screen.editlocale.edit.toggle_preview")))
                .build();

        this.settingsButton = Button.builder(Component.literal("⚙"), btn -> openConfigScreen())
                .bounds(0, 0, 16, 16)
                .tooltip(Tooltip.create(Component.translatable("screen.editlocale.edit.open_settings")))
                .build();

        this.closeXButton = Button.builder(Component.literal("×"), btn -> close())
                .bounds(0, 0, 16, 16)
                .tooltip(Tooltip.create(Component.translatable("screen.editlocale.edit.close")))
                .build();

        this.saveButton = Button.builder(
                Component.translatable("screen.editlocale.edit.save"),
                btn -> saveAllAndClose()
        ).bounds(0, 0, 52, 18).build();

        int inputW = getInputWidth();
        this.primaryInputHeight = computeInputHeight(font, this.primaryEntry.draftText, inputW);
        this.primaryInput = createMultiLineInput(font, this.primaryEntry, inputW, this.primaryInputHeight, true);

        this.primaryTranslateBtn = Button.builder(
                Component.translatable("screen.editlocale.edit.translate_api"),
                btn -> triggerApiTranslation(this.primaryEntry)
        ).bounds(0, 0, TRANSLATE_BTN_W, 18).build();

        this.primaryResetBtn = Button.builder(
                Component.translatable("screen.editlocale.edit.reset"),
                btn -> resetEntry(this.primaryEntry, true)
        ).bounds(0, 0, RESET_BTN_W, 18).build();

        if (hasSubEntries()) {
            KeyEntry sub = getSelectedSubEntry();
            this.subInputHeight = computeInputHeight(font, sub.draftText, inputW);
            this.subInput = createMultiLineInput(font, sub, inputW, this.subInputHeight, false);

            this.subTranslateBtn = Button.builder(
                    Component.translatable("screen.editlocale.edit.translate_api"),
                    btn -> {
                        KeyEntry current = getSelectedSubEntry();
                        if (current != null) {
                            triggerApiTranslation(current);
                        }
                    }
            ).bounds(0, 0, TRANSLATE_BTN_W, 18).build();

            this.subResetBtn = Button.builder(
                    Component.translatable("screen.editlocale.edit.reset"),
                    btn -> {
                        KeyEntry current = getSelectedSubEntry();
                        if (current != null) {
                            resetEntry(current, false);
                        }
                    }
            ).bounds(0, 0, RESET_BTN_W, 18).build();
        } else {
            this.subInput = null;
            this.subTranslateBtn = null;
            this.subResetBtn = null;
        }

        updateAllButtonStates();
    }

    private MultiLineEditBox createMultiLineInput(Font font, KeyEntry entry, int width, int height, boolean isPrimary) {
        MultiLineEditBox box = new MultiLineEditBox(
                font, 0, 0, width, height,
                Component.empty(),
                Component.translatable("screen.editlocale.edit.input")
        );
        box.setValue(entry.draftText);
        box.setValueListener(newVal -> {
            entry.draftText = newVal;
            Font f = Minecraft.getInstance().font;
            int newH = computeInputHeight(f, newVal, getInputWidth());
            int prevH = isPrimary ? this.primaryInputHeight : this.subInputHeight;
            if (newH != prevH) {
                if (isPrimary) {
                    this.primaryInputHeight = newH;
                } else {
                    this.subInputHeight = newH;
                }
                box.setHeight(newH);
                relayoutForContent(f);
            }
        });
        return box;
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

    private int getStatusLineCount() {
        if (isAnyTranslating()) {
            return 1;
        }
        if (this.statusMessage.isEmpty()) {
            return 0;
        }
        return this.statusMessage.split("\n", -1).length;
    }

    private void layoutDropdownEntries(Font font, int boxWidth, boolean withScrollbar) {
        int barAndPad = 4 + 4 + 3 + 3 + (withScrollbar ? DROPDOWN_SCROLLBAR_W + 2 : 0);
        int textW = Math.max(24, boxWidth - barAndPad);
        int curY = 0;
        for (KeyEntry entry : this.subEntries) {
            String label = !entry.draftText.isBlank() ? entry.draftText : entry.baseEnglish;
            List<FormattedCharSequence> lines = font.split(Component.literal(label), textW);
            if (lines.isEmpty()) {
                lines = List.of(FormattedCharSequence.EMPTY);
            }
            if (lines.size() > 3) {
                lines = lines.subList(0, 3);
            }
            entry.dropdownWrappedLabel = lines;
            entry.dropdownRelY = curY;
            entry.dropdownRowH = lines.size() * LINE_HEIGHT + 5;
            curY += entry.dropdownRowH;
        }
        this.dropdownTotalContentH = curY;
    }

    private int computeBaseHeightWithoutDropdown(Font font, int statusLines) {
        int innerW = getInnerWidth();
        int inputW = getInputWidth();

        this.wrappedPrimaryEnglish = font.split(Component.literal(this.primaryEntry.baseEnglish), innerW);
        if (this.wrappedPrimaryEnglish.isEmpty()) {
            this.wrappedPrimaryEnglish = List.of(FormattedCharSequence.EMPTY);
        }
        this.primaryInputHeight = computeInputHeight(font, this.primaryEntry.draftText, inputW);

        int y = PADDING + 22 + 4;
        y += this.wrappedPrimaryEnglish.size() * LINE_HEIGHT + 2;
        y += Math.max(this.primaryInputHeight, 18) + 6;

        if (hasSubEntries()) {
            KeyEntry sub = getSelectedSubEntry();
            this.wrappedSubEnglish = font.split(Component.literal(sub.baseEnglish), innerW);
            if (this.wrappedSubEnglish.isEmpty()) {
                this.wrappedSubEnglish = List.of(FormattedCharSequence.EMPTY);
            }
            this.subInputHeight = computeInputHeight(font, sub.draftText, inputW);

            y += DROPDOWN_HEADER_H + 3;
            y += this.wrappedSubEnglish.size() * LINE_HEIGHT + 2;
            y += Math.max(this.subInputHeight, 18) + 6;
        }

        y += 18 + PADDING;
        if (statusLines > 0) {
            y += 3 + statusLines * STATUS_LINE_HEIGHT;
        }
        return y;
    }

    private int computeRequiredPanelHeight(Font font, int statusLines, int maxAvailableHeight) {
        int baseH = computeBaseHeightWithoutDropdown(font, statusLines);
        if (!this.dropdownOpen || !hasSubEntries()) {
            this.dropdownViewH = 0;
            this.dropdownTotalContentH = 0;
            return baseH;
        }

        this.dropdownBoxWidth = computeDropdownBoxWidth(font);
        layoutDropdownEntries(font, this.dropdownBoxWidth, false);
        int desiredDropdownH = this.dropdownTotalContentH + 2;

        int maxDropdownByScreen = Math.max(36, Math.min(MAX_DROPDOWN_VIEW_H, maxAvailableHeight - baseH - 4));
        boolean needsScroll = desiredDropdownH > maxDropdownByScreen;
        if (needsScroll) {
            layoutDropdownEntries(font, this.dropdownBoxWidth, true);
            this.dropdownViewH = maxDropdownByScreen;
        } else {
            this.dropdownViewH = desiredDropdownH;
        }
        return baseH + this.dropdownViewH + 4;
    }

    private boolean isDropdownScrollable() {
        return this.dropdownOpen && this.dropdownTotalContentH > Math.max(1, this.dropdownViewH - 2);
    }

    private int getDropdownMaxScroll() {
        return Math.max(0, this.dropdownTotalContentH - Math.max(1, this.dropdownViewH - 2));
    }

    private void syncLayout(Font font, boolean recreateInputs) {
        int innerW = getInnerWidth();
        int inputW = getInputWidth();
        int maxScreenH = this.hostScreen != null ? this.hostScreen.height - 12 : 340;

        int requiredH = computeRequiredPanelHeight(font, getStatusLineCount(), maxScreenH);
        if (this.panelHeight < requiredH) {
            this.panelHeight = Math.min(requiredH, maxScreenH);
        }

        if (this.dropdownOpen && hasSubEntries()) {
            int baseH = computeBaseHeightWithoutDropdown(font, getStatusLineCount());
            int extraForDropdown = Math.max(36, this.panelHeight - baseH - 4);
            this.dropdownBoxWidth = computeDropdownBoxWidth(font);
            layoutDropdownEntries(font, this.dropdownBoxWidth, false);
            int desiredDropdownH = this.dropdownTotalContentH + 2;
            if (desiredDropdownH > extraForDropdown) {
                layoutDropdownEntries(font, this.dropdownBoxWidth, true);
                this.dropdownViewH = extraForDropdown;
            } else {
                this.dropdownViewH = desiredDropdownH;
            }
            this.dropdownScrollOffset = Math.max(0, Math.min(this.dropdownScrollOffset, getDropdownMaxScroll()));
        } else {
            this.dropdownBoxWidth = hasSubEntries() ? computeDropdownBoxWidth(font) : innerW;
            this.dropdownViewH = 0;
        }

        if (recreateInputs || this.primaryInput == null) {
            boolean wasFocused = this.primaryInput != null && this.primaryInput.isFocused();
            this.primaryInput = createMultiLineInput(font, this.primaryEntry, inputW, this.primaryInputHeight, true);
            this.primaryInput.setFocused(wasFocused);
        } else {
            this.primaryInput.setWidth(inputW);
            this.primaryInput.setHeight(this.primaryInputHeight);
        }

        if (hasSubEntries()) {
            KeyEntry sub = getSelectedSubEntry();
            if (recreateInputs || this.subInput == null) {
                boolean wasFocused = this.subInput != null && this.subInput.isFocused();
                this.subInput = createMultiLineInput(font, sub, inputW, this.subInputHeight, false);
                this.subInput.setFocused(wasFocused);
            } else {
                this.subInput.setWidth(inputW);
                this.subInput.setHeight(this.subInputHeight);
            }
        }

        int contentX = this.panelX + PADDING;

        // 右上: [P] [⚙] [×]
        int rightBtnX = this.panelX + this.panelWidth - PADDING - 16;
        if (this.closeXButton != null) {
            this.closeXButton.setPosition(rightBtnX, this.panelY + PADDING);
        }
        rightBtnX -= 18;
        if (this.settingsButton != null) {
            this.settingsButton.setPosition(rightBtnX, this.panelY + PADDING);
        }
        rightBtnX -= 18;
        if (this.previewButton != null) {
            this.previewButton.setPosition(rightBtnX, this.panelY + PADDING);
        }

        // メイン項目
        this.primaryEnglishY = this.panelY + PADDING + 22 + 4;
        this.primaryInputY = this.primaryEnglishY + this.wrappedPrimaryEnglish.size() * LINE_HEIGHT + 2;

        if (this.primaryInput != null) {
            this.primaryInput.setPosition(contentX, this.primaryInputY);
        }
        int btnX = contentX + inputW + ROW_BTN_GAP;
        if (this.primaryTranslateBtn != null) {
            this.primaryTranslateBtn.setPosition(btnX, this.primaryInputY);
        }
        if (this.primaryResetBtn != null) {
            this.primaryResetBtn.setPosition(btnX + TRANSLATE_BTN_W + ROW_BTN_GAP, this.primaryInputY);
        }

        int cursorY = this.primaryInputY + Math.max(this.primaryInputHeight, 18) + 6;

        // サブ項目
        if (hasSubEntries()) {
            this.dropdownHeaderY = cursorY;
            cursorY = this.dropdownHeaderY + DROPDOWN_HEADER_H + 3;

            if (this.dropdownOpen && this.dropdownViewH > 0) {
                this.dropdownListY = this.dropdownHeaderY + DROPDOWN_HEADER_H + 1;
                cursorY = this.dropdownListY + this.dropdownViewH + 3;
            }

            this.subEnglishY = cursorY;
            this.subInputY = this.subEnglishY + this.wrappedSubEnglish.size() * LINE_HEIGHT + 2;

            if (this.subInput != null) {
                this.subInput.setPosition(contentX, this.subInputY);
            }
            if (this.subTranslateBtn != null) {
                this.subTranslateBtn.setPosition(btnX, this.subInputY);
            }
            if (this.subResetBtn != null) {
                this.subResetBtn.setPosition(btnX + TRANSLATE_BTN_W + ROW_BTN_GAP, this.subInputY);
            }
            cursorY = this.subInputY + Math.max(this.subInputHeight, 18) + 6;
        }

        // フッター
        int statusLines = getStatusLineCount();
        int statusBlockH = statusLines > 0 ? (3 + statusLines * STATUS_LINE_HEIGHT) : 0;
        this.footerY = Math.max(cursorY, this.panelY + this.panelHeight - PADDING - statusBlockH - 18);
        this.statusY = this.footerY + 18 + 3;

        if (this.saveButton != null) {
            this.saveButton.setPosition(this.panelX + this.panelWidth - PADDING - this.saveButton.getWidth(), this.footerY);
        }
    }

    private void relayoutForContent(Font font) {
        if (this.hostScreen == null) {
            return;
        }
        int maxH = this.hostScreen.height - 12;
        int requiredH = computeRequiredPanelHeight(font, getStatusLineCount(), maxH);
        if (this.dropdownOpen) {
            this.panelHeight = Math.min(Math.max(requiredH, this.customHeight), maxH);
        } else {
            this.panelHeight = Math.max(requiredH, Math.min(Math.max(requiredH, this.customHeight), maxH));
        }
        if (this.panelY + this.panelHeight > this.hostScreen.height - 6) {
            this.panelY = Math.max(6, this.hostScreen.height - this.panelHeight - 6);
        }
        syncLayout(font, false);
    }

    private void toggleDropdown(boolean open) {
        this.dropdownOpen = open;
        this.draggingScrollbar = false;
        if (this.hostScreen != null) {
            Font font = Minecraft.getInstance().font;
            int maxH = this.hostScreen.height - 12;
            int requiredH = computeRequiredPanelHeight(font, getStatusLineCount(), maxH);
            this.panelHeight = open
                    ? Math.min(Math.max(requiredH, this.customHeight), maxH)
                    : Math.max(requiredH, Math.min(Math.max(requiredH, this.customHeight), maxH));
            if (this.panelY + this.panelHeight > this.hostScreen.height - 6) {
                this.panelY = Math.max(6, this.hostScreen.height - this.panelHeight - 6);
            }
            syncLayout(font, false);
        }
    }

    private void focusInputSlot(int slot) {
        this.activeInputSlot = (slot == 1 && hasSubEntries()) ? 1 : 0;
        if (this.primaryInput != null) {
            this.primaryInput.setFocused(this.activeInputSlot == 0);
        }
        if (this.subInput != null) {
            this.subInput.setFocused(this.activeInputSlot == 1);
        }
    }

    private void selectSubEntry(int index) {
        if (!hasSubEntries()) {
            return;
        }
        int clamped = Math.max(0, Math.min(index, this.subEntries.size() - 1));
        this.selectedSubIndex = clamped;
        Font font = Minecraft.getInstance().font;
        KeyEntry sub = getSelectedSubEntry();
        int inputW = getInputWidth();
        this.subInputHeight = computeInputHeight(font, sub.draftText, inputW);
        this.subInput = createMultiLineInput(font, sub, inputW, this.subInputHeight, false);
        updateAllButtonStates();
        toggleDropdown(false);
        focusInputSlot(1);
    }

    private boolean isAnyTranslating() {
        if (this.primaryEntry != null && this.primaryEntry.translating) {
            return true;
        }
        for (KeyEntry e : this.subEntries) {
            if (e.translating) {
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
        if (this.primaryEntry != null) {
            if (this.primaryTranslateBtn != null) {
                this.primaryTranslateBtn.active = !this.primaryEntry.translating;
            }
            if (this.primaryResetBtn != null) {
                this.primaryResetBtn.active = !this.primaryEntry.translating
                        && TranslationOverlayStore.INSTANCE.has(this.primaryEntry.key);
            }
        }
        KeyEntry sub = getSelectedSubEntry();
        if (sub != null) {
            if (this.subTranslateBtn != null) {
                this.subTranslateBtn.active = !sub.translating;
            }
            if (this.subResetBtn != null) {
                this.subResetBtn.active = !sub.translating
                        && TranslationOverlayStore.INSTANCE.has(sub.key);
            }
        }
    }

    private void saveAllAndClose() {
        if (isAnyTranslating() || this.primaryEntry == null) {
            return;
        }

        List<KeyEntry> all = new ArrayList<>();
        all.add(this.primaryEntry);
        all.addAll(this.subEntries);

        int savedCount = 0;
        for (KeyEntry entry : all) {
            String value = entry.draftText.trim();
            if (value.isEmpty()) {
                continue;
            }
            String initial = entry.initialTranslation != null ? entry.initialTranslation : "";
            if (!value.equals(initial) || !TranslationStatusResolver.isRegistered(entry.key)) {
                TranslationOverlayStore.INSTANCE.put(entry.key, value);
                savedCount++;
            }
        }

        if (savedCount == 0 && !hasSubEntries() && this.primaryEntry.draftText.trim().isEmpty()) {
            setStatus(Component.translatable("screen.editlocale.status.empty_error").getString(), 0xFF6666);
            relayoutForContent(Minecraft.getInstance().font);
            return;
        }

        close();
    }

    private void resetEntry(KeyEntry entry, boolean isPrimary) {
        if (entry.translating) {
            return;
        }
        TranslationOverlayStore.INSTANCE.remove(entry.key);
        String restored = TranslationStatusResolver.getCurrentTranslation(entry.key);
        entry.draftText = restored != null ? restored : "";
        if (isPrimary && this.primaryInput != null) {
            this.primaryInput.setValue(entry.draftText);
        } else if (!isPrimary && entry == getSelectedSubEntry() && this.subInput != null) {
            this.subInput.setValue(entry.draftText);
        }
        updateAllButtonStates();
        relayoutForContent(Minecraft.getInstance().font);
    }

    private void triggerApiTranslation(KeyEntry entry) {
        if (entry.translating) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        entry.translating = true;
        updateAllButtonStates();
        setStatus(Component.translatable("screen.editlocale.status.translating").getString(), 0xFFD966);
        relayoutForContent(mc.font);

        String keySnapshot = entry.key;
        TranslationService.INSTANCE.translate(keySnapshot, entry.baseEnglish)
                .whenComplete((translated, throwable) -> mc.execute(() -> {
                    if (!this.active) {
                        return;
                    }
                    boolean stillPresent = (entry == this.primaryEntry) || this.subEntries.contains(entry);
                    if (!stillPresent) {
                        return;
                    }

                    entry.translating = false;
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
                        relayoutForContent(mc.font);
                    } else {
                        String trimmed = translated != null ? translated.trim() : "";
                        if (trimmed.isEmpty()) {
                            setStatus(Component.translatable("screen.editlocale.status.api_error", "Empty response").getString(), 0xFF6666);
                            relayoutForContent(mc.font);
                            return;
                        }
                        entry.draftText = trimmed;
                        if (entry == this.primaryEntry && this.primaryInput != null) {
                            this.primaryInput.setValue(trimmed);
                        } else if (entry == getSelectedSubEntry() && this.subInput != null) {
                            this.subInput.setValue(trimmed);
                        }
                        if (!isAnyTranslating()) {
                            setStatus(Component.translatable("screen.editlocale.status.api_done").getString(), 0x93C47D);
                        }
                        relayoutForContent(mc.font);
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

    private boolean isInDropdownHeader(double mouseX, double mouseY) {
        if (!hasSubEntries()) {
            return false;
        }
        int x0 = this.panelX + PADDING;
        int x1 = x0 + this.dropdownBoxWidth;
        return mouseX >= x0 && mouseX <= x1
                && mouseY >= this.dropdownHeaderY && mouseY <= this.dropdownHeaderY + DROPDOWN_HEADER_H;
    }

    private int getScrollbarX0() {
        return this.panelX + PADDING + this.dropdownBoxWidth - DROPDOWN_SCROLLBAR_W - 1;
    }

    private int getScrollbarTrackY0() {
        return this.dropdownListY + 2;
    }

    private int getScrollbarTrackH() {
        return Math.max(10, this.dropdownViewH - 4);
    }

    private int getScrollbarThumbH() {
        int trackH = getScrollbarTrackH();
        int viewInner = Math.max(1, this.dropdownViewH - 2);
        return Math.max(14, trackH * viewInner / Math.max(1, this.dropdownTotalContentH));
    }

    private int getScrollbarThumbY() {
        int trackY = getScrollbarTrackY0();
        int trackH = getScrollbarTrackH();
        int thumbH = getScrollbarThumbH();
        int maxScroll = getDropdownMaxScroll();
        return trackY + (maxScroll > 0 ? (trackH - thumbH) * this.dropdownScrollOffset / maxScroll : 0);
    }

    private boolean isInDropdownScrollbar(double mouseX, double mouseY) {
        if (!isDropdownScrollable()) {
            return false;
        }
        int sx0 = getScrollbarX0();
        int sx1 = sx0 + DROPDOWN_SCROLLBAR_W;
        int sy0 = this.dropdownListY;
        int sy1 = this.dropdownListY + this.dropdownViewH;
        return mouseX >= sx0 - 1 && mouseX <= sx1 + 1 && mouseY >= sy0 && mouseY <= sy1;
    }

    private boolean isInPreviewBox(double mouseX, double mouseY) {
        return this.previewEnabled && this.lastPreviewW > 0 && this.lastPreviewH > 0
                && mouseX >= this.lastPreviewX && mouseX <= this.lastPreviewX + this.lastPreviewW
                && mouseY >= this.lastPreviewY && mouseY <= this.lastPreviewY + this.lastPreviewH;
    }

    private void jumpScrollbarTo(double mouseY) {
        int trackY = getScrollbarTrackY0();
        int trackH = getScrollbarTrackH();
        int thumbH = getScrollbarThumbH();
        int usable = Math.max(1, trackH - thumbH);
        double ratio = (mouseY - trackY - thumbH / 2.0) / usable;
        ratio = Math.max(0.0, Math.min(1.0, ratio));
        this.dropdownScrollOffset = (int) Math.round(ratio * getDropdownMaxScroll());
    }

    private int hitTestDropdownList(double mouseX, double mouseY) {
        if (!this.dropdownOpen || !hasSubEntries() || this.dropdownViewH <= 0) {
            return -1;
        }
        int x0 = this.panelX + PADDING;
        int x1 = isDropdownScrollable() ? getScrollbarX0() - 1 : x0 + this.dropdownBoxWidth;
        int y0 = this.dropdownListY + 1;
        int y1 = this.dropdownListY + this.dropdownViewH - 1;
        if (mouseX < x0 || mouseX > x1 || mouseY < y0 || mouseY >= y1) {
            return -1;
        }
        double localY = (mouseY - y0) + this.dropdownScrollOffset;
        for (int i = 0; i < this.subEntries.size(); i++) {
            KeyEntry entry = this.subEntries.get(i);
            if (localY >= entry.dropdownRelY && localY < entry.dropdownRelY + entry.dropdownRowH) {
                return i;
            }
        }
        return -1;
    }

    // ===== ライブプレビュー用の Component 再構築（TranslatableContents キャッシュをバイパス） =====

    private FormattedText rebuildFormattedTextForPreview(FormattedText source) {
        if (source instanceof Component component) {
            return rebuildComponentForPreview(component);
        }
        return source;
    }

    private MutableComponent rebuildComponentForPreview(Component component) {
        MutableComponent rebuilt;
        if (component.getContents() instanceof TranslatableContents tc) {
            Object[] origArgs = tc.getArgs();
            Object[] newArgs = new Object[origArgs.length];
            for (int i = 0; i < origArgs.length; i++) {
                if (origArgs[i] instanceof Component argComp) {
                    newArgs[i] = rebuildComponentForPreview(argComp);
                } else {
                    newArgs[i] = origArgs[i];
                }
            }
            rebuilt = tc.getFallback() != null
                    ? Component.translatableWithFallback(tc.getKey(), tc.getFallback(), newArgs)
                    : Component.translatable(tc.getKey(), newArgs);
            rebuilt.setStyle(component.getStyle());
        } else {
            rebuilt = component.plainCopy();
        }
        for (Component sibling : component.getSiblings()) {
            rebuilt.append(rebuildComponentForPreview(sibling));
        }
        return rebuilt;
    }

    private Map<String, String> collectDraftPreviewMap() {
        Map<String, String> map = new HashMap<>();
        if (this.primaryEntry != null && !this.primaryEntry.draftText.trim().isEmpty()) {
            map.put(this.primaryEntry.key, this.primaryEntry.draftText);
        }
        for (KeyEntry entry : this.subEntries) {
            if (!entry.draftText.trim().isEmpty()) {
                map.put(entry.key, entry.draftText);
            }
        }
        return map;
    }

    private void renderPreviewPanel(GuiGraphics guiGraphics, Font font) {
        if (!this.previewEnabled || this.hostScreen == null || this.previewSourceLines.isEmpty()) {
            this.lastPreviewW = 0;
            this.lastPreviewH = 0;
            return;
        }

        int screenW = this.hostScreen.width;
        int screenH = this.hostScreen.height;

        int rightSpace = screenW - (this.panelX + this.panelWidth + PREVIEW_GAP) - 6;
        int leftSpace = this.panelX - PREVIEW_GAP - 6;
        boolean placeRight = rightSpace >= 100 || rightSpace >= leftSpace;
        int availW = placeRight ? rightSpace : leftSpace;
        if (availW < 72) {
            this.lastPreviewW = 0;
            this.lastPreviewH = 0;
            return;
        }

        int maxBoxW = Math.min(PREVIEW_MAX_WIDTH, availW);
        int maxTextW = Math.max(48, maxBoxW - PADDING * 2);

        List<FormattedCharSequence> renderedLines = new ArrayList<>();
        int maxLineW = font.width(Component.translatable("screen.editlocale.edit.preview"));

        // 編集中の一時訳語を適用した状態で Component を再構築・折り返し解決（描画直後に必ずクリア）
        TranslationOverlayStore.INSTANCE.setPreviewOverrides(collectDraftPreviewMap());
        try {
            for (FormattedText src : this.previewSourceLines) {
                FormattedText live = rebuildFormattedTextForPreview(src);
                List<FormattedCharSequence> wrapped = font.split(live, maxTextW);
                if (wrapped.isEmpty()) {
                    renderedLines.add(FormattedCharSequence.EMPTY);
                } else {
                    for (FormattedCharSequence seq : wrapped) {
                        renderedLines.add(seq);
                        maxLineW = Math.max(maxLineW, font.width(seq));
                    }
                }
            }
        } finally {
            TranslationOverlayStore.INSTANCE.clearPreviewOverrides();
        }

        int boxW = Math.min(maxBoxW, Math.max(84, maxLineW + PADDING * 2));
        int headerH = 12;
        int contentH = Math.max(1, renderedLines.size()) * 10;
        int boxH = Math.min(screenH - 12, PADDING + headerH + 3 + contentH + PADDING);

        int px = placeRight
                ? this.panelX + this.panelWidth + PREVIEW_GAP
                : this.panelX - PREVIEW_GAP - boxW;
        px = Math.max(6, Math.min(px, screenW - boxW - 6));

        int py = this.panelY;
        if (py + boxH > screenH - 6) {
            py = Math.max(6, screenH - boxH - 6);
        }

        this.lastPreviewX = px;
        this.lastPreviewY = py;
        this.lastPreviewW = boxW;
        this.lastPreviewH = boxH;

        int x0 = px;
        int y0 = py;
        int x1 = px + boxW;
        int y1 = py + boxH;

        // 本物の Minecraft ツールチップと同じ外観で別枠描画
        guiGraphics.fill(x0 - 1, y0, x1 + 1, y1, 0xF0100010);
        guiGraphics.fill(x0, y0 - 1, x1, y1 + 1, 0xF0100010);
        guiGraphics.fillGradient(x0, y0, x1, y0 + 1, 0xFF5000FF, 0xFF5000FF);
        guiGraphics.fillGradient(x0, y1 - 1, x1, y1, 0xFF28007F, 0xFF28007F);
        guiGraphics.fillGradient(x0, y0, x0 + 1, y1, 0xFF5000FF, 0xFF28007F);
        guiGraphics.fillGradient(x1 - 1, y0, x1, y1, 0xFF5000FF, 0xFF28007F);

        guiGraphics.drawString(
                font,
                Component.translatable("screen.editlocale.edit.preview"),
                x0 + PADDING,
                y0 + PADDING,
                COLOR_TRANSLATED_BAR,
                false
        );
        int divY = y0 + PADDING + 10;
        guiGraphics.fill(x0 + PADDING, divY, x1 - PADDING, divY + 1, 0x40A0A8C0);

        int lineY = divY + 4;
        for (int i = 0; i < renderedLines.size(); i++) {
            if (lineY + 10 > y1 - 3) {
                break;
            }
            guiGraphics.drawString(font, renderedLines.get(i), x0 + PADDING, lineY, 0xFFFFFF, true);
            lineY += 10;
        }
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
        if (!active || event.getScreen() != hostScreen || this.primaryEntry == null) {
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

        int gripColor = hoverEdges != 0 ? 0xFF7CC4FF : 0x808E92A4;
        guiGraphics.fill(x1 - 5, y1 - 2, x1 - 2, y1 - 1, gripColor);
        guiGraphics.fill(x1 - 2, y1 - 5, x1 - 1, y1 - 2, gripColor);

        int contentX = x0 + PADDING;
        int innerW = getInnerWidth();
        int inputW = getInputWidth();

        // ===== ヘッダー（アイコン / アイテム名 / アイテムID / [P] [⚙] [×]） =====
        boolean hasItemIcon = !targetStack.isEmpty();
        if (hasItemIcon) {
            guiGraphics.renderItem(targetStack, contentX, y0 + PADDING + 2);
        }
        int textX = hasItemIcon ? contentX + 20 : contentX;
        int headerMaxW = Math.max(30, innerW - (hasItemIcon ? 20 : 0) - 56);

        String displayName = !this.primaryEntry.draftText.isBlank()
                ? this.primaryEntry.draftText
                : Component.translatable("screen.editlocale.edit.unregistered_label").getString();
        int nameColor = !this.primaryEntry.draftText.isBlank() ? 0xFFFFFF : 0xFFAA88;
        guiGraphics.drawString(font, truncate(font, displayName, headerMaxW), textX, y0 + PADDING + 1, nameColor, false);
        guiGraphics.drawString(font, truncate(font, this.itemIdDisplay, headerMaxW), textX, y0 + PADDING + 11, 0x8E92A4, false);

        if (this.previewButton != null) {
            this.previewButton.render(guiGraphics, mouseX, mouseY, partialTick);
            if (this.previewEnabled) {
                int bx = this.previewButton.getX();
                int by = this.previewButton.getY();
                guiGraphics.fill(bx + 1, by + 14, bx + 15, by + 15, COLOR_TRANSLATED_BAR);
            }
        }
        if (this.settingsButton != null) {
            this.settingsButton.render(guiGraphics, mouseX, mouseY, partialTick);
        }
        if (this.closeXButton != null) {
            this.closeXButton.render(guiGraphics, mouseX, mouseY, partialTick);
        }

        guiGraphics.fill(contentX, y0 + PADDING + 22, x1 - PADDING, y0 + PADDING + 23, 0x40A0A8C0);

        // ===== メイン項目 =====
        int enY = this.primaryEnglishY;
        for (FormattedCharSequence line : this.wrappedPrimaryEnglish) {
            guiGraphics.drawString(font, line, contentX, enY, 0xA8C7FA, false);
            enY += LINE_HEIGHT;
        }

        if (this.primaryInput != null) {
            this.primaryInput.render(guiGraphics, mouseX, mouseY, partialTick);
        }
        if (this.primaryTranslateBtn != null) {
            this.primaryTranslateBtn.render(guiGraphics, mouseX, mouseY, partialTick);
        }
        if (this.primaryResetBtn != null) {
            this.primaryResetBtn.render(guiGraphics, mouseX, mouseY, partialTick);
        }
        if (this.primaryEntry.translating && this.primaryInput != null) {
            renderLoadingBar(guiGraphics, contentX, this.primaryInput.getY() + this.primaryInput.getHeight() + 1, inputW);
        }

        // ===== サブ項目 =====
        if (hasSubEntries()) {
            KeyEntry sub = getSelectedSubEntry();
            int ddX0 = contentX;
            int ddX1 = ddX0 + this.dropdownBoxWidth;
            int ddY0 = this.dropdownHeaderY;
            int ddY1 = ddY0 + DROPDOWN_HEADER_H;

            boolean ddHover = isInDropdownHeader(mouseX, mouseY);
            guiGraphics.fill(ddX0, ddY0, ddX1, ddY1, ddHover ? 0x60384260 : 0x50222638);
            guiGraphics.renderOutline(ddX0, ddY0, ddX1 - ddX0, DROPDOWN_HEADER_H, this.dropdownOpen ? 0xFF7CC4FF : 0xFF4A5068);

            int arrowColor = areAllSubEntriesTranslated() ? COLOR_TRANSLATED_BAR : COLOR_UNTRANSLATED_BAR;
            String arrow = this.dropdownOpen ? "▼" : "▶";
            guiGraphics.drawString(font, arrow, ddX0 + 4, ddY0 + 4, arrowColor, false);

            String ddLabel = !sub.draftText.isBlank() ? sub.draftText : sub.baseEnglish;
            guiGraphics.drawString(
                    font,
                    truncate(font, ddLabel, Math.max(20, (ddX1 - ddX0) - 24)),
                    ddX0 + 15,
                    ddY0 + 4,
                    0xD8E2F4,
                    false
            );

            int subStatusColor = sub.isEffectivelyTranslated() ? COLOR_TRANSLATED_BAR : COLOR_UNTRANSLATED_BAR;
            guiGraphics.fill(ddX1 - 4, ddY0 + 2, ddX1 - 2, ddY1 - 2, subStatusColor);

            String counterText = getSubCounterText();
            guiGraphics.drawString(
                    font,
                    counterText,
                    x1 - PADDING - font.width(counterText),
                    ddY0 + 4,
                    0xA0B0C8,
                    false
            );

            if (this.dropdownOpen && this.dropdownViewH > 0) {
                renderInlineDropdownList(guiGraphics, font, mouseX, mouseY);
            }

            int subEnY = this.subEnglishY;
            for (FormattedCharSequence line : this.wrappedSubEnglish) {
                guiGraphics.drawString(font, line, contentX, subEnY, 0xA8C7FA, false);
                subEnY += LINE_HEIGHT;
            }

            if (this.subInput != null) {
                this.subInput.render(guiGraphics, mouseX, mouseY, partialTick);
            }
            if (this.subTranslateBtn != null) {
                this.subTranslateBtn.render(guiGraphics, mouseX, mouseY, partialTick);
            }
            if (this.subResetBtn != null) {
                this.subResetBtn.render(guiGraphics, mouseX, mouseY, partialTick);
            }
            if (sub.translating && this.subInput != null) {
                renderLoadingBar(guiGraphics, contentX, this.subInput.getY() + this.subInput.getHeight() + 1, inputW);
            }
        }

        // ===== フッター =====
        guiGraphics.drawString(
                font,
                truncate(font, this.modIdDisplay, Math.max(40, innerW - 60)),
                contentX,
                this.footerY + 5,
                0x8FA3BF,
                false
        );
        if (this.saveButton != null) {
            this.saveButton.render(guiGraphics, mouseX, mouseY, partialTick);
        }

        // ===== ステータス表示 =====
        if (isAnyTranslating()) {
            int dots = (int) ((Util.getMillis() / 350L) % 4);
            String baseText = statusMessage.endsWith("...")
                    ? statusMessage.substring(0, statusMessage.length() - 3)
                    : statusMessage;
            String animated = baseText + ".".repeat(dots);
            guiGraphics.drawString(font, truncate(font, animated, innerW), contentX, this.statusY, 0xFFD966, false);
        } else if (!statusMessage.isEmpty()) {
            String[] lines = statusMessage.split("\n", -1);
            int lineY = this.statusY;
            for (String line : lines) {
                if (lineY + STATUS_LINE_HEIGHT > y1 - 2) {
                    break;
                }
                guiGraphics.drawString(font, truncate(font, line, innerW), contentX, lineY, statusColor, false);
                lineY += STATUS_LINE_HEIGHT;
            }
        }

        // ===== 横の別枠プレビュー（ON時） =====
        renderPreviewPanel(guiGraphics, font);

        guiGraphics.pose().popPose();
    }

    private void renderInlineDropdownList(GuiGraphics guiGraphics, Font font, int mouseX, int mouseY) {
        int x0 = this.panelX + PADDING;
        int x1 = x0 + this.dropdownBoxWidth;
        int y0 = this.dropdownListY;
        int y1 = y0 + this.dropdownViewH;

        guiGraphics.fill(x0, y0, x1, y1, 0xFA141624);
        guiGraphics.renderOutline(x0, y0, x1 - x0, this.dropdownViewH, 0xFF7CC4FF);

        boolean scrollable = isDropdownScrollable();
        int hoveredIdx = this.draggingScrollbar ? -1 : hitTestDropdownList(mouseX, mouseY);
        int rightBarX1 = scrollable ? getScrollbarX0() - 2 : x1 - 2;
        int rightBarX0 = rightBarX1 - 3;

        guiGraphics.enableScissor(x0 + 1, y0 + 1, x1 - 1, y1 - 1);
        for (int i = 0; i < this.subEntries.size(); i++) {
            KeyEntry entry = this.subEntries.get(i);
            int rowTop = (y0 + 1) + entry.dropdownRelY - this.dropdownScrollOffset;
            int rowBottom = rowTop + entry.dropdownRowH;
            if (rowBottom < y0 + 1 || rowTop > y1 - 1) {
                continue;
            }

            boolean isSelected = (i == this.selectedSubIndex);
            boolean isHovered = (i == hoveredIdx);
            int rowFillRight = scrollable ? getScrollbarX0() - 1 : x1 - 1;

            if (isSelected) {
                guiGraphics.fill(x0 + 1, rowTop, rowFillRight, rowBottom, 0x603B6EA5);
            } else if (isHovered) {
                guiGraphics.fill(x0 + 1, rowTop, rowFillRight, rowBottom, 0x35FFFFFF);
            }

            int lineY = rowTop + 3;
            for (FormattedCharSequence line : entry.dropdownWrappedLabel) {
                guiGraphics.drawString(font, line, x0 + 4, lineY, isSelected ? 0xFFFFFF : 0xD8DCE8, false);
                lineY += LINE_HEIGHT;
            }

            int barColor = entry.isEffectivelyTranslated() ? COLOR_TRANSLATED_BAR : COLOR_UNTRANSLATED_BAR;
            guiGraphics.fill(rightBarX0, rowTop + 2, rightBarX1, rowBottom - 2, barColor);

            if (i < this.subEntries.size() - 1) {
                guiGraphics.fill(x0 + 2, rowBottom - 1, rowFillRight - 1, rowBottom, 0x20A0A8C0);
            }
        }
        guiGraphics.disableScissor();

        if (scrollable) {
            int sx0 = getScrollbarX0();
            int sx1 = sx0 + DROPDOWN_SCROLLBAR_W;
            int trackY = getScrollbarTrackY0();
            int trackH = getScrollbarTrackH();
            int thumbY = getScrollbarThumbY();
            int thumbH = getScrollbarThumbH();

            guiGraphics.fill(sx0, trackY, sx1, trackY + trackH, 0x452A3048);
            boolean sbHover = this.draggingScrollbar || isInDropdownScrollbar(mouseX, mouseY);
            int thumbColor = this.draggingScrollbar ? 0xFFA5D8FF : (sbHover ? 0xEE7CC4FF : 0xBB6EA8DF);
            guiGraphics.fill(sx0 + 1, thumbY, sx1 - 1, thumbY + thumbH, thumbColor);
        }
    }

    private void renderLoadingBar(GuiGraphics guiGraphics, int x, int y, int width) {
        guiGraphics.fill(x, y, x + width, y + 2, 0xFF2A2640);
        int segW = Math.min(44, Math.max(20, width / 4));
        long periodMs = 1200L;
        double phase = (Util.getMillis() % periodMs) / (double) periodMs;
        double pos = phase < 0.5 ? (phase * 2.0) : ((1.0 - phase) * 2.0);
        int segX = x + (int) Math.round(pos * (width - segW));
        guiGraphics.fill(segX, y, segX + segW, y + 2, COLOR_TRANSLATED_BAR);
    }

    private void handleKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (!active || event.getScreen() != hostScreen) {
            return;
        }

        int keyCode = event.getKeyCode();
        int modifiers = event.getModifiers();
        boolean shift = (modifiers & GLFW.GLFW_MOD_SHIFT) != 0;

        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (this.dropdownOpen) {
                toggleDropdown(false);
            } else {
                close();
            }
            event.setCanceled(true);
            return;
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && !shift) {
            saveAllAndClose();
            event.setCanceled(true);
            return;
        }
        if (keyCode == GLFW.GLFW_KEY_TAB && hasSubEntries()) {
            focusInputSlot(this.activeInputSlot == 0 ? 1 : 0);
            event.setCanceled(true);
            return;
        }

        MultiLineEditBox focused = (this.activeInputSlot == 1 && this.subInput != null)
                ? this.subInput
                : this.primaryInput;
        if (focused != null) {
            focused.keyPressed(keyCode, event.getScanCode(), modifiers);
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
        MultiLineEditBox focused = (this.activeInputSlot == 1 && this.subInput != null)
                ? this.subInput
                : this.primaryInput;
        if (focused != null) {
            focused.charTyped(event.getCodePoint(), event.getModifiers());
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
            this.draggingScrollbar = false;
            this.dragStartMouseX = mouseX;
            this.dragStartMouseY = mouseY;
            this.dragStartX = this.panelX;
            this.dragStartY = this.panelY;
            this.dragStartW = this.panelWidth;
            this.dragStartH = this.panelHeight;
            event.setCanceled(true);
            return;
        }

        // プレビュー別枠上のクリックはオーバーレイを閉じずに消費する
        if (isInPreviewBox(mouseX, mouseY)) {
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

        // 2. ドロップダウン展開中のスクロールバー・項目クリック処理
        if (this.dropdownOpen && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (isInDropdownScrollbar(mouseX, mouseY)) {
                int thumbY = getScrollbarThumbY();
                int thumbH = getScrollbarThumbH();
                if (mouseY < thumbY || mouseY > thumbY + thumbH) {
                    jumpScrollbarTo(mouseY);
                }
                this.draggingScrollbar = true;
                this.dragStartMouseY = mouseY;
                this.dragStartScroll = this.dropdownScrollOffset;
                event.setCanceled(true);
                return;
            }
            int clickedIdx = hitTestDropdownList(mouseX, mouseY);
            if (clickedIdx >= 0) {
                selectSubEntry(clickedIdx);
                event.setCanceled(true);
                return;
            }
        }

        // 3. ボタン類のクリック
        if (this.previewButton != null && this.previewButton.mouseClicked(mouseX, mouseY, button)) {
            event.setCanceled(true);
            return;
        }
        if (this.settingsButton != null && this.settingsButton.mouseClicked(mouseX, mouseY, button)) {
            event.setCanceled(true);
            return;
        }
        if (this.closeXButton != null && this.closeXButton.mouseClicked(mouseX, mouseY, button)) {
            event.setCanceled(true);
            return;
        }
        if (this.saveButton != null && this.saveButton.mouseClicked(mouseX, mouseY, button)) {
            event.setCanceled(true);
            return;
        }
        if (this.primaryTranslateBtn != null && this.primaryTranslateBtn.mouseClicked(mouseX, mouseY, button)) {
            focusInputSlot(0);
            event.setCanceled(true);
            return;
        }
        if (this.primaryResetBtn != null && this.primaryResetBtn.mouseClicked(mouseX, mouseY, button)) {
            focusInputSlot(0);
            event.setCanceled(true);
            return;
        }
        if (this.primaryInput != null && this.primaryInput.mouseClicked(mouseX, mouseY, button)) {
            focusInputSlot(0);
            event.setCanceled(true);
            return;
        }

        // 4. サブ項目のドロップダウン開閉・入力欄・ボタン
        if (hasSubEntries()) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && isInDropdownHeader(mouseX, mouseY)) {
                toggleDropdown(!this.dropdownOpen);
                event.setCanceled(true);
                return;
            }
            if (this.subTranslateBtn != null && this.subTranslateBtn.mouseClicked(mouseX, mouseY, button)) {
                focusInputSlot(1);
                event.setCanceled(true);
                return;
            }
            if (this.subResetBtn != null && this.subResetBtn.mouseClicked(mouseX, mouseY, button)) {
                focusInputSlot(1);
                event.setCanceled(true);
                return;
            }
            if (this.subInput != null && this.subInput.mouseClicked(mouseX, mouseY, button)) {
                focusInputSlot(1);
                event.setCanceled(true);
                return;
            }
        }

        // 5. パネル内空き領域の左ドラッグで移動開始
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            this.draggingMove = true;
            this.resizeEdges = 0;
            this.draggingScrollbar = false;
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

        if (this.draggingScrollbar && isDropdownScrollable()) {
            int usable = Math.max(1, getScrollbarTrackH() - getScrollbarThumbH());
            double dy = mouseY - this.dragStartMouseY;
            int deltaScroll = (int) Math.round(dy * getDropdownMaxScroll() / usable);
            this.dropdownScrollOffset = Math.max(0, Math.min(this.dragStartScroll + deltaScroll, getDropdownMaxScroll()));
            event.setCanceled(true);
            return;
        }

        if (this.draggingMove) {
            int dx = (int) Math.round(mouseX - this.dragStartMouseX);
            int dy = (int) Math.round(mouseY - this.dragStartMouseY);
            this.panelX = Math.max(6, Math.min(this.dragStartX + dx, hostScreen.width - this.panelWidth - 6));
            this.panelY = Math.max(6, Math.min(this.dragStartY + dy, hostScreen.height - this.panelHeight - 6));
            syncLayout(Minecraft.getInstance().font, false);
            event.setCanceled(true);
            return;
        }

        if (this.resizeEdges != 0) {
            Font font = Minecraft.getInstance().font;
            int dx = (int) Math.round(mouseX - this.dragStartMouseX);
            int dy = (int) Math.round(mouseY - this.dragStartMouseY);

            int maxW = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, hostScreen.width - 12));
            int maxH = hostScreen.height - 12;
            int minH = computeBaseHeightWithoutDropdown(font, getStatusLineCount())
                    + (this.dropdownOpen ? 40 : 0);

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
                newH = Math.max(minH, Math.min(this.dragStartH + dy, availH));
                this.customHeight = newH;
            } else if ((this.resizeEdges & EDGE_TOP) != 0) {
                int bottomEdge = this.dragStartY + this.dragStartH;
                int minY = Math.max(6, bottomEdge - maxH);
                int maxY = bottomEdge - minH;
                newY = Math.max(minY, Math.min(this.dragStartY + dy, maxY));
                newH = bottomEdge - newY;
                this.customHeight = newH;
            }

            boolean widthChanged = (newW != this.panelWidth);
            this.panelX = newX;
            this.panelY = newY;
            this.panelWidth = newW;
            this.panelHeight = newH;
            syncLayout(font, widthChanged);
            event.setCanceled(true);
            return;
        }

        MultiLineEditBox focused = (this.activeInputSlot == 1 && this.subInput != null)
                ? this.subInput
                : this.primaryInput;
        if (focused != null && focused.mouseDragged(
                mouseX, mouseY, event.getMouseButton(), event.getDragX(), event.getDragY())) {
            event.setCanceled(true);
        }
    }

    private void handleMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        if (!active || event.getScreen() != hostScreen) {
            return;
        }
        if (this.draggingMove || this.resizeEdges != 0 || this.draggingScrollbar) {
            this.draggingMove = false;
            this.resizeEdges = 0;
            this.draggingScrollbar = false;
            event.setCanceled(true);
            return;
        }
        MultiLineEditBox focused = (this.activeInputSlot == 1 && this.subInput != null)
                ? this.subInput
                : this.primaryInput;
        if (focused != null) {
            focused.mouseReleased(event.getMouseX(), event.getMouseY(), event.getButton());
        }
    }

    private void handleMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        if (!active || event.getScreen() != hostScreen) {
            return;
        }
        if (isDropdownScrollable()) {
            double deltaY = event.getScrollDeltaY();
            int step = 16;
            if (deltaY > 0) {
                this.dropdownScrollOffset = Math.max(0, this.dropdownScrollOffset - step);
            } else if (deltaY < 0) {
                this.dropdownScrollOffset = Math.min(getDropdownMaxScroll(), this.dropdownScrollOffset + step);
            }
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
