package net.maruniko.editlang.gui;

import net.maruniko.editlang.config.EditLangConfig;
import net.maruniko.editlang.config.TranslationEngineType;
import net.maruniko.editlang.core.TranslationOverlayStore;
import net.maruniko.editlang.pack.ResourcePackExporter;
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

public class EditLangConfigScreen extends Screen {
    private static final int PANEL_WIDTH = 380;
    private static final int PANEL_HEIGHT = 232;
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

    private boolean showApiKey = false;
    private String statusMessage = "";
    private int statusColor = 0x93C47D;

    private int panelLeft;
    private int panelTop;

    public EditLangConfigScreen(Screen parentScreen) {
        super(Component.translatable("screen.editlang.config.title"));
        this.parentScreen = parentScreen;
        loadFromConfig();
    }

    private void loadFromConfig() {
        this.selectedEngine = EditLangConfig.TRANSLATION_ENGINE.get();
        this.targetLanguage = EditLangConfig.TARGET_LANGUAGE.get();
        this.myMemoryEmail = EditLangConfig.MYMEMORY_EMAIL.get();
        this.geminiApiKey = EditLangConfig.GEMINI_API_KEY.get();
        this.geminiModel = EditLangConfig.GEMINI_MODEL.get();
        this.geminiSystemPrompt = EditLangConfig.GEMINI_SYSTEM_PROMPT.get();
        this.openAiBaseUrl = EditLangConfig.OPENAI_BASE_URL.get();
        this.openAiApiKey = EditLangConfig.OPENAI_API_KEY.get();
        this.openAiModel = EditLangConfig.OPENAI_MODEL.get();
        this.openAiSystemPrompt = EditLangConfig.OPENAI_SYSTEM_PROMPT.get();
    }

