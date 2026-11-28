package net.maruniko.editlang.gui;

import net.maruniko.editlang.core.TranslationOverlayStore;
import net.maruniko.editlang.core.TranslationStatusResolver;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;

public class TranslationEditScreen extends Screen {
    private static final int PANEL_WIDTH = 340;
    private static final int PANEL_HEIGHT = 176;

    private final Screen parentScreen;
    private final ItemStack targetStack;
    private final String translationKey;
    private final String baseEnglish;
    private final boolean initiallyRegistered;
    @Nullable
    private final String currentTranslation;

    private int panelLeft;
    private int panelTop;

    private EditBox translationInput;
    private Button saveButton;
    private Button retranslateButton;
    private Button resetButton;
    private String statusMessage = "";
    private int statusColor = 0xAAAAAA;

    private final long openedAtMillis;
    private boolean ignoreInitialChar = true;

    public TranslationEditScreen(Screen parentScreen, ItemStack targetStack) {
        super(Component.translatable("screen.editlang.edit.title"));
        this.parentScreen = parentScreen;
        this.targetStack = targetStack;
        this.translationKey = targetStack.getDescriptionId();
        this.baseEnglish = TranslationStatusResolver.getBaseEnglish(translationKey);
        this.initiallyRegistered = TranslationStatusResolver.isRegistered(translationKey);
        this.currentTranslation = TranslationStatusResolver.getCurrentTranslation(translationKey);
        this.openedAtMillis = Util.getMillis();
    }

