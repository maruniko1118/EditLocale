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
 * ドラッグによる移動・外周エッジのドラッグによるリサイズ・ツールチップ内複数キーの選択に対応。
 */
public final class InlineTranslationOverlay {
    public static final InlineTranslationOverlay INSTANCE = new InlineTranslationOverlay();

    private static final int DEFAULT_WIDTH = 212;
    private static final int MIN_WIDTH = 176;
    private static final int MAX_WIDTH = 460;
    private static final int MAX_HEIGHT = 220;
    private static final int PADDING = 6;
    private static final int Z_OFFSET = 500;
    private static final int EDGE_MARGIN = 4;
    private static final int BASE_HEIGHT_NO_STATUS = 87;
    private static final int STATUS_LINE_HEIGHT = 10;

    private static final int EDGE_LEFT = 1;
    private static final int EDGE_RIGHT = 2;
    private static final int EDGE_TOP = 4;
    private static final int EDGE_BOTTOM = 8;

    private boolean active = false;
    private Screen hostScreen;
    private ItemStack targetStack = ItemStack.EMPTY;
    private List<String> availableKeys = List.of();
    private int selectedKeyIndex = 0;

    private String translationKey = "";
    private String baseEnglish = "";
    @Nullable
    private String currentTranslation;
    private long openedAtMillis = 0L;

    private int panelX;
    private int panelY;
    private int panelWidth = DEFAULT_WIDTH;
    private int panelHeight = BASE_HEIGHT_NO_STATUS;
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

    private EditBox translationInput;
    private Button saveButton;
    private Button translateButton;
    private Button resetButton;
    private Button closeButton;
    private Button settingsButton;
    private Button prevKeyButton;
    private Button nextKeyButton;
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
        this.availableKeys = List.copyOf(translationKeys);
        this.selectedKeyIndex = 0;

        this.openedAtMillis = Util.getMillis();
        this.ignoreInitialChar = true;
        this.translating = false;
        this.draggingMove = false;
        this.resizeEdges = 0;
        this.statusMessage = "";
        this.translationInput = null;

        loadCurrentKeyMetadata();
        boolean registered = TranslationStatusResolver.isRegistered(this.translationKey);