    @Override
    protected void init() {
        this.panelLeft = (this.width - PANEL_WIDTH) / 2;
        this.panelTop = (this.height - PANEL_HEIGHT) / 2;

        int contentX = panelLeft + 14;
        int fieldX = contentX + LABEL_WIDTH;
        int fieldW = PANEL_WIDTH - 28 - LABEL_WIDTH;

        // 1. 翻訳エンジン切替 (左) + 対象言語 (右)
        int generalY = panelTop + 28;
        this.addRenderableWidget(CycleButton.<TranslationEngineType>builder(this::engineLabel)
                .withValues(TranslationEngineType.values())
                .withInitialValue(this.selectedEngine)
                .create(contentX, generalY, 210, 20,
                        Component.translatable("screen.editlang.config.engine"),
                        (button, value) -> {
                            this.selectedEngine = value;
                            rebuildWidgets();
                        }));

        EditBox langBox = new EditBox(this.font, panelLeft + PANEL_WIDTH - 80, generalY + 1, 66, 18,
                Component.translatable("screen.editlang.config.target_lang"));
        langBox.setMaxLength(16);
        langBox.setValue(this.targetLanguage);
        langBox.setResponder(v -> this.targetLanguage = v);
        this.addRenderableWidget(langBox);

        // 2. 選択中エンジン別の設定フィールド
        int rowY = panelTop + 58;
        int rowStep = 23;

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

        // 3. リソースパック入出力ボタン行
        int packY = panelTop + 158;
        int gap = 6;
        int packBtnW = (PANEL_WIDTH - 28 - gap * 2) / 3;

        this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlang.config.import_pack"),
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
                Component.translatable("screen.editlang.config.export_pack"),
                btn -> exportResourcePack()
        ).bounds(contentX + packBtnW + gap, packY, packBtnW, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlang.config.open_pack_folder"),
                btn -> Util.getPlatform().openPath(Minecraft.getInstance().getResourcePackDirectory())
        ).bounds(contentX + (packBtnW + gap) * 2, packY, packBtnW, 20).build());

        // 4. 下部ボタン: 保存して閉じる / キャンセル
        int bottomY = panelTop + PANEL_HEIGHT - 28;
        int actionW = (PANEL_WIDTH - 28 - gap) / 2;

        this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlang.config.save_close"),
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
                ? Component.translatable("screen.editlang.config.hide")
                : Component.translatable("screen.editlang.config.show");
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
                    "screen.editlang.config.export_success",
                    result.outputPath().getFileName().toString(),
                    result.entryCount(),
                    result.namespaceCount()
            ).getString();
            this.statusColor = 0x93C47D;
        } catch (Exception e) {
            this.statusMessage = Component.translatable("screen.editlang.config.export_error", e.getMessage()).getString();
            this.statusColor = 0xFF6666;
        }
    }

    private void saveAndClose() {
        EditLangConfig.TRANSLATION_ENGINE.set(this.selectedEngine);
        EditLangConfig.TARGET_LANGUAGE.set(this.targetLanguage.trim().isEmpty() ? "auto" : this.targetLanguage.trim());
        EditLangConfig.MYMEMORY_EMAIL.set(this.myMemoryEmail.trim());
        EditLangConfig.GEMINI_API_KEY.set(this.geminiApiKey.trim());
        EditLangConfig.GEMINI_MODEL.set(this.geminiModel.trim());
        EditLangConfig.GEMINI_SYSTEM_PROMPT.set(this.geminiSystemPrompt.trim());
        EditLangConfig.OPENAI_BASE_URL.set(this.openAiBaseUrl.trim());
        EditLangConfig.OPENAI_API_KEY.set(this.openAiApiKey.trim());
        EditLangConfig.OPENAI_MODEL.set(this.openAiModel.trim());
        EditLangConfig.OPENAI_SYSTEM_PROMPT.set(this.openAiSystemPrompt.trim());
        EditLangConfig.SPEC.save();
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
                "screen.editlang.config.override_count",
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
                Component.translatable("screen.editlang.config.target_lang"),
                panelLeft + PANEL_WIDTH - 134, panelTop + 34,
                0xCCCCCC, false
        );

        // エンジン固有フィールドのラベル
        int rowY = panelTop + 63;
        int rowStep = 23;
        switch (this.selectedEngine) {
            case MYMEMORY -> {
                guiGraphics.drawString(this.font, Component.translatable("screen.editlang.config.mymemory_email"),
                        contentX, rowY, 0xCCCCCC, false);
                guiGraphics.drawString(this.font, Component.translatable("screen.editlang.config.mymemory_hint"),
                        contentX, rowY + 26, 0x9090A5, false);
            }
            case GEMINI -> {
                guiGraphics.drawString(this.font, Component.translatable("screen.editlang.config.api_key"),
                        contentX, rowY, 0xCCCCCC, false);
                guiGraphics.drawString(this.font, Component.translatable("screen.editlang.config.model"),
                        contentX, rowY + rowStep, 0xCCCCCC, false);
                guiGraphics.drawString(this.font, Component.translatable("screen.editlang.config.system_prompt"),
                        contentX, rowY + rowStep * 2, 0xCCCCCC, false);
            }
            case OPENAI_COMPATIBLE -> {
                guiGraphics.drawString(this.font, Component.translatable("screen.editlang.config.base_url"),
                        contentX, rowY, 0xCCCCCC, false);
                guiGraphics.drawString(this.font, Component.translatable("screen.editlang.config.api_key"),
                        contentX, rowY + rowStep, 0xCCCCCC, false);
                guiGraphics.drawString(this.font, Component.translatable("screen.editlang.config.model"),
                        contentX, rowY + rowStep * 2, 0xCCCCCC, false);
                guiGraphics.drawString(this.font, Component.translatable("screen.editlang.config.system_prompt"),
                        contentX, rowY + rowStep * 3, 0xCCCCCC, false);
            }
        }

        // リソースパック区切り線
        guiGraphics.fill(panelLeft + 10, panelTop + 150, panelLeft + PANEL_WIDTH - 10, panelTop + 151, 0xFF3A3A4A);

        // ステータス表示
        if (!statusMessage.isEmpty()) {
            guiGraphics.drawString(
                    this.font,
                    truncate(statusMessage, PANEL_WIDTH - 28),
                    contentX, panelTop + 184,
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