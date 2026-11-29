package net.maruniko.editlocale.gui;

import net.maruniko.editlocale.EditLocale;
import net.maruniko.editlocale.api.BatchTranslationManager;
import net.maruniko.editlocale.api.TranslationService;
import net.maruniko.editlocale.core.LanguageSnapshotManager;
import net.maruniko.editlocale.core.TranslationOverlayStore;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionException;

/**
 * 言語設定画面またはチャットリンクから開く MOD 翻訳パック作成・一括編集画面。
 * - 上部バー: 保存して終了 / 保存せず終了 / 設定(⚙) / 一括翻訳（MyMemory時は無効）
 * - 左ペイン: MOD一覧（バニラ minecraft 除外）
 * - 右ペイン: 検索・フィルタ + 各項目の英語原文（自動改行・省略なし）・自動拡張テキストボックス・翻訳/リセットボタン（キー非表示）
 */
public class ModTranslationEditorScreen extends Screen {
    private static final int TOP_BAR_H = 30;
    private static final int PADDING = 8;
    private static final int PANE_GAP = 6;
    private static final int MOD_ROW_H = 20;
    private static final int SCROLLBAR_W = 6;
    private static final int LINE_HEIGHT = 9;
    private static final int MIN_INPUT_H = 18;
    private static final int MAX_INPUT_H = 108;
    private static final int TRANSLATE_BTN_W = 34;
    private static final int RESET_BTN_W = 44;
    private static final int ROW_BTN_GAP = 3;

    private enum FilterMode {
        ALL("screen.editlocale.editor.filter_all"),
        UNTRANSLATED("screen.editlocale.editor.filter_untranslated"),
        EDITED("screen.editlocale.editor.filter_edited");

        final String translationKey;

        FilterMode(String translationKey) {
            this.translationKey = translationKey;
        }

        FilterMode next() {
            FilterMode[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }
    }

    private record ModItem(String namespace, String displayName) {
    }

    private static final class RowData {
        final String key;
        final String english;
        @Nullable
        final String nativeTranslation;
        boolean translating;

        // 遅延生成されるウィジェット
        MultiLineEditBox inputBox;
        Button translateBtn;
        Button resetBtn;

        // レイアウトキャッシュ
        int relY;
        int rowHeight;
        int inputHeight;
        List<FormattedCharSequence> wrappedEnglish = List.of();

        RowData(String key, String english, @Nullable String nativeTranslation) {
            this.key = key;
            this.english = english;
            this.nativeTranslation = nativeTranslation;
        }
    }

    @Nullable
    private final Screen parentScreen;
    private final List<ModItem> modItems = new ArrayList<>();
    private String selectedNamespace;

    // 画面内ドラフト管理（保存して終了で一括反映、保存せず終了で破棄）
    private final Map<String, String> draftEdits = new HashMap<>();
    private final Set<String> draftResets = new HashSet<>();

    private final List<RowData> visibleRows = new ArrayList<>();
    private RowData focusedRow;
    private String searchQuery = "";
    private FilterMode filterMode = FilterMode.ALL;

    // レイアウト領域
    private int leftX0;
    private int leftX1;
    private int rightX0;
    private int rightX1;
    private int bodyTop;
    private int bodyBottom;
    private int entriesTop;

    // スクロール状態（左・右ペイン）
    private int leftScroll = 0;
    private int rightScroll = 0;
    private int rightTotalContentH = 0;
    private boolean draggingLeftScrollbar = false;
    private boolean draggingRightScrollbar = false;
    private double dragStartMouseY;
    private int dragStartScroll;

    // ウィジェット
    private Button saveExitBtn;
    private Button discardExitBtn;
    private Button settingsBtn;
    private Button batchBtn;
    private EditBox searchBox;
    private Button filterBtn;

    private String statusMessage = "";
    private int statusColor = 0x93C47D;
    private int lastBatchCompletedCount = -1;

    public ModTranslationEditorScreen(@Nullable Screen parentScreen, @Nullable String initialNamespace) {
        super(Component.translatable("screen.editlocale.editor.title"));
        this.parentScreen = parentScreen;
        loadModList(initialNamespace);
    }

    private void loadModList(@Nullable String initialNamespace) {
        this.modItems.clear();
        for (String ns : LanguageSnapshotManager.INSTANCE.getModNamespaces()) {
            this.modItems.add(new ModItem(ns, LanguageSnapshotManager.INSTANCE.getModDisplayName(ns)));
        }
        if (initialNamespace != null && !initialNamespace.isBlank()) {
            for (ModItem item : this.modItems) {
                if (item.namespace().equals(initialNamespace)) {
                    this.selectedNamespace = initialNamespace;
                    return;
                }
            }
        }
        if (this.selectedNamespace == null && !this.modItems.isEmpty()) {
            this.selectedNamespace = this.modItems.get(0).namespace();
        }
    }