        int maxAllowedW = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, screen.width - 12));
        this.panelWidth = Math.max(MIN_WIDTH, Math.min(this.panelWidth, maxAllowedW));

        int initialMinH = registered ? BASE_HEIGHT_NO_STATUS : computeMinHeight(1);
        int maxAllowedH = Math.max(initialMinH, Math.min(MAX_HEIGHT, screen.height - 12));
        this.panelHeight = Math.max(initialMinH, Math.min(Math.max(initialMinH, this.customHeight), maxAllowedH));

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

        createWidgets(font);
        this.active = true;

        // 初回オープン時に先頭キーが未登録の場合は自動でAPI翻訳を開始する
        if (!registered) {
            triggerApiTranslation();
        }
    }

    public void close() {
        this.active = false;
        this.translating = false;
        this.draggingMove = false;
        this.resizeEdges = 0;
        this.hostScreen = null;
        this.targetStack = ItemStack.EMPTY;
        this.availableKeys = List.of();
        this.selectedKeyIndex = 0;
        this.translationInput = null;
        this.buttons.clear();
        this.statusMessage = "";
    }

    private void loadCurrentKeyMetadata() {
        this.translationKey = this.availableKeys.get(this.selectedKeyIndex);
        this.baseEnglish = TranslationStatusResolver.getBaseEnglish(this.translationKey);
        this.currentTranslation = TranslationStatusResolver.getCurrentTranslation(this.translationKey);
    }

    private boolean hasMultipleKeys() {
        return this.availableKeys.size() > 1;
    }

    private void switchKey(int delta) {
        if (!hasMultipleKeys()) {
            return;
        }
        int size = this.availableKeys.size();
        this.selectedKeyIndex = (this.selectedKeyIndex + delta % size + size) % size;
        this.translating = false;
        this.statusMessage = "";
        loadCurrentKeyMetadata();

        if (this.translationInput != null) {
            this.translationInput.setValue(this.currentTranslation != null ? this.currentTranslation : "");
            this.translationInput.moveCursorToEnd(false);
        }
        updateButtonStates();
        adjustHeightForStatus();
    }

    private void createWidgets(Font font) {
        this.buttons.clear();

        this.settingsButton = Button.builder(Component.literal("⚙"), btn -> openConfigScreen())
                .bounds(0, 0, 16, 16)
                .tooltip(Tooltip.create(Component.translatable("screen.editlocale.edit.open_settings")))
                .build();
        this.buttons.add(this.settingsButton);

        if (hasMultipleKeys()) {
            this.prevKeyButton = Button.builder(Component.literal("<"), btn -> switchKey(-1))
                    .bounds(0, 0, 14, 12)
                    .build();
            this.nextKeyButton = Button.builder(Component.literal(">"), btn -> switchKey(1))
                    .bounds(0, 0, 14, 12)
                    .build();
            this.buttons.add(this.prevKeyButton);
            this.buttons.add(this.nextKeyButton);
        } else {
            this.prevKeyButton = null;
            this.nextKeyButton = null;
        }

        String initialText = this.currentTranslation != null ? this.currentTranslation : "";
        this.translationInput = new EditBox(
                font, 0, 0, 100, 18,
                Component.translatable("screen.editlocale.edit.input")
        );
        this.translationInput.setMaxLength(256);
        this.translationInput.setValue(initialText);
        this.translationInput.setFocused(true);
        this.translationInput.moveCursorToEnd(false);

        this.saveButton = Button.builder(
                Component.translatable("screen.editlocale.edit.save"),
                btn -> saveAndClose()
        ).bounds(0, 0, 40, 18).build();
        this.buttons.add(this.saveButton);

        this.translateButton = Button.builder(
                Component.translatable("screen.editlocale.edit.translate_api"),
                btn -> triggerApiTranslation()
        ).bounds(0, 0, 40, 18).build();
        this.buttons.add(this.translateButton);

        this.resetButton = Button.builder(
                Component.translatable("screen.editlocale.edit.reset"),
                btn -> resetAndClose()
        ).bounds(0, 0, 40, 18).build();
        this.buttons.add(this.resetButton);

        this.closeButton = Button.builder(
                Component.translatable("screen.editlocale.edit.close"),
                btn -> close()
        ).bounds(0, 0, 40, 18).build();
        this.buttons.add(this.closeButton);

        syncWidgetBounds();
        updateButtonStates();
    }

    private void syncWidgetBounds() {
        int innerW = this.panelWidth - PADDING * 2;

        if (this.settingsButton != null) {
            this.settingsButton.setPosition(this.panelX + this.panelWidth - PADDING - 16, this.panelY + PADDING);
        }

        if (hasMultipleKeys() && this.prevKeyButton != null && this.nextKeyButton != null) {
            Font font = Minecraft.getInstance().font;
            String counter = (this.selectedKeyIndex + 1) + "/" + this.availableKeys.size();
            int counterW = Math.max(18, font.width(counter) + 4);
            int rightEdge = this.panelX + this.panelWidth - PADDING;
            int keyRowY = this.panelY + 25;

            this.nextKeyButton.setPosition(rightEdge - 14, keyRowY);
            this.prevKeyButton.setPosition(rightEdge - 14 - counterW - 14, keyRowY);
        }

        if (this.translationInput != null) {
            this.translationInput.setPosition(this.panelX + PADDING, this.panelY + 39);
            this.translationInput.setWidth(innerW);
        }

        int btnY = this.panelY + 63;
        int gap = 4;
        int totalGap = gap * 3;
        int baseBtnW = (innerW - totalGap) / 4;
        int remainder = (innerW - totalGap) % 4;

        Button[] rowButtons = {this.saveButton, this.translateButton, this.resetButton, this.closeButton};
        int curX = this.panelX + PADDING;
        for (int i = 0; i < rowButtons.length; i++) {
            Button btn = rowButtons[i];
            int w = baseBtnW + (i < remainder ? 1 : 0);
            if (btn != null) {
                btn.setPosition(curX, btnY);
                btn.setWidth(w);
            }
            curX += w + gap;
        }
    }

    private int computeStatusLineCount() {
        if (this.translating) {
            return 1;
        }
        if (this.statusMessage.isEmpty()) {
            return 0;
        }
        return this.statusMessage.split("\n", -1).length;
    }

    private int computeMinHeight(int statusLines) {
        if (statusLines <= 0) {
            return BASE_HEIGHT_NO_STATUS;
        }
        return 86 + statusLines * STATUS_LINE_HEIGHT + PADDING;
    }

    private void adjustHeightForStatus() {
        if (this.hostScreen == null) {
            return;
        }
        int minH = computeMinHeight(computeStatusLineCount());
        int maxH = Math.max(minH, Math.min(MAX_HEIGHT, this.hostScreen.height - 12));
        this.panelHeight = Math.max(minH, Math.min(Math.max(minH, this.customHeight), maxH));
        if (this.panelY + this.panelHeight > this.hostScreen.height - 6) {
            this.panelY = Math.max(6, this.hostScreen.height - this.panelHeight - 6);
            syncWidgetBounds();
        }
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
            adjustHeightForStatus();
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
        adjustHeightForStatus();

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
                        adjustHeightForStatus();
                    } else {
                        String trimmed = translated != null ? translated.trim() : "";
                        if (trimmed.isEmpty()) {
                            setStatus(Component.translatable("screen.editlocale.status.api_error", "Empty response").getString(), 0xFF6666);
                            adjustHeightForStatus();
                            return;
                        }
                        if (this.translationInput != null) {
                            this.translationInput.setValue(trimmed);
                            this.translationInput.moveCursorToEnd(false);
                        }
                        setStatus(Component.translatable("screen.editlocale.status.api_done").getString(), 0x93C47D);
                        adjustHeightForStatus();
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

        // Minecraft ツールチップ風のダーク背景 + 紫枠グラデーション（リサイズ対象エッジはハイライト）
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

        // 右下コーナーのリサイズグリップ
        int gripColor = hoverEdges != 0 ? 0xFF7CC4FF : 0x808E92A4;
        guiGraphics.fill(x1 - 5, y1 - 2, x1 - 2, y1 - 1, gripColor);
        guiGraphics.fill(x1 - 2, y1 - 5, x1 - 1, y1 - 2, gripColor);

        int contentX = x0 + PADDING;
        int innerW = panelWidth - PADDING * 2;
        boolean hasItemIcon = !targetStack.isEmpty();
        int textStartX = hasItemIcon ? contentX + 20 : contentX;
        int headerTextMaxW = Math.max(20, innerW - (hasItemIcon ? 20 : 0) - 20);

        // 1行目: アイテムアイコン（ある場合） + 現在の表示名
        if (hasItemIcon) {
            guiGraphics.renderItem(targetStack, contentX, y0 + PADDING);
        }
        String titleDisplay = currentTranslation != null
                ? currentTranslation
                : Component.translatable("screen.editlocale.edit.unregistered_label").getString();
        guiGraphics.drawString(
                font,
                truncate(font, titleDisplay, headerTextMaxW),
                textStartX,
                y0 + PADDING + 1,
                currentTranslation != null ? 0xFFFFFF : 0xFFAA88,
                false
        );

        // 2行目: 原文 (en_us)
        guiGraphics.drawString(
                font,
                truncate(font, "en_us: " + baseEnglish, headerTextMaxW),
                textStartX,
                y0 + PADDING + 11,
                0xA8C7FA,
                false
        );

        // 3行目: 原文キー（複数キー時は右側に < 1/N > セレクタを表示）
        int keyMaxW = innerW;
        if (hasMultipleKeys() && this.prevKeyButton != null && this.nextKeyButton != null) {
            String counter = (this.selectedKeyIndex + 1) + "/" + this.availableKeys.size();
            int counterW = Math.max(18, font.width(counter) + 4);
            int selectorTotalW = 14 + counterW + 14 + 4;
            keyMaxW = Math.max(30, innerW - selectorTotalW);

            int counterCenterX = this.prevKeyButton.getX() + 14 + counterW / 2;
            guiGraphics.drawString(
                    font,
                    counter,
                    counterCenterX - font.width(counter) / 2,
                    y0 + 27,
                    0xCBD5E1,
                    false
            );
        }
        guiGraphics.drawString(
                font,
                truncate(font, translationKey, keyMaxW),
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

            int segW = Math.min(48, Math.max(24, barW / 4));
            long periodMs = 1200L;
            double phase = (Util.getMillis() % periodMs) / (double) periodMs;
            double pos = phase < 0.5 ? (phase * 2.0) : ((1.0 - phase) * 2.0);
            int segX = barX + (int) Math.round(pos * (barW - segW));
            guiGraphics.fill(segX, barY, segX + segW, barY + 2, 0xFF56D39A);
        }

        // 5行目: 操作ボタン群（保存 / 翻訳 / リセット / 閉じる）+ 右上 ⚙ + 複数キー時の < >
        for (Button button : this.buttons) {
            button.render(guiGraphics, mouseX, mouseY, partialTick);
        }

        // 6行目以降: ステータス表示（\n 改行対応 + 翻訳中ドットアニメーション）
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
            String[] lines = statusMessage.split("\n", -1);
            int lineY = y0 + 86;
            for (String line : lines) {
                if (lineY + STATUS_LINE_HEIGHT > y1 - 2) {
                    break;
                }
                guiGraphics.drawString(
                        font,
                        truncate(font, line, innerW),
                        contentX,
                        lineY,
                        statusColor,
                        false
                );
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
        if (keyCode == GLFW.GLFW_KEY_TAB && hasMultipleKeys()) {
            boolean shift = (event.getModifiers() & GLFW.GLFW_MOD_SHIFT) != 0;
            switchKey(shift ? -1 : 1);
            event.setCanceled(true);
            return;
        }

        if (this.translationInput != null) {
            this.translationInput.keyPressed(keyCode, event.getScanCode(), event.getModifiers());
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
            syncWidgetBounds();
            event.setCanceled(true);
            return;
        }

        if (this.resizeEdges != 0) {
            int dx = (int) Math.round(mouseX - this.dragStartMouseX);
            int dy = (int) Math.round(mouseY - this.dragStartMouseY);

            int minH = computeMinHeight(computeStatusLineCount());
            int maxW = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, hostScreen.width - 12));
            int maxH = Math.max(minH, Math.min(MAX_HEIGHT, hostScreen.height - 12));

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

            this.panelX = newX;
            this.panelY = newY;
            this.panelWidth = newW;
            this.panelHeight = newH;
            syncWidgetBounds();
            event.setCanceled(true);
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
        if (inside && hasMultipleKeys()) {
            double deltaY = event.getScrollDeltaY();
            if (deltaY > 0) {
                switchKey(-1);
            } else if (deltaY < 0) {
                switchKey(1);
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