    @Override
    protected void init() {
        this.panelLeft = (this.width - PANEL_WIDTH) / 2;
        this.panelTop = (this.height - PANEL_HEIGHT) / 2;

        // 右上の設定ボタン (⚙)
        this.addRenderableWidget(Button.builder(Component.literal("⚙"), btn -> openConfigScreen())
                .bounds(panelLeft + PANEL_WIDTH - 28, panelTop + 8, 20, 20)
                .tooltip(Tooltip.create(Component.translatable("screen.editlang.edit.open_settings")))
                .build());

        // 訳語入力ボックス
        int inputX = panelLeft + 14;
        int inputY = panelTop + 98;
        int inputW = PANEL_WIDTH - 28;
        this.translationInput = new EditBox(
                this.font, inputX, inputY, inputW, 20,
                Component.translatable("screen.editlang.edit.input")
        );
        this.translationInput.setMaxLength(256);
        if (currentTranslation != null) {
            this.translationInput.setValue(currentTranslation);
        }
        this.addRenderableWidget(this.translationInput);
        this.setInitialFocus(this.translationInput);
        this.translationInput.setFocused(true);

        // 下部アクションボタン (保存 / API翻訳 / リセット / キャンセル)
        int btnY = panelTop + PANEL_HEIGHT - 30;
        int gap = 6;
        int btnW = (PANEL_WIDTH - 28 - gap * 3) / 4;

        this.saveButton = this.addRenderableWidget(Button.builder(
                        Component.translatable("screen.editlang.edit.save"),
                        btn -> saveAndClose()
                ).bounds(panelLeft + 14, btnY, btnW, 20)
                .build());

        this.retranslateButton = this.addRenderableWidget(Button.builder(
                        Component.translatable("screen.editlang.edit.translate_api"),
                        btn -> triggerApiTranslation()
                ).bounds(panelLeft + 14 + (btnW + gap), btnY, btnW, 20)
                .build());

        this.resetButton = this.addRenderableWidget(Button.builder(
                        Component.translatable("screen.editlang.edit.reset"),
                        btn -> resetAndClose()
                ).bounds(panelLeft + 14 + (btnW + gap) * 2, btnY, btnW, 20)
                .build());
        this.resetButton.active = TranslationOverlayStore.INSTANCE.has(translationKey);

        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.cancel"),
                        btn -> onClose()
                ).bounds(panelLeft + 14 + (btnW + gap) * 3, btnY, btnW, 20)
                .build());

        // 未登録時の初期動作（Step 4 でここにAPI自動翻訳を接続）
        if (!initiallyRegistered) {
            setStatus(Component.translatable("screen.editlang.status.unregistered").getString(), 0xFFD966);
        } else {
            setStatus(Component.translatable("screen.editlang.status.registered").getString(), 0x93C47D);
        }
    }

    private void saveAndClose() {
        String value = this.translationInput.getValue().trim();
        if (value.isEmpty()) {
            setStatus(Component.translatable("screen.editlang.status.empty_error").getString(), 0xFF6666);
            return;
        }
        TranslationOverlayStore.INSTANCE.put(translationKey, value);
        onClose();
    }

    private void resetAndClose() {
        TranslationOverlayStore.INSTANCE.remove(translationKey);
        onClose();
    }

    private void triggerApiTranslation() {
        // Step 4 で TranslationService による非同期API翻訳に置き換え
        setStatus(Component.translatable("screen.editlang.status.api_not_ready").getString(), 0xFFCC66);
    }

    private void openConfigScreen() {
        // Step 4 で EditLangConfigScreen への遷移に置き換え
        setStatus(Component.translatable("screen.editlang.status.settings_not_ready").getString(), 0xFFCC66);
    }

    private void setStatus(String message, int color) {
        this.statusMessage = message;
        this.statusColor = color;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            saveAndClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (this.ignoreInitialChar) {
            this.ignoreInitialChar = false;
            if (Util.getMillis() - this.openedAtMillis < 50L) {
                return true;
            }
        }
        return super.charTyped(codePoint, modifiers);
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

        // パネル背景と枠線
        guiGraphics.fill(panelLeft, panelTop, panelLeft + PANEL_WIDTH, panelTop + PANEL_HEIGHT, 0xE6181820);
        guiGraphics.renderOutline(panelLeft, panelTop, PANEL_WIDTH, PANEL_HEIGHT, 0xFF5A5A6E);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);

        int contentX = panelLeft + 14;
        int maxTextWidth = PANEL_WIDTH - 60;

        // アイテムアイコン + タイトル + 翻訳キー
        guiGraphics.renderItem(targetStack, contentX, panelTop + 10);
        guiGraphics.drawString(this.font, this.title, contentX + 24, panelTop + 10, 0xFFFFFF, false);
        guiGraphics.drawString(
                this.font,
                truncate(translationKey, maxTextWidth),
                contentX + 24, panelTop + 21,
                0xA0A0B0, false
        );

        // 区切り線
        guiGraphics.fill(panelLeft + 10, panelTop + 36, panelLeft + PANEL_WIDTH - 10, panelTop + 37, 0xFF3A3A4A);

        // ベース英語単語 (en_us)
        guiGraphics.drawString(
                this.font,
                Component.translatable("screen.editlang.edit.base_english", truncate(baseEnglish, PANEL_WIDTH - 110)),
                contentX, panelTop + 46,
                0xD0E0FF, false
        );

        // 現在の訳語
        String currentDisplay = currentTranslation != null
                ? currentTranslation
                : Component.translatable("screen.editlang.edit.unregistered_label").getString();
        int currentColor = currentTranslation != null ? 0xC8F7C5 : 0xFFAA88;
        guiGraphics.drawString(
                this.font,
                Component.translatable("screen.editlang.edit.current_translation", truncate(currentDisplay, PANEL_WIDTH - 110)),
                contentX, panelTop + 62,
                currentColor, false
        );

        // 入力ラベル
        guiGraphics.drawString(
                this.font,
                Component.translatable("screen.editlang.edit.input_label"),
                contentX, panelTop + 84,
                0xCCCCCC, false
        );

        // ステータス行
        if (!statusMessage.isEmpty()) {
            guiGraphics.drawString(
                    this.font,
                    truncate(statusMessage, PANEL_WIDTH - 28),
                    contentX, panelTop + 124,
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