    @Override
    protected void init() {
        this.bodyTop = TOP_BAR_H + 6;
        this.bodyBottom = this.height - 20;

        int leftW = Math.max(118, Math.min(156, this.width / 4));
        this.leftX0 = PADDING;
        this.leftX1 = this.leftX0 + leftW;
        this.rightX0 = this.leftX1 + PANE_GAP;
        this.rightX1 = this.width - PADDING;
        this.entriesTop = this.bodyTop + 26;

        // ===== 最上部バー =====
        int topY = 6;
        int rx = this.width - PADDING;

        int saveW = 76;
        rx -= saveW;
        this.saveExitBtn = this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlocale.editor.save_exit"),
                btn -> saveAndExit()
        ).bounds(rx, topY, saveW, 20).build());

        int discardW = 78;
        rx -= (discardW + 4);
        this.discardExitBtn = this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlocale.editor.discard_exit"),
                btn -> discardAndExit()
        ).bounds(rx, topY, discardW, 20).build());

        int settingsW = 20;
        rx -= (settingsW + 4);
        this.settingsBtn = this.addRenderableWidget(Button.builder(
                Component.literal("⚙"),
                btn -> {
                    if (this.minecraft != null) {
                        this.minecraft.setScreen(new EditLocaleConfigScreen(this));
                    }
                }
        ).bounds(rx, topY, settingsW, 20)
                .tooltip(Tooltip.create(Component.translatable("screen.editlocale.edit.open_settings")))
                .build());

        int batchW = 86;
        rx -= (batchW + 6);
        boolean batchRunning = BatchTranslationManager.INSTANCE.isRunning();
        boolean batchSupported = TranslationService.INSTANCE.isBatchTranslationSupported();
        Component batchLabel = batchRunning
                ? Component.translatable("screen.editlocale.editor.batch_cancel")
                : Component.translatable("screen.editlocale.editor.batch_translate");
        Button.Builder batchBuilder = Button.builder(batchLabel, btn -> {
            if (BatchTranslationManager.INSTANCE.isRunning()) {
                BatchTranslationManager.INSTANCE.requestCancel();
            } else if (this.minecraft != null) {
                this.minecraft.setScreen(new BatchModSelectScreen(this));
            }
        }).bounds(rx, topY, batchW, 20);
        if (!batchRunning && !batchSupported) {
            batchBuilder.tooltip(Tooltip.create(Component.translatable("screen.editlocale.editor.batch_disabled_mymemory")));
        }
        this.batchBtn = this.addRenderableWidget(batchBuilder.build());
        this.batchBtn.active = batchRunning || batchSupported;

        // ===== 右ペイン上部: 検索ボックス + フィルタ =====
        int rightInnerW = Math.max(120, this.rightX1 - this.rightX0);
        int filterW = 94;
        int searchW = Math.max(60, rightInnerW - filterW - 4);

        this.searchBox = new EditBox(this.font, this.rightX0, this.bodyTop, searchW, 20,
                Component.translatable("screen.editlocale.editor.search_hint"));
        this.searchBox.setHint(Component.translatable("screen.editlocale.editor.search_hint"));
        this.searchBox.setMaxLength(128);
        this.searchBox.setValue(this.searchQuery);
        this.searchBox.setResponder(v -> {
            this.searchQuery = v;
            this.rightScroll = 0;
            rebuildVisibleRows();
        });
        this.addRenderableWidget(this.searchBox);

        this.filterBtn = this.addRenderableWidget(Button.builder(
                Component.translatable(this.filterMode.translationKey),
                btn -> {
                    this.filterMode = this.filterMode.next();
                    btn.setMessage(Component.translatable(this.filterMode.translationKey));
                    this.rightScroll = 0;
                    rebuildVisibleRows();
                }
        ).bounds(this.rightX0 + searchW + 4, this.bodyTop, filterW, 20).build());

        rebuildVisibleRows();
    }

    private String getEffectiveTranslation(String key) {
        if (this.draftEdits.containsKey(key)) {
            return this.draftEdits.get(key);
        }
        if (!this.draftResets.contains(key)) {
            String overlay = TranslationOverlayStore.INSTANCE.get(key);
            if (overlay != null) {
                return overlay;
            }
        }
        String nativeVal = LanguageSnapshotManager.INSTANCE.getNativeTranslation(key);
        return nativeVal != null ? nativeVal : "";
    }

    private boolean isKeyTranslated(String key) {
        return !getEffectiveTranslation(key).trim().isEmpty();
    }

    private boolean isKeyEditedInMod(String key) {
        if (this.draftEdits.containsKey(key)) {
            String draft = this.draftEdits.get(key).trim();
            String nativeVal = LanguageSnapshotManager.INSTANCE.getNativeTranslation(key);
            return !draft.isEmpty() && !draft.equals(nativeVal != null ? nativeVal : "");
        }
        if (this.draftResets.contains(key)) {
            return false;
        }
        return TranslationOverlayStore.INSTANCE.has(key);
    }

    private int countUntranslated(String namespace) {
        int count = 0;
        for (String key : LanguageSnapshotManager.INSTANCE.getKeysForNamespace(namespace)) {
            if (!isKeyTranslated(key)) {
                count++;
            }
        }
        return count;
    }

    private void rebuildVisibleRows() {
        this.visibleRows.clear();
        this.focusedRow = null;
        if (this.selectedNamespace == null) {
            this.rightTotalContentH = 0;
            return;
        }

        String q = this.searchQuery.trim().toLowerCase(Locale.ROOT);
        List<String> keys = LanguageSnapshotManager.INSTANCE.getKeysForNamespace(this.selectedNamespace);

        for (String key : keys) {
            String en = LanguageSnapshotManager.INSTANCE.getEnglish(key);
            if (en == null) {
                en = "";
            }
            String current = getEffectiveTranslation(key);

            if (this.filterMode == FilterMode.UNTRANSLATED && !current.trim().isEmpty()) {
                continue;
            }
            if (this.filterMode == FilterMode.EDITED && !isKeyEditedInMod(key)) {
                continue;
            }
            if (!q.isEmpty()) {
                boolean matchEn = en.toLowerCase(Locale.ROOT).contains(q);
                boolean matchTr = current.toLowerCase(Locale.ROOT).contains(q);
                if (!matchEn && !matchTr) {
                    continue;
                }
            }

            String nativeVal = LanguageSnapshotManager.INSTANCE.getNativeTranslation(key);
            this.visibleRows.add(new RowData(key, en, nativeVal));
        }

        relayoutRightRows(true);
    }

    private int getRightContentWidth() {
        return Math.max(100, (this.rightX1 - this.rightX0) - 10 - SCROLLBAR_W);
    }

    private int getRightInputWidth() {
        return Math.max(60, getRightContentWidth() - TRANSLATE_BTN_W - RESET_BTN_W - ROW_BTN_GAP * 2);
    }

    private int computeInputHeight(String text, int boxWidth) {
        int textAreaW = Math.max(24, boxWidth - 10);
        int visualLines = 1;
        if (text != null && !text.isEmpty()) {
            String[] hardLines = text.split("\n", -1);
            int total = 0;
            for (String hard : hardLines) {
                if (hard.isEmpty()) {
                    total += 1;
                } else {
                    total += Math.max(1, this.font.split(Component.literal(hard), textAreaW).size());
                }
            }
            visualLines = Math.max(1, total);
        }
        int h = MIN_INPUT_H + (visualLines - 1) * LINE_HEIGHT;
        return Math.max(MIN_INPUT_H, Math.min(h, MAX_INPUT_H));
    }

    private void relayoutRightRows(boolean resetWidgets) {
        int contentW = getRightContentWidth();
        int inputW = getRightInputWidth();
        int curY = 0;

        for (RowData row : this.visibleRows) {
            row.relY = curY;
            // 英語原文は ... で省略せず自動改行で全文表示
            List<FormattedCharSequence> wrapped = this.font.split(Component.literal(row.english), contentW);
            row.wrappedEnglish = wrapped.isEmpty() ? List.of(FormattedCharSequence.EMPTY) : wrapped;

            String text = getEffectiveTranslation(row.key);
            row.inputHeight = computeInputHeight(text, inputW);

            if (resetWidgets) {
                row.inputBox = null;
                row.translateBtn = null;
                row.resetBtn = null;
            } else if (row.inputBox != null) {
                row.inputBox.setWidth(inputW);
                row.inputBox.setHeight(row.inputHeight);
            }

            int enH = row.wrappedEnglish.size() * LINE_HEIGHT + 3;
            row.rowHeight = enH + Math.max(row.inputHeight, 18) + 8;
            curY += row.rowHeight;
        }

        this.rightTotalContentH = curY;
        int maxScroll = getRightMaxScroll();
        this.rightScroll = Math.max(0, Math.min(this.rightScroll, maxScroll));
    }

    private void ensureRowWidgets(RowData row) {
        int inputW = getRightInputWidth();
        if (row.inputBox == null) {
            String current = getEffectiveTranslation(row.key);
            row.inputHeight = computeInputHeight(current, inputW);
            MultiLineEditBox box = new MultiLineEditBox(
                    this.font, 0, 0, inputW, row.inputHeight,
                    Component.empty(),
                    Component.translatable("screen.editlocale.edit.input")
            );
            box.setValue(current);
            box.setValueListener(newVal -> {
                onDraftChanged(row, newVal);
                int newH = computeInputHeight(newVal, getRightInputWidth());
                if (newH != row.inputHeight) {
                    row.inputHeight = newH;
                    box.setHeight(newH);
                    relayoutRightRows(false);
                }
            });
            row.inputBox = box;
        }
        if (row.translateBtn == null) {
            row.translateBtn = Button.builder(
                    Component.translatable("screen.editlocale.edit.translate_api"),
                    btn -> triggerSingleTranslation(row)
            ).bounds(0, 0, TRANSLATE_BTN_W, 18).build();
        }
        if (row.resetBtn == null) {
            row.resetBtn = Button.builder(
                    Component.translatable("screen.editlocale.edit.reset"),
                    btn -> resetRow(row)
            ).bounds(0, 0, RESET_BTN_W, 18).build();
        }
        row.translateBtn.active = !row.translating;
        row.resetBtn.active = !row.translating && isKeyEditedInMod(row.key);
    }

    private void onDraftChanged(RowData row, String newValue) {
        String trimmed = newValue.trim();
        String nativeVal = row.nativeTranslation != null ? row.nativeTranslation : "";

        // MODファイル由来と同一に戻した場合は編集扱いから外す
        if (trimmed.equals(nativeVal)) {
            this.draftEdits.remove(row.key);
            if (TranslationOverlayStore.INSTANCE.has(row.key)) {
                this.draftResets.add(row.key);
            } else {
                this.draftResets.remove(row.key);
            }
        } else {
            this.draftResets.remove(row.key);
            this.draftEdits.put(row.key, newValue);
        }

        if (row.resetBtn != null) {
            row.resetBtn.active = !row.translating && isKeyEditedInMod(row.key);
        }
    }

    private void resetRow(RowData row) {
        if (row.translating) {
            return;
        }
        this.draftEdits.remove(row.key);
        if (TranslationOverlayStore.INSTANCE.has(row.key)) {
            this.draftResets.add(row.key);
        } else {
            this.draftResets.remove(row.key);
        }
        String restored = row.nativeTranslation != null ? row.nativeTranslation : "";
        if (row.inputBox != null) {
            row.inputBox.setValue(restored);
        }
        if (row.resetBtn != null) {
            row.resetBtn.active = false;
        }
        relayoutRightRows(false);
    }

    private void triggerSingleTranslation(RowData row) {
        if (row.translating) {
            return;
        }
        row.translating = true;
        if (row.translateBtn != null) {
            row.translateBtn.active = false;
        }
        if (row.resetBtn != null) {
            row.resetBtn.active = false;
        }

        TranslationService.INSTANCE.translate(row.key, row.english)
                .whenComplete((translated, throwable) -> {
                    if (this.minecraft == null) {
                        return;
                    }
                    this.minecraft.execute(() -> {
                        row.translating = false;
                        if (throwable != null) {
                            Throwable cause = throwable instanceof CompletionException && throwable.getCause() != null
                                    ? throwable.getCause()
                                    : throwable;
                            String msg = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
                            EditLocale.LOGGER.warn("Editor translation failed for '{}': {}", row.key, msg);
                            this.statusMessage = Component.translatable("screen.editlocale.status.api_error", msg).getString();
                            this.statusColor = 0xFF6666;
                        } else {
                            String trimmed = translated != null ? translated.trim() : "";
                            if (!trimmed.isEmpty()) {
                                onDraftChanged(row, trimmed);
                                if (row.inputBox != null) {
                                    row.inputBox.setValue(trimmed);
                                }
                                this.statusMessage = "";
                            }
                        }
                        if (row.translateBtn != null) {
                            row.translateBtn.active = true;
                        }
                        if (row.resetBtn != null) {
                            row.resetBtn.active = isKeyEditedInMod(row.key);
                        }
                        relayoutRightRows(false);
                    });
                });
    }

    private void saveAndExit() {
        for (String key : this.draftResets) {
            TranslationOverlayStore.INSTANCE.remove(key);
        }
        Map<String, String> toSave = new HashMap<>();
        for (Map.Entry<String, String> entry : this.draftEdits.entrySet()) {
            String key = entry.getKey();
            String val = entry.getValue().trim();
            if (val.isEmpty()) {
                continue;
            }
            String nativeVal = LanguageSnapshotManager.INSTANCE.getNativeTranslation(key);
            // MODファイルの翻訳と一致している未変更分は本MODに保存しない
            if (nativeVal != null && nativeVal.equals(val)) {
                if (TranslationOverlayStore.INSTANCE.has(key)) {
                    TranslationOverlayStore.INSTANCE.remove(key);
                }
                continue;
            }
            toSave.put(key, val);
        }
        if (!toSave.isEmpty()) {
            TranslationOverlayStore.INSTANCE.putAll(toSave, true);
        }
        onClose();
    }

    private void discardAndExit() {
        this.draftEdits.clear();
        this.draftResets.clear();
        onClose();
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parentScreen);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ===== スクロール計算ヘルパー =====

    private int getLeftTotalHeight() {
        return this.modItems.size() * MOD_ROW_H;
    }

    private int getLeftViewHeight() {
        return Math.max(20, this.bodyBottom - this.bodyTop - 2);
    }

    private boolean isLeftScrollable() {
        return getLeftTotalHeight() > getLeftViewHeight();
    }

    private int getLeftMaxScroll() {
        return Math.max(0, getLeftTotalHeight() - getLeftViewHeight());
    }

    private int getRightViewHeight() {
        return Math.max(20, this.bodyBottom - this.entriesTop - 2);
    }

    private boolean isRightScrollable() {
        return this.rightTotalContentH > getRightViewHeight();
    }

    private int getRightMaxScroll() {
        return Math.max(0, this.rightTotalContentH - getRightViewHeight());
    }

    private int getThumbHeight(int viewH, int totalH) {
        return Math.max(16, viewH * viewH / Math.max(1, totalH));
    }

    private int getThumbY(int topY, int viewH, int totalH, int scrollOffset) {
        int thumbH = getThumbHeight(viewH, totalH);
        int maxScroll = Math.max(1, totalH - viewH);
        return topY + (viewH - thumbH) * scrollOffset / maxScroll;
    }

    @Override
    public void renderBackground(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(guiGraphics, mouseX, mouseY, partialTick);
        guiGraphics.fill(0, 0, this.width, this.height, 0xD810121A);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        // バックグラウンド一括翻訳の進行に合わせてリアルタイムで表示を更新
        boolean batchRunning = BatchTranslationManager.INSTANCE.isRunning();
        int batchDone = BatchTranslationManager.INSTANCE.getCompletedEntries();
        if (batchDone != this.lastBatchCompletedCount) {
            this.lastBatchCompletedCount = batchDone;
            for (RowData row : this.visibleRows) {
                if (row.inputBox != null && !this.draftEdits.containsKey(row.key) && !this.draftResets.contains(row.key)) {
                    String latest = getEffectiveTranslation(row.key);
                    if (!latest.equals(row.inputBox.getValue())) {
                        row.inputBox.setValue(latest);
                    }
                }
            }
        }
        if (this.batchBtn != null) {
            boolean batchSupported = TranslationService.INSTANCE.isBatchTranslationSupported();
            this.batchBtn.setMessage(batchRunning
                    ? Component.translatable("screen.editlocale.editor.batch_cancel")
                    : Component.translatable("screen.editlocale.editor.batch_translate"));
            this.batchBtn.active = batchRunning || batchSupported;
        }

        // 上部バー背景
        guiGraphics.fill(0, 0, this.width, TOP_BAR_H, 0xFF181B26);
        guiGraphics.fill(0, TOP_BAR_H, this.width, TOP_BAR_H + 1, 0xFF3A4058);

        super.render(guiGraphics, mouseX, mouseY, partialTick);

        guiGraphics.drawString(this.font, this.title, PADDING, 11, 0xFFFFFF, false);

        renderLeftPane(guiGraphics, mouseX, mouseY);
        renderRightPane(guiGraphics, mouseX, mouseY, partialTick);

        // 下部ステータスバー
        int footerTextY = this.height - 13;
        if (batchRunning) {
            String prog = BatchTranslationManager.INSTANCE.getStatusSummary();
            guiGraphics.drawString(this.font, truncate(prog, this.width - PADDING * 2), PADDING, footerTextY, 0xFFD966, false);
        } else if (!this.statusMessage.isEmpty()) {
            guiGraphics.drawString(this.font, truncate(this.statusMessage, this.width - PADDING * 2), PADDING, footerTextY, this.statusColor, false);
        }
    }

    private void renderLeftPane(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        guiGraphics.fill(this.leftX0, this.bodyTop, this.leftX1, this.bodyBottom, 0xC0141722);
        guiGraphics.renderOutline(this.leftX0, this.bodyTop, this.leftX1 - this.leftX0, this.bodyBottom - this.bodyTop, 0xFF3A4058);

        if (this.modItems.isEmpty()) {
            guiGraphics.drawWordWrap(this.font, Component.translatable("screen.editlocale.editor.no_mods"),
                    this.leftX0 + 6, this.bodyTop + 10, this.leftX1 - this.leftX0 - 12, 0xAAAAAA);
            return;
        }

        boolean scrollable = isLeftScrollable();
        int rowRight = scrollable ? this.leftX1 - SCROLLBAR_W - 2 : this.leftX1 - 1;

        guiGraphics.enableScissor(this.leftX0 + 1, this.bodyTop + 1, this.leftX1 - 1, this.bodyBottom - 1);
        for (int i = 0; i < this.modItems.size(); i++) {
            ModItem item = this.modItems.get(i);
            int rowTop = this.bodyTop + 1 + i * MOD_ROW_H - this.leftScroll;
            int rowBottom = rowTop + MOD_ROW_H;
            if (rowBottom < this.bodyTop || rowTop > this.bodyBottom) {
                continue;
            }

            boolean selected = item.namespace().equals(this.selectedNamespace);
            boolean hovered = mouseX >= this.leftX0 + 1 && mouseX <= rowRight
                    && mouseY >= Math.max(this.bodyTop + 1, rowTop)
                    && mouseY < Math.min(this.bodyBottom - 1, rowBottom);

            if (selected) {
                guiGraphics.fill(this.leftX0 + 1, rowTop, rowRight, rowBottom - 1, 0x603B6EA5);
                guiGraphics.fill(this.leftX0 + 1, rowTop, this.leftX0 + 3, rowBottom - 1, 0xFF7CC4FF);
            } else if (hovered) {
                guiGraphics.fill(this.leftX0 + 1, rowTop, rowRight, rowBottom - 1, 0x28FFFFFF);
            }

            int untranslated = countUntranslated(item.namespace());
            String badge = untranslated == 0 ? "✓" : String.valueOf(untranslated);
            int badgeColor = untranslated == 0 ? 0x56D39A : 0xFFA94D;
            int badgeW = this.font.width(badge);

            int nameMaxW = Math.max(24, (rowRight - badgeW - 8) - (this.leftX0 + 6));
            guiGraphics.drawString(
                    this.font,
                    truncate(item.displayName(), nameMaxW),
                    this.leftX0 + 6,
                    rowTop + 6,
                    selected ? 0xFFFFFF : 0xD0D6E4,
                    false
            );
            guiGraphics.drawString(
                    this.font,
                    badge,
                    rowRight - badgeW - 4,
                    rowTop + 6,
                    badgeColor,
                    false
            );
        }
        guiGraphics.disableScissor();

        if (scrollable) {
            int sx0 = this.leftX1 - SCROLLBAR_W - 1;
            int viewH = getLeftViewHeight();
            guiGraphics.fill(sx0, this.bodyTop + 1, sx0 + SCROLLBAR_W, this.bodyBottom - 1, 0x452A3048);
            int thumbY = getThumbY(this.bodyTop + 1, viewH, getLeftTotalHeight(), this.leftScroll);
            int thumbH = getThumbHeight(viewH, getLeftTotalHeight());
            guiGraphics.fill(sx0 + 1, thumbY, sx0 + SCROLLBAR_W - 1, thumbY + thumbH,
                    this.draggingLeftScrollbar ? 0xFFA5D8FF : 0xCC7CC4FF);
        }
    }

    private void renderRightPane(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        guiGraphics.fill(this.rightX0, this.entriesTop, this.rightX1, this.bodyBottom, 0xC0141722);
        guiGraphics.renderOutline(this.rightX0, this.entriesTop, this.rightX1 - this.rightX0, this.bodyBottom - this.entriesTop, 0xFF3A4058);

        if (this.visibleRows.isEmpty()) {
            guiGraphics.drawCenteredString(
                    this.font,
                    Component.translatable("screen.editlocale.editor.no_entries"),
                    (this.rightX0 + this.rightX1) / 2,
                    (this.entriesTop + this.bodyBottom) / 2 - 4,
                    0xAAAAAA
            );
            return;
        }

        int contentX = this.rightX0 + 5;
        int contentW = getRightContentWidth();
        int inputW = getRightInputWidth();

        guiGraphics.enableScissor(this.rightX0 + 1, this.entriesTop + 1, this.rightX1 - SCROLLBAR_W - 2, this.bodyBottom - 1);
        for (int i = 0; i < this.visibleRows.size(); i++) {
            RowData row = this.visibleRows.get(i);
            int rowTop = this.entriesTop + 4 + row.relY - this.rightScroll;
            int rowBottom = rowTop + row.rowHeight;
            if (rowBottom < this.entriesTop || rowTop > this.bodyBottom) {
                continue;
            }

            ensureRowWidgets(row);

            // 英語原文（キーは非表示、自動改行で全文表示）
            int enY = rowTop;
            for (FormattedCharSequence line : row.wrappedEnglish) {
                guiGraphics.drawString(this.font, line, contentX, enY, 0xD8E4F8, false);
                enY += LINE_HEIGHT;
            }

            int inputY = enY + 3;
            row.inputBox.setPosition(contentX, inputY);
            row.inputBox.render(guiGraphics, mouseX, mouseY, partialTick);

            int btnX = contentX + inputW + ROW_BTN_GAP;
            row.translateBtn.setPosition(btnX, inputY);
            row.translateBtn.render(guiGraphics, mouseX, mouseY, partialTick);

            row.resetBtn.setPosition(btnX + TRANSLATE_BTN_W + ROW_BTN_GAP, inputY);
            row.resetBtn.render(guiGraphics, mouseX, mouseY, partialTick);

            if (row.translating) {
                int barY = inputY + row.inputHeight + 1;
                guiGraphics.fill(contentX, barY, contentX + inputW, barY + 2, 0xFF2A2640);
                int segW = Math.min(48, Math.max(24, inputW / 4));
                double phase = (Util.getMillis() % 1200L) / 1200.0;
                double pos = phase < 0.5 ? (phase * 2.0) : ((1.0 - phase) * 2.0);
                int segX = contentX + (int) Math.round(pos * (inputW - segW));
                guiGraphics.fill(segX, barY, segX + segW, barY + 2, 0xFF56D39A);
            }

            if (i < this.visibleRows.size() - 1) {
                guiGraphics.fill(contentX, rowBottom - 3, contentX + contentW, rowBottom - 2, 0x28A0A8C0);
            }
        }
        guiGraphics.disableScissor();

        if (isRightScrollable()) {
            int sx0 = this.rightX1 - SCROLLBAR_W - 1;
            int viewH = getRightViewHeight();
            guiGraphics.fill(sx0, this.entriesTop + 1, sx0 + SCROLLBAR_W, this.bodyBottom - 1, 0x452A3048);
            int thumbY = getThumbY(this.entriesTop + 1, viewH, this.rightTotalContentH, this.rightScroll);
            int thumbH = getThumbHeight(viewH, this.rightTotalContentH);
            guiGraphics.fill(sx0 + 1, thumbY, sx0 + SCROLLBAR_W - 1, thumbY + thumbH,
                    this.draggingRightScrollbar ? 0xFFA5D8FF : 0xCC7CC4FF);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            if (this.searchBox != null && this.searchBox.isFocused()) {
                clearRowFocus();
            }
            return true;
        }

        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false;
        }

        // 左ペインスクロールバー
        if (isLeftScrollable()) {
            int sx0 = this.leftX1 - SCROLLBAR_W - 1;
            if (mouseX >= sx0 - 1 && mouseX <= sx0 + SCROLLBAR_W + 1
                    && mouseY >= this.bodyTop && mouseY <= this.bodyBottom) {
                int viewH = getLeftViewHeight();
                int thumbY = getThumbY(this.bodyTop + 1, viewH, getLeftTotalHeight(), this.leftScroll);
                int thumbH = getThumbHeight(viewH, getLeftTotalHeight());
                if (mouseY < thumbY || mouseY > thumbY + thumbH) {
                    int usable = Math.max(1, viewH - thumbH);
                    double ratio = Math.max(0.0, Math.min(1.0, (mouseY - (this.bodyTop + 1) - thumbH / 2.0) / usable));
                    this.leftScroll = (int) Math.round(ratio * getLeftMaxScroll());
                }
                this.draggingLeftScrollbar = true;
                this.dragStartMouseY = mouseY;
                this.dragStartScroll = this.leftScroll;
                return true;
            }
        }

        // 左ペイン MOD 選択
        int leftRowRight = isLeftScrollable() ? this.leftX1 - SCROLLBAR_W - 2 : this.leftX1 - 1;
        if (mouseX >= this.leftX0 + 1 && mouseX <= leftRowRight
                && mouseY >= this.bodyTop + 1 && mouseY < this.bodyBottom - 1) {
            int idx = (int) ((mouseY - (this.bodyTop + 1) + this.leftScroll) / MOD_ROW_H);
            if (idx >= 0 && idx < this.modItems.size()) {
                String ns = this.modItems.get(idx).namespace();
                if (!ns.equals(this.selectedNamespace)) {
                    this.selectedNamespace = ns;
                    this.rightScroll = 0;
                    rebuildVisibleRows();
                }
                return true;
            }
        }

        // 右ペインスクロールバー
        if (isRightScrollable()) {
            int sx0 = this.rightX1 - SCROLLBAR_W - 1;
            if (mouseX >= sx0 - 1 && mouseX <= sx0 + SCROLLBAR_W + 1
                    && mouseY >= this.entriesTop && mouseY <= this.bodyBottom) {
                int viewH = getRightViewHeight();
                int thumbY = getThumbY(this.entriesTop + 1, viewH, this.rightTotalContentH, this.rightScroll);
                int thumbH = getThumbHeight(viewH, this.rightTotalContentH);
                if (mouseY < thumbY || mouseY > thumbY + thumbH) {
                    int usable = Math.max(1, viewH - thumbH);
                    double ratio = Math.max(0.0, Math.min(1.0, (mouseY - (this.entriesTop + 1) - thumbH / 2.0) / usable));
                    this.rightScroll = (int) Math.round(ratio * getRightMaxScroll());
                }
                this.draggingRightScrollbar = true;
                this.dragStartMouseY = mouseY;
                this.dragStartScroll = this.rightScroll;
                return true;
            }
        }

        // 右ペイン各行の入力欄・翻訳・リセットボタン
        if (mouseX >= this.rightX0 + 1 && mouseX <= this.rightX1 - SCROLLBAR_W - 2
                && mouseY >= this.entriesTop + 1 && mouseY < this.bodyBottom - 1) {
            for (RowData row : this.visibleRows) {
                int rowTop = this.entriesTop + 4 + row.relY - this.rightScroll;
                int rowBottom = rowTop + row.rowHeight;
                if (mouseY < rowTop || mouseY > rowBottom) {
                    continue;
                }
                ensureRowWidgets(row);
                int contentX = this.rightX0 + 5;
                int inputW = getRightInputWidth();
                int inputY = rowTop + row.wrappedEnglish.size() * LINE_HEIGHT + 3;
                row.inputBox.setPosition(contentX, inputY);
                int btnX = contentX + inputW + ROW_BTN_GAP;
                row.translateBtn.setPosition(btnX, inputY);
                row.resetBtn.setPosition(btnX + TRANSLATE_BTN_W + ROW_BTN_GAP, inputY);

                if (row.translateBtn.mouseClicked(mouseX, mouseY, button)) {
                    return true;
                }
                if (row.resetBtn.mouseClicked(mouseX, mouseY, button)) {
                    return true;
                }
                if (row.inputBox.mouseClicked(mouseX, mouseY, button)) {
                    if (this.searchBox != null) {
                        this.searchBox.setFocused(false);
                    }
                    setFocusedRow(row);
                    return true;
                }
            }
        }

        clearRowFocus();
        return false;
    }

    private void setFocusedRow(RowData target) {
        if (this.focusedRow != null && this.focusedRow != target && this.focusedRow.inputBox != null) {
            this.focusedRow.inputBox.setFocused(false);
        }
        this.focusedRow = target;
        if (target != null && target.inputBox != null) {
            target.inputBox.setFocused(true);
        }
    }

    private void clearRowFocus() {
        if (this.focusedRow != null && this.focusedRow.inputBox != null) {
            this.focusedRow.inputBox.setFocused(false);
        }
        this.focusedRow = null;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.draggingLeftScrollbar && isLeftScrollable()) {
            int usable = Math.max(1, getLeftViewHeight() - getThumbHeight(getLeftViewHeight(), getLeftTotalHeight()));
            int delta = (int) Math.round((mouseY - this.dragStartMouseY) * getLeftMaxScroll() / usable);
            this.leftScroll = Math.max(0, Math.min(this.dragStartScroll + delta, getLeftMaxScroll()));
            return true;
        }
        if (this.draggingRightScrollbar && isRightScrollable()) {
            int usable = Math.max(1, getRightViewHeight() - getThumbHeight(getRightViewHeight(), this.rightTotalContentH));
            int delta = (int) Math.round((mouseY - this.dragStartMouseY) * getRightMaxScroll() / usable);
            this.rightScroll = Math.max(0, Math.min(this.dragStartScroll + delta, getRightMaxScroll()));
            return true;
        }
        if (this.focusedRow != null && this.focusedRow.inputBox != null
                && this.focusedRow.inputBox.mouseDragged(mouseX, mouseY, button, dragX, dragY)) {
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (this.draggingLeftScrollbar || this.draggingRightScrollbar) {
            this.draggingLeftScrollbar = false;
            this.draggingRightScrollbar = false;
            return true;
        }
        if (this.focusedRow != null && this.focusedRow.inputBox != null) {
            this.focusedRow.inputBox.mouseReleased(mouseX, mouseY, button);
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (isLeftScrollable() && mouseX >= this.leftX0 && mouseX <= this.leftX1
                && mouseY >= this.bodyTop && mouseY <= this.bodyBottom) {
            int step = 20;
            this.leftScroll = Math.max(0, Math.min(this.leftScroll + (scrollY > 0 ? -step : step), getLeftMaxScroll()));
            return true;
        }
        if (isRightScrollable() && mouseX >= this.rightX0 && mouseX <= this.rightX1
                && mouseY >= this.entriesTop && mouseY <= this.bodyBottom) {
            int step = 24;
            this.rightScroll = Math.max(0, Math.min(this.rightScroll + (scrollY > 0 ? -step : step), getRightMaxScroll()));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            discardAndExit();
            return true;
        }
        if (this.focusedRow != null && this.focusedRow.inputBox != null && this.focusedRow.inputBox.isFocused()) {
            if (this.focusedRow.inputBox.keyPressed(keyCode, scanCode, modifiers)) {
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (this.focusedRow != null && this.focusedRow.inputBox != null && this.focusedRow.inputBox.isFocused()) {
            if (this.focusedRow.inputBox.charTyped(codePoint, modifiers)) {
                return true;
            }
        }
        return super.charTyped(codePoint, modifiers);
    }

    private String truncate(String text, int maxWidth) {
        if (this.font.width(text) <= maxWidth) {
            return text;
        }
        return this.font.plainSubstrByWidth(text, Math.max(0, maxWidth - this.font.width("..."))) + "...";
    }
}
