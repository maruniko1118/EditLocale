package net.maruniko.editlocale.gui;

import net.maruniko.editlocale.config.EditLocaleConfig;
import net.maruniko.editlocale.config.TranslationEngineType;
import net.maruniko.editlocale.core.TranslationOverlayStore;
import net.maruniko.editlocale.pack.ResourcePackExporter;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.function.Consumer;

public class EditLocaleConfigScreen extends Screen {
    private static final int PANEL_WIDTH = 390;
    private static final int PANEL_HEIGHT = 274;
    private static final int LABEL_WIDTH = 104;

    private final Screen parentScreen;

    private TranslationEngineType selectedEngine;
    private String targetLanguage;
    private String myMemoryEmail;
    private String geminiApiKey;
    private String geminiModel;
    private String geminiSystemPrompt;
    private String openAiBaseUrl;
    private String openAiApiKey;
    private String openAiModel;
    private String openAiSystemPrompt;

    private String batchRpmText;
    private String batchTpmText;
    private String batchRpdText;
    private String batchMaxItemsText;

    private boolean showApiKey = false;
    private String statusMessage = "";
    private int statusColor = 0x93C47D;

    private int panelLeft;
    private int panelTop;

    public EditLocaleConfigScreen(Screen parentScreen) {
        super(Component.translatable("screen.editlocale.config.title"));
        this.parentScreen = parentScreen;
        loadFromConfig();
    }

    private void loadFromConfig() {
        this.selectedEngine = EditLocaleConfig.TRANSLATION_ENGINE.get();
        this.targetLanguage = EditLocaleConfig.TARGET_LANGUAGE.get();
        this.myMemoryEmail = EditLocaleConfig.MYMEMORY_EMAIL.get();
        this.geminiApiKey = EditLocaleConfig.GEMINI_API_KEY.get();
        this.geminiModel = EditLocaleConfig.GEMINI_MODEL.get();
        this.geminiSystemPrompt = EditLocaleConfig.GEMINI_SYSTEM_PROMPT.get();
        this.openAiBaseUrl = EditLocaleConfig.OPENAI_BASE_URL.get();
        this.openAiApiKey = EditLocaleConfig.OPENAI_API_KEY.get();
        this.openAiModel = EditLocaleConfig.OPENAI_MODEL.get();
        this.openAiSystemPrompt = EditLocaleConfig.OPENAI_SYSTEM_PROMPT.get();
        this.batchRpmText = String.valueOf(EditLocaleConfig.BATCH_RPM.get());
        this.batchTpmText = String.valueOf(EditLocaleConfig.BATCH_TPM.get());
        this.batchRpdText = String.valueOf(EditLocaleConfig.BATCH_RPD.get());
        this.batchMaxItemsText = String.valueOf(EditLocaleConfig.BATCH_MAX_ITEMS.get());
    }

