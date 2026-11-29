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
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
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
 */
public final class InlineTranslationOverlay {
    public static final InlineTranslationOverlay INSTANCE = new InlineTranslationOverlay();

    private static final int OVERLAY_WIDTH = 212;
    private static final int PADDING = 6;
    private static final int Z_OFFSET = 500;
    private static final int HEIGHT_COMPACT = 87;
    private static final int HEIGHT_WITH_STATUS = 101;

    private boolean active = false;
    private Screen hostScreen;
    private ItemStack targetStack = ItemStack.EMPTY;
    private String translationKey = "";
    private String baseEnglish = "";
    @Nullable
    private String currentTranslation;
    private long openedAtMillis = 0L;

    private int anchorX;
    private int anchorY;
    private int panelX;
    private int panelY;
    private int panelHeight = HEIGHT_COMPACT;

    private EditBox translationInput;
    private Button saveButton;
    private Button translateButton;
    private Button resetButton;
    private Button closeButton;
    private Button settingsButton;
    private final List<Button> buttons = new ArrayList<>();

    private boolean ignoreInitialChar = true;
    private boolean translating = false;
    private String statusMessage = "";
    private int statusColor = 0xAAAAAA;

    private InlineTranslationOverlay() {
    }

    public boolean isActive() {
        return active;
    }

    public void open(Screen screen, ItemStack stack, int anchorX, int anchorY) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;

        this.hostScreen = screen;
        this.targetStack = stack.copy();
        this.translationKey = this.targetStack.getDescriptionId();
        this.baseEnglish = TranslationStatusResolver.getBaseEnglish(translationKey);
        boolean registered = TranslationStatusResolver.isRegistered(translationKey);
        this.currentTranslation = TranslationStatusResolver.getCurrentTranslation(translationKey);
        this.openedAtMillis = Util.getMillis();
        this.ignoreInitialChar = true;
        this.translating = false;
        this.anchorX = anchorX;
        this.anchorY = anchorY;
        this.statusMessage = "";
        this.translationInput = null;

        buildWidgets(screen, font, !registered);
        this.active = true;

