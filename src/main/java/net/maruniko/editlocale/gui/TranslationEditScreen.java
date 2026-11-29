package net.maruniko.editlocale.gui;

import net.maruniko.editlocale.EditLocale;
import net.maruniko.editlocale.api.TranslationService;
import net.maruniko.editlocale.core.TranslationOverlayStore;
import net.maruniko.editlocale.core.TranslationStatusResolver;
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
import java.util.concurrent.CompletionException;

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
    private final long openedAtMillis;

    private int panelLeft;
    private int panelTop;

    private EditBox translationInput;
    private Button saveButton;
    private Button retranslateButton;
    private Button resetButton;

    private boolean ignoreInitialChar = true;
    private boolean autoTranslateAttempted = false;
    private boolean translating = false;
    private boolean closed = false;
    private String draftValue;

    private String statusMessage = "";
    private int statusColor = 0xAAAAAA;

    public TranslationEditScreen(Screen parentScreen, ItemStack targetStack) {
        this(parentScreen, targetStack, null);
    }

    public TranslationEditScreen(Screen parentScreen, ItemStack targetStack, @Nullable String initialErrorMessage) {
        super(Component.translatable("screen.editlocale.edit.title"));
        this.parentScreen = parentScreen;
        this.targetStack = targetStack;
        this.translationKey = targetStack.getDescriptionId();
        this.baseEnglish = TranslationStatusResolver.getBaseEnglish(translationKey);
        this.initiallyRegistered = TranslationStatusResolver.isRegistered(translationKey);
        this.currentTranslation = TranslationStatusResolver.getCurrentTranslation(translationKey);
        this.draftValue = currentTranslation != null ? currentTranslation : "";
        this.openedAtMillis = Util.getMillis();

        if (initialErrorMessage != null && !initialErrorMessage.isBlank()) {
            this.autoTranslateAttempted = true;
            setStatus(
                    Component.translatable("screen.editlocale.status.api_error", initialErrorMessage).getString(),
                    0xFF6666
            );
        }
    }

    @Override
    protected void init() {
        this.panelLeft = (this.width - PANEL_WIDTH) / 2;
        this.panelTop = (this.height - PANEL_HEIGHT) / 2;

        // 右上の設定ボタン (⚙)
        this.addRenderableWidget(Button.builder(Component.literal("⚙"), btn -> openConfigScreen())
                .bounds(panelLeft + PANEL_WIDTH - 28, panelTop + 8, 20, 20)
                .tooltip(Tooltip.create(Component.translatable("screen.editlocale.edit.open_settings")))
                .build());

        // 訳語入力ボックス
        int inputX = panelLeft + 14;
        int inputY = panelTop + 98;
        int inputW = PANEL_WIDTH - 28;
        this.translationInput = new EditBox(
                this.font, inputX, inputY, inputW, 20,
                Component.translatable("screen.editlocale.edit.input")
        );
        this.translationInput.setMaxLength(256);
        this.translationInput.setValue(this.draftValue);
        this.translationInput.setResponder(val -> this.draftValue = val);
        this.addRenderableWidget(this.translationInput);
        this.setInitialFocus(this.translationInput);
        this.translationInput.setFocused(true);

        // 下部アクションボタン (保存 / API翻訳 / リセット / キャンセル)
        int btnY = panelTop + PANEL_HEIGHT - 30;
        int gap = 6;
        int btnW = (PANEL_WIDTH - 28 - gap * 3) / 4;

        this.saveButton = this.addRenderableWidget(Button.builder(
                        Component.translatable("screen.editlocale.edit.save"),
                        btn -> saveAndClose()
                ).bounds(panelLeft + 14, btnY, btnW, 20)
                .build());

        this.retranslateButton = this.addRenderableWidget(Button.builder(
                        Component.translatable("screen.editlocale.edit.translate_api"),
                        btn -> triggerApiTranslation()
                ).bounds(panelLeft + 14 + (btnW + gap), btnY, btnW, 20)
                .build());

        this.resetButton = this.addRenderableWidget(Button.builder(
                        Component.translatable("screen.editlocale.edit.reset"),
                        btn -> resetAndClose()
                ).bounds(panelLeft + 14 + (btnW + gap) * 2, btnY, btnW, 20)
                .build());

        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.cancel"),
                        btn -> onClose()
                ).bounds(panelLeft + 14 + (btnW + gap) * 3, btnY, btnW, 20)
                .build());

        updateButtonStates();

        // キー未登録かつ初期エラー未設定のときは初回表示時に自動でAPI翻訳を実行
        if (!initiallyRegistered && !autoTranslateAttempted) {
            this.autoTranslateAttempted = true;
            triggerApiTranslation();
        } else if (statusMessage.isEmpty()) {
            setStatus(Component.translatable("screen.editlocale.status.registered").getString(), 0x93C47D);
        }
    }

    private void updateButtonStates() {
        if (this.saveButton != null) {
            this.saveButton.active = !translating;
        }
        if (this.retranslateButton != null) {
            this.retranslateButton.active = !translating;
        }
        if (this.resetButton != null) {
            this.resetButton.active = !translating && TranslationOverlayStore.INSTANCE.has(translationKey);
        }
    }

    private void saveAndClose() {
        if (translating) {
            return;
        }
        String value = this.translationInput.getValue().trim();
        if (value.isEmpty()) {
            setStatus(Component.translatable("screen.editlocale.status.empty_error").getString(), 0xFF6666);
            return;
        }
        TranslationOverlayStore.INSTANCE.put(translationKey, value);
        onClose();
    }

    private void resetAndClose() {
        if (translating) {
            return;
        }
        TranslationOverlayStore.INSTANCE.remove(translationKey);
        onClose();
    }

    private void triggerApiTranslation() {
        if (translating) {
            return;
        }
        this.translating = true;
        updateButtonStates();
        setStatus(Component.translatable("screen.editlocale.status.translating").getString(), 0xFFD966);

        TranslationService.INSTANCE.translate(translationKey, baseEnglish)
                .whenComplete((translated, throwable) -> {
                    if (this.minecraft == null) {
                        return;
                    }
                    this.minecraft.execute(() -> {
                        if (this.closed) {
                            return;
                        }
                        this.translating = false;
                        updateButtonStates();

                        if (throwable != null) {
                            Throwable cause = throwable instanceof CompletionException && throwable.getCause() != null
                                    ? throwable.getCause()
                                    : throwable;
                            EditLocale.LOGGER.warn("Translation failed for '{}': {}", translationKey, cause.getMessage());
                            setStatus(
                                    Component.translatable("screen.editlocale.status.api_error", cause.getMessage()).getString(),
                                    0xFF6666
                            );
                        } else {
                            this.draftValue = translated;
                            if (this.translationInput != null) {
                                this.translationInput.setValue(translated);
                                this.translationInput.moveCursorToEnd(false);
                            }
                            setStatus(Component.translatable("screen.editlocale.status.api_done").getString(), 0x93C47D);
                        }
                    });
                });
    }

    private void openConfigScreen() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(new EditLocaleConfigScreen(this));
        }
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
        this.closed = true;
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
        int maxTextWidth = PANEL_WIDTH - 60;

        guiGraphics.renderItem(targetStack, contentX, panelTop + 10);
        guiGraphics.drawString(this.font, this.title, contentX + 24, panelTop + 10, 0xFFFFFF, false);
        guiGraphics.drawString(
                this.font,
                truncate(translationKey, maxTextWidth),
                contentX + 24, panelTop + 21,
                0xA0A0B0, false
        );

        guiGraphics.fill(panelLeft + 10, panelTop + 36, panelLeft + PANEL_WIDTH - 10, panelTop + 37, 0xFF3A3A4A);

        guiGraphics.drawString(
                this.font,
                Component.translatable("screen.editlocale.edit.base_english", truncate(baseEnglish, PANEL_WIDTH - 110)),
                contentX, panelTop + 46,
                0xD0E0FF, false
        );

        String currentDisplay = currentTranslation != null
                ? currentTranslation
                : Component.translatable("screen.editlocale.edit.unregistered_label").getString();
        int currentColor = currentTranslation != null ? 0xC8F7C5 : 0xFFAA88;
        guiGraphics.drawString(
                this.font,
                Component.translatable("screen.editlocale.edit.current_translation", truncate(currentDisplay, PANEL_WIDTH - 110)),
                contentX, panelTop + 62,
                currentColor, false
        );

        guiGraphics.drawString(
                this.font,
                Component.translatable("screen.editlocale.edit.input_label"),
                contentX, panelTop + 84,
                0xCCCCCC, false
        );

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