    @Override
    protected void init() {
        this.panelLeft = (this.width - PANEL_WIDTH) / 2;
        this.panelTop = (this.height - PANEL_HEIGHT) / 2;

        int contentX = panelLeft + 14;
        int fieldX = contentX + LABEL_WIDTH;
        int fieldW = PANEL_WIDTH - 28 - LABEL_WIDTH;

        // 1. 翻訳エンジン切替 (左) + 対象言語 (右)
        int generalY = panelTop + 26;
        this.addRenderableWidget(CycleButton.<TranslationEngineType>builder(this::engineLabel)
                .withValues(TranslationEngineType.values())
                .withInitialValue(this.selectedEngine)
                .create(contentX, generalY, 210, 20,
                        Component.translatable("screen.editlocale.config.engine"),
                        (button, value) -> {
                            this.selectedEngine = value;
                            rebuildWidgets();
                        }));

        EditBox langBox = new EditBox(this.font, panelLeft + PANEL_WIDTH - 80, generalY + 1, 66, 18,
                Component.translatable("screen.editlocale.config.target_lang"));
        langBox.setMaxLength(16);
        langBox.setValue(this.targetLanguage);
        langBox.setResponder(v -> this.targetLanguage = v);
        this.addRenderableWidget(langBox);

        // 2. 選択中エンジン別の設定フィールド
        int rowY = panelTop + 54;
        int rowStep = 22;

        switch (this.selectedEngine) {
            case MYMEMORY -> addTextRow(fieldX, rowY, fieldW, 128, this.myMemoryEmail, v -> this.myMemoryEmail = v);
            case GEMINI -> {
                addSecretRow(fieldX, rowY, fieldW, this.geminiApiKey, v -> this.geminiApiKey = v);
                addTextRow(fieldX, rowY + rowStep, fieldW, 128, this.geminiModel, v -> this.geminiModel = v);
                addTextRow(fieldX, rowY + rowStep * 2, fieldW, 1024, this.geminiSystemPrompt, v -> this.geminiSystemPrompt = v);
            }
            case OPENAI_COMPATIBLE -> {
                addTextRow(fieldX, rowY, fieldW, 256, this.openAiBaseUrl, v -> this.openAiBaseUrl = v);
                addSecretRow(fieldX, rowY + rowStep, fieldW, this.openAiApiKey, v -> this.openAiApiKey = v);
                addTextRow(fieldX, rowY + rowStep * 2, fieldW, 128, this.openAiModel, v -> this.openAiModel = v);
                addTextRow(fieldX, rowY + rowStep * 3, fieldW, 1024, this.openAiSystemPrompt, v -> this.openAiSystemPrompt = v);
            }
        }

        // 3. 一括翻訳レート制限設定 (RPM / TPM / RPD / バッチ件数 + プリセット)
        int rateY = panelTop + 150;
        int numW = 54;
        int numGap = 6;
        addNumericRow(contentX + 28, rateY, numW, this.batchRpmText, v -> this.batchRpmText = v);
        addNumericRow(contentX + 28 + numW + numGap + 28, rateY, numW + 8, this.batchTpmText, v -> this.batchTpmText = v);
        addNumericRow(contentX + 28 + (numW + numGap + 28) * 2 + 8, rateY, numW + 8, this.batchRpdText, v -> this.batchRpdText = v);
        addNumericRow(panelLeft + PANEL_WIDTH - 14 - 38, rateY, 38, this.batchMaxItemsText, v -> this.batchMaxItemsText = v);

        int presetY = rateY + 22;
        int presetW = 114;
        this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlocale.config.preset_gemma_free"),
                btn -> {
                    this.batchRpmText = "30";
                    this.batchTpmText = "16000";
                    this.batchRpdText = "14400";
                    this.batchMaxItemsText = "25";
                    rebuildWidgets();
                }
        ).bounds(contentX, presetY, presetW, 16).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlocale.config.preset_paid"),
                btn -> {
                    this.batchRpmText = "60";
                    this.batchTpmText = "250000";
                    this.batchRpdText = "10000";
                    this.batchMaxItemsText = "40";
                    rebuildWidgets();
                }
        ).bounds(contentX + presetW + 6, presetY, 84, 16).build());

        // 4. リソースパック入出力ボタン行
        int packY = panelTop + 198;
        int gap = 6;
        int packBtnW = (PANEL_WIDTH - 28 - gap * 2) / 3;

        this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlocale.config.import_pack"),
                btn -> {
                    if (this.minecraft != null) {
                        this.minecraft.setScreen(new ResourcePackImportScreen(this, msg -> {
                            this.statusMessage = msg;
                            this.statusColor = 0x93C47D;
                        }));
                    }
                }
        ).bounds(contentX, packY, packBtnW, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlocale.config.export_pack"),
                btn -> exportResourcePack()
        ).bounds(contentX + packBtnW + gap, packY, packBtnW, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlocale.config.open_pack_folder"),
                btn -> Util.getPlatform().openPath(Minecraft.getInstance().getResourcePackDirectory())
        ).bounds(contentX + (packBtnW + gap) * 2, packY, packBtnW, 20).build());

        // 5. 下部ボタン: 保存して閉じる / キャンセル
        int bottomY = panelTop + PANEL_HEIGHT - 28;
        int actionW = (PANEL_WIDTH - 28 - gap) / 2;

        this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlocale.config.save_close"),
                btn -> saveAndClose()
        ).bounds(contentX, bottomY, actionW, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.cancel"),
                btn -> onClose()
        ).bounds(contentX + actionW + gap, bottomY, actionW, 20).build());
    }

    private void addTextRow(int x, int y, int width, int maxLen, String initialValue, Consumer<String> onChange) {
        EditBox box = new EditBox(this.font, x, y, width, 18, Component.empty());
        box.setMaxLength(maxLen);
        box.setValue(initialValue);
        box.setResponder(onChange);
        this.addRenderableWidget(box);
    }

    private void addNumericRow(int x, int y, int width, String initialValue, Consumer<String> onChange) {
        EditBox box = new EditBox(this.font, x, y, width, 16, Component.empty());
        box.setMaxLength(8);
        box.setValue(initialValue);
        box.setFilter(s -> s.isEmpty() || s.chars().allMatch(Character::isDigit));
        box.setResponder(onChange);
        this.addRenderableWidget(box);
    }

    private void addSecretRow(int x, int y, int width, String initialValue, Consumer<String> onChange) {
        int toggleW = 42;
        EditBox box = new EditBox(this.font, x, y, width - toggleW - 4, 18, Component.empty());
        box.setMaxLength(256);
        box.setValue(initialValue);
        box.setResponder(onChange);
        if (!this.showApiKey) {
            box.setFormatter((text, firstCharIndex) ->
                    FormattedCharSequence.forward("*".repeat(text.length()), Style.EMPTY));
        }
        this.addRenderableWidget(box);

        Component toggleLabel = this.showApiKey
                ? Component.translatable("screen.editlocale.config.hide")
                : Component.translatable("screen.editlocale.config.show");
        this.addRenderableWidget(Button.builder(toggleLabel, btn -> {
            this.showApiKey = !this.showApiKey;
            rebuildWidgets();
        }).bounds(x + width - toggleW, y - 1, toggleW, 20).build());
    }

    private Component engineLabel(TranslationEngineType type) {
        return switch (type) {
            case MYMEMORY -> Component.literal("MyMemory");
            case GEMINI -> Component.literal("Gemini");
            case OPENAI_COMPATIBLE -> Component.literal("OpenAI互換");
        };
    }

    private void exportResourcePack() {
        try {
            ResourcePackExporter.ExportResult result = ResourcePackExporter.exportCurrentLanguage();
            this.statusMessage = Component.translatable(
                    "screen.editlocale.config.export_success",
                    result.outputPath().getFileName().toString(),
                    result.entryCount(),
                    result.namespaceCount()
            ).getString();
            this.statusColor = 0x93C47D;
        } catch (Exception e) {
            this.statusMessage = Component.translatable("screen.editlocale.config.export_error", e.getMessage()).getString();
            this.statusColor = 0xFF6666;
        }
    }

    private int parseIntClamped(String text, int fallback, int min, int max) {
        try {
            int val = Integer.parseInt(text.trim());
            return Math.max(min, Math.min(val, max));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private void saveAndClose() {
        EditLocaleConfig.TRANSLATION_ENGINE.set(this.selectedEngine);
        EditLocaleConfig.TARGET_LANGUAGE.set(this.targetLanguage.trim().isEmpty() ? "auto" : this.targetLanguage.trim());
        EditLocaleConfig.MYMEMORY_EMAIL.set(this.myMemoryEmail.trim());
        EditLocaleConfig.GEMINI_API_KEY.set(this.geminiApiKey.trim());
        EditLocaleConfig.GEMINI_MODEL.set(this.geminiModel.trim());
        EditLocaleConfig.GEMINI_SYSTEM_PROMPT.set(this.geminiSystemPrompt.trim());
        EditLocaleConfig.OPENAI_BASE_URL.set(this.openAiBaseUrl.trim());
        EditLocaleConfig.OPENAI_API_KEY.set(this.openAiApiKey.trim());
        EditLocaleConfig.OPENAI_MODEL.set(this.openAiModel.trim());
        EditLocaleConfig.OPENAI_SYSTEM_PROMPT.set(this.openAiSystemPrompt.trim());

        EditLocaleConfig.BATCH_RPM.set(parseIntClamped(this.batchRpmText, 30, 1, 10000));
        EditLocaleConfig.BATCH_TPM.set(parseIntClamped(this.batchTpmText, 16000, 1000, 10000000));
        EditLocaleConfig.BATCH_RPD.set(parseIntClamped(this.batchRpdText, 14400, 1, 1000000));
        EditLocaleConfig.BATCH_MAX_ITEMS.set(parseIntClamped(this.batchMaxItemsText, 25, 1, 100));

        EditLocaleConfig.SPEC.save();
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

    @Override
    public void renderBackground(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(guiGraphics, mouseX, mouseY, partialTick);
        guiGraphics.fill(panelLeft, panelTop, panelLeft + PANEL_WIDTH, panelTop + PANEL_HEIGHT, 0xE6181820);
        guiGraphics.renderOutline(panelLeft, panelTop, PANEL_WIDTH, PANEL_HEIGHT, 0xFF5A5A6E);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);

        int contentX = panelLeft + 14;

        // タイトル + 現在の編集済み件数
        guiGraphics.drawString(this.font, this.title, contentX, panelTop + 10, 0xFFFFFF, false);
        String countText = Component.translatable(
                "screen.editlocale.config.override_count",
                TranslationOverlayStore.INSTANCE.getCurrentLanguage(),
                TranslationOverlayStore.INSTANCE.getAll().size()
        ).getString();
        guiGraphics.drawString(
                this.font,
                countText,
                panelLeft + PANEL_WIDTH - 14 - this.font.width(countText),
                panelTop + 10,
                0xA0B8D8, false
        );

        // 対象言語ラベル
        guiGraphics.drawString(
                this.font,
                Component.translatable("screen.editlocale.config.target_lang"),
                panelLeft + PANEL_WIDTH - 134, panelTop + 32,
                0xCCCCCC, false
        );

        // エンジン固有フィールドのラベル
        int rowY = panelTop + 59;
        int rowStep = 22;
        switch (this.selectedEngine) {
            case MYMEMORY -> {
                guiGraphics.drawString(this.font, Component.translatable("screen.editlocale.config.mymemory_email"),
                        contentX, rowY, 0xCCCCCC, false);
                guiGraphics.drawString(this.font, Component.translatable("screen.editlocale.config.mymemory_hint"),
                        contentX, rowY + 24, 0x9090A5, false);
            }
            case GEMINI -> {
                guiGraphics.drawString(this.font, Component.translatable("screen.editlocale.config.api_key"),
                        contentX, rowY, 0xCCCCCC, false);
                guiGraphics.drawString(this.font, Component.translatable("screen.editlocale.config.model"),
                        contentX, rowY + rowStep, 0xCCCCCC, false);
                guiGraphics.drawString(this.font, Component.translatable("screen.editlocale.config.system_prompt"),
                        contentX, rowY + rowStep * 2, 0xCCCCCC, false);
            }
            case OPENAI_COMPATIBLE -> {
                guiGraphics.drawString(this.font, Component.translatable("screen.editlocale.config.base_url"),
                        contentX, rowY, 0xCCCCCC, false);
                guiGraphics.drawString(this.font, Component.translatable("screen.editlocale.config.api_key"),
                        contentX, rowY + rowStep, 0xCCCCCC, false);
                guiGraphics.drawString(this.font, Component.translatable("screen.editlocale.config.model"),
                        contentX, rowY + rowStep * 2, 0xCCCCCC, false);
                guiGraphics.drawString(this.font, Component.translatable("screen.editlocale.config.system_prompt"),
                        contentX, rowY + rowStep * 3, 0xCCCCCC, false);
            }
        }

        // レート制限セクション
        int rateY = panelTop + 150;
        guiGraphics.fill(panelLeft + 10, rateY - 8, panelLeft + PANEL_WIDTH - 10, rateY - 7, 0xFF3A3A4A);
        int numW = 54;
        int numGap = 6;
        guiGraphics.drawString(this.font, "RPM:", contentX, rateY + 4, 0xA8C7FA, false);
        guiGraphics.drawString(this.font, "TPM:", contentX + 28 + numW + numGap, rateY + 4, 0xA8C7FA, false);
        guiGraphics.drawString(this.font, "RPD:", contentX + 28 + (numW + numGap + 28) * 2 - 20, rateY + 4, 0xA8C7FA, false);
        guiGraphics.drawString(this.font, Component.translatable("screen.editlocale.config.batch_items_short"),
                panelLeft + PANEL_WIDTH - 14 - 38 - 30, rateY + 4, 0xA8C7FA, false);

        // リソースパック区切り線
        guiGraphics.fill(panelLeft + 10, panelTop + 192, panelLeft + PANEL_WIDTH - 10, panelTop + 193, 0xFF3A3A4A);

        // ステータス表示
        if (!statusMessage.isEmpty()) {
            guiGraphics.drawString(
                    this.font,
                    truncate(statusMessage, PANEL_WIDTH - 28),
                    contentX, panelTop + 224,
                    statusColor, false
            );
        }
    }

    private String truncate(String text, int maxWidth) {
        if (this.font.width(text) <= maxWidth) {
            return text;
        }
        return this.font.plainSubstrByWidth(text, Math.max(0, maxWidth - this.font.width("..."))) + "...";
    }
}