        // 未登録キーの場合はオーバーレイを開いた直後に自動でAPI翻訳を開始する
        if (!registered) {
            triggerApiTranslation();
        }
    }

    public void close() {
        this.active = false;
        this.translating = false;
        this.hostScreen = null;
        this.targetStack = ItemStack.EMPTY;
        this.translationInput = null;
        this.buttons.clear();
        this.statusMessage = "";
    }

    private void buildWidgets(Screen screen, Font font, boolean reserveStatusSpace) {
        boolean hasStatus = reserveStatusSpace || translating || !statusMessage.isEmpty();
        this.panelHeight = hasStatus ? HEIGHT_WITH_STATUS : HEIGHT_COMPACT;

        int screenW = screen.width;
        int screenH = screen.height;

        int x = this.anchorX + 12;
        if (x + OVERLAY_WIDTH > screenW - 6) {
            x = this.anchorX - OVERLAY_WIDTH - 12;
        }
        this.panelX = Math.max(6, Math.min(x, screenW - OVERLAY_WIDTH - 6));

        int y = this.anchorY - 12;
        if (y + this.panelHeight > screenH - 6) {
            y = screenH - this.panelHeight - 6;
        }
        this.panelY = Math.max(6, y);

        this.buttons.clear();

        // 右上の設定ボタン (⚙)
        this.settingsButton = Button.builder(Component.literal("⚙"), btn -> openConfigScreen())
                .bounds(panelX + OVERLAY_WIDTH - PADDING - 16, panelY + PADDING, 16, 16)
                .tooltip(Tooltip.create(Component.translatable("screen.editlocale.edit.open_settings")))
                .build();
        this.buttons.add(this.settingsButton);

        int innerW = OVERLAY_WIDTH - PADDING * 2; // 200px

        // 原文キーの直下にテキストボックスを横幅いっぱいで配置
        String initialText = this.translationInput != null
                ? this.translationInput.getValue()
                : (this.currentTranslation != null ? this.currentTranslation : "");

        this.translationInput = new EditBox(
                font,
                panelX + PADDING,
                panelY + 39,
                innerW,
                18,
                Component.translatable("screen.editlocale.edit.input")
        );
        this.translationInput.setMaxLength(256);
        this.translationInput.setValue(initialText);
        this.translationInput.setFocused(true);
        this.translationInput.moveCursorToEnd(false);

        // テキストボックスの下に4ボタンを横並び配置（保存 / 翻訳 / リセット / 閉じる）
        int btnY = panelY + 63;
        int gap = 4;
        int btnW = (innerW - gap * 3) / 4; // 47px x 4 + 4px x 3 = 200px

        int btnX = panelX + PADDING;
        this.saveButton = Button.builder(
                Component.translatable("screen.editlocale.edit.save"),
                btn -> saveAndClose()
        ).bounds(btnX, btnY, btnW, 18).build();
        this.buttons.add(this.saveButton);

        btnX += btnW + gap;
        this.translateButton = Button.builder(
                Component.translatable("screen.editlocale.edit.translate_api"),
                btn -> triggerApiTranslation()
        ).bounds(btnX, btnY, btnW, 18).build();
        this.buttons.add(this.translateButton);

        btnX += btnW + gap;
        this.resetButton = Button.builder(
                Component.translatable("screen.editlocale.edit.reset"),
                btn -> resetAndClose()
        ).bounds(btnX, btnY, btnW, 18).build();
        this.buttons.add(this.resetButton);

        btnX += btnW + gap;
        this.closeButton = Button.builder(
                Component.translatable("screen.editlocale.edit.close"),
                btn -> close()
        ).bounds(btnX, btnY, btnW, 18).build();
        this.buttons.add(this.closeButton);

        updateButtonStates();
    }

    private void updateButtonStates() {
        if (this.saveButton != null) {
            this.saveButton.active = !translating;
        }
        if (this.translateButton != null) {
            this.translateButton.active = !translating;
        }
        if (this.resetButton != null) {
            this.resetButton.active = !translating && TranslationOverlayStore.INSTANCE.has(translationKey);
        }
        if (this.closeButton != null) {
            this.closeButton.active = true;
        }
    }

    private void saveAndClose() {
        if (translating || this.translationInput == null) {
            return;
        }
        String value = this.translationInput.getValue().trim();
        if (value.isEmpty()) {
            setStatus(Component.translatable("screen.editlocale.status.empty_error").getString(), 0xFF6666);
            relayoutForStatus();
            return;
        }
        TranslationOverlayStore.INSTANCE.put(translationKey, value);
        close();
    }

    private void resetAndClose() {
        if (translating) {
            return;
        }
        TranslationOverlayStore.INSTANCE.remove(translationKey);
        close();
    }

    private void triggerApiTranslation() {
        if (translating) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        this.translating = true;
        updateButtonStates();
        setStatus(Component.translatable("screen.editlocale.status.translating").getString(), 0xFFD966);
        relayoutForStatus();

        String keySnapshot = this.translationKey;
        TranslationService.INSTANCE.translate(keySnapshot, this.baseEnglish)
                .whenComplete((translated, throwable) -> mc.execute(() -> {
                    if (!this.active || !keySnapshot.equals(this.translationKey)) {
                        return;
                    }
                    this.translating = false;
                    updateButtonStates();

                    if (throwable != null) {
                        Throwable cause = throwable instanceof CompletionException && throwable.getCause() != null
                                ? throwable.getCause()
                                : throwable;
                        String msg = cause.getMessage() != null && !cause.getMessage().isBlank()
                                ? cause.getMessage()
                                : cause.getClass().getSimpleName();
                        EditLocale.LOGGER.warn("Inline translation failed for '{}': {}", keySnapshot, msg);
                        setStatus(Component.translatable("screen.editlocale.status.api_error", msg).getString(), 0xFF6666);
                        relayoutForStatus();
                    } else {
                        String trimmed = translated != null ? translated.trim() : "";
                        if (trimmed.isEmpty()) {
                            setStatus(Component.translatable("screen.editlocale.status.api_error", "Empty response").getString(), 0xFF6666);
                            relayoutForStatus();
                            return;
                        }
                        if (this.translationInput != null) {
                            this.translationInput.setValue(trimmed);
                            this.translationInput.moveCursorToEnd(false);
                        }
                        setStatus(Component.translatable("screen.editlocale.status.api_done").getString(), 0x93C47D);
                        relayoutForStatus();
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

    private void relayoutForStatus() {
        if (this.hostScreen != null) {
            boolean hasStatus = translating || !statusMessage.isEmpty();
            this.panelHeight = hasStatus ? HEIGHT_WITH_STATUS : HEIGHT_COMPACT;
            if (this.panelY + this.panelHeight > this.hostScreen.height - 6) {
                buildWidgets(this.hostScreen, Minecraft.getInstance().font, hasStatus);
            }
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

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(0.0F, 0.0F, Z_OFFSET);

        // Minecraft ツールチップ風のダーク背景 + 紫枠グラデーション
        int x0 = panelX;
        int y0 = panelY;
        int x1 = panelX + OVERLAY_WIDTH;
        int y1 = panelY + panelHeight;

        guiGraphics.fill(x0 - 1, y0, x1 + 1, y1, 0xF0100010);
        guiGraphics.fill(x0, y0 - 1, x1, y1 + 1, 0xF0100010);
        guiGraphics.fillGradient(x0, y0, x1, y0 + 1, 0xFF5000FF, 0xFF5000FF);
        guiGraphics.fillGradient(x0, y1 - 1, x1, y1, 0xFF28007F, 0xFF28007F);
        guiGraphics.fillGradient(x0, y0, x0 + 1, y1, 0xFF5000FF, 0xFF28007F);
        guiGraphics.fillGradient(x1 - 1, y0, x1, y1, 0xFF5000FF, 0xFF28007F);

        int contentX = x0 + PADDING;
        int innerW = OVERLAY_WIDTH - PADDING * 2;
        int headerTextMaxW = innerW - 20 - 20;

        // 1行目: アイテムアイコン + 現在の表示名
        guiGraphics.renderItem(targetStack, contentX, y0 + PADDING);
        String titleDisplay = currentTranslation != null
                ? currentTranslation
                : Component.translatable("screen.editlocale.edit.unregistered_label").getString();
        guiGraphics.drawString(
                font,
                truncate(font, titleDisplay, headerTextMaxW),
                contentX + 20,
                y0 + PADDING + 1,
                currentTranslation != null ? 0xFFFFFF : 0xFFAA88,
                false
        );

        // 2行目: 原文 (en_us)
        guiGraphics.drawString(
                font,
                truncate(font, "en_us: " + baseEnglish, headerTextMaxW),
                contentX + 20,
                y0 + PADDING + 11,
                0xA8C7FA,
                false
        );

        // 3行目: 原文キー
        guiGraphics.drawString(
                font,
                truncate(font, translationKey, innerW),
                contentX,
                y0 + 28,
                0x8E92A4,
                false
        );

        // 4行目: テキストボックス
        if (this.translationInput != null) {
            this.translationInput.render(guiGraphics, mouseX, mouseY, partialTick);
        }

        // 翻訳中インジケータ（テキストボックス直下の往復ローディングバー）
        if (this.translating) {
            int barX = contentX;
            int barY = y0 + 59;
            int barW = innerW;
            guiGraphics.fill(barX, barY, barX + barW, barY + 2, 0xFF2A2640);

            int segW = 48;
            long periodMs = 1200L;
            double phase = (Util.getMillis() % periodMs) / (double) periodMs;
            double pos = phase < 0.5 ? (phase * 2.0) : ((1.0 - phase) * 2.0);
            int segX = barX + (int) Math.round(pos * (barW - segW));
            guiGraphics.fill(segX, barY, segX + segW, barY + 2, 0xFF56D39A);
        }

        // 5行目: 操作ボタン群（保存 / 翻訳 / リセット / 閉じる）+ 右上 ⚙
        for (Button button : this.buttons) {
            button.render(guiGraphics, mouseX, mouseY, partialTick);
        }

        // 6行目: ステータス表示（翻訳中はアニメーション付きドットインジケータ）
        if (this.translating) {
            int dots = (int) ((Util.getMillis() / 350L) % 4);
            String baseText = statusMessage.endsWith("...")
                    ? statusMessage.substring(0, statusMessage.length() - 3)
                    : statusMessage;
            String animated = baseText + ".".repeat(dots);
            guiGraphics.drawString(
                    font,
                    truncate(font, animated, innerW),
                    contentX,
                    y0 + 86,
                    0xFFD966,
                    false
            );
        } else if (!statusMessage.isEmpty()) {
            guiGraphics.drawString(
                    font,
                    truncate(font, statusMessage, innerW),
                    contentX,
                    y0 + 86,
                    statusColor,
                    false
            );
        }

        guiGraphics.pose().popPose();
    }

    private void handleKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (!active || event.getScreen() != hostScreen) {
            return;
        }

        int keyCode = event.getKeyCode();
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            saveAndClose();
            event.setCanceled(true);
            return;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            close();
            event.setCanceled(true);
            return;
        }

        if (this.translationInput != null) {
            this.translationInput.keyPressed(keyCode, event.getScanCode(), event.getModifiers());
        }
        // インベントリを閉じる 'E' 等のホットキーへ伝播しないよう常にキャンセル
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
        if (this.translationInput != null) {
            this.translationInput.charTyped(event.getCodePoint(), event.getModifiers());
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

        boolean inside = mouseX >= panelX && mouseX <= panelX + OVERLAY_WIDTH
                && mouseY >= panelY && mouseY <= panelY + panelHeight;

        if (!inside) {
            close();
            event.setCanceled(true);
            return;
        }

        if (this.translationInput != null && this.translationInput.mouseClicked(mouseX, mouseY, button)) {
            this.translationInput.setFocused(true);
            event.setCanceled(true);
            return;
        }

        for (Button btn : this.buttons) {
            if (btn.mouseClicked(mouseX, mouseY, button)) {
                event.setCanceled(true);
                return;
            }
        }

        event.setCanceled(true);
    }

    private String truncate(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) {
            return text;
        }
        return font.plainSubstrByWidth(text, Math.max(0, maxWidth - font.width("..."))) + "...";
    }
}
