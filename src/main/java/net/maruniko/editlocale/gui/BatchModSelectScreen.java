package net.maruniko.editlocale.gui;

import net.maruniko.editlocale.api.BatchRateLimiter;
import net.maruniko.editlocale.api.BatchTranslationManager;
import net.maruniko.editlocale.config.EditLocaleConfig;
import net.maruniko.editlocale.core.LanguageSnapshotManager;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 一括翻訳の対象MODをチェックボックスで選択する画面。
 * 全キーがすでに翻訳済みのMODは一覧に表示しない。
 */
public class BatchModSelectScreen extends Screen {
    private static final int PANEL_WIDTH = 360;
    private static final int PANEL_HEIGHT = 250;
    private static final int ROW_HEIGHT = 20;
    private static final int SCROLLBAR_W = 6;

    private record ModCandidate(String namespace, String displayName, int untranslatedCount, int estimatedBatches) {
    }

    private final Screen parentScreen;
    private final List<ModCandidate> candidates = new ArrayList<>();
    private final Set<String> selectedNamespaces = new LinkedHashSet<>();

    private int panelLeft;
    private int panelTop;
    private int listTop;
    private int listBottom;
    private int scrollOffset = 0;
    private boolean draggingScrollbar = false;
    private double dragStartMouseY;
    private int dragStartScroll;

    private Button startButton;

    public BatchModSelectScreen(Screen parentScreen) {
        super(Component.translatable("screen.editlocale.batch.select_title"));
        this.parentScreen = parentScreen;
        loadCandidates();
    }

    private void loadCandidates() {
        this.candidates.clear();
        this.selectedNamespaces.clear();

        int maxItems = EditLocaleConfig.BATCH_MAX_ITEMS.get();
        int tpm = EditLocaleConfig.BATCH_TPM.get();

        for (String ns : LanguageSnapshotManager.INSTANCE.getModNamespaces()) {
            Map<String, String> untranslated = BatchTranslationManager.collectUntranslatedForNamespace(ns);
            if (untranslated.isEmpty()) {
                // 全キー翻訳済みのMODは表示しない
                continue;
            }
            String displayName = LanguageSnapshotManager.INSTANCE.getModDisplayName(ns);
            int batches = BatchRateLimiter.splitIntoBatches(untranslated, maxItems, tpm).size();
            this.candidates.add(new ModCandidate(ns, displayName, untranslated.size(), batches));
        }
    }

    @Override
    protected void init() {
        this.panelLeft = (this.width - PANEL_WIDTH) / 2;
        this.panelTop = (this.height - PANEL_HEIGHT) / 2;
        this.listTop = this.panelTop + 54;
        this.listBottom = this.panelTop + PANEL_HEIGHT - 54;

        int contentX = this.panelLeft + 12;
        int topBtnY = this.panelTop + 28;

        this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlocale.batch.select_all"),
                btn -> {
                    for (ModCandidate c : this.candidates) {
                        this.selectedNamespaces.add(c.namespace());
                    }
                    updateStartButton();
                }
        ).bounds(contentX, topBtnY, 76, 18).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlocale.batch.deselect_all"),
                btn -> {
                    this.selectedNamespaces.clear();
                    updateStartButton();
                }
        ).bounds(contentX + 82, topBtnY, 76, 18).build());

        int bottomY = this.panelTop + PANEL_HEIGHT - 28;
        int gap = 6;
        int btnW = (PANEL_WIDTH - 24 - gap) / 2;

        this.startButton = this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlocale.batch.start"),
                btn -> {
                    if (!this.selectedNamespaces.isEmpty()) {
                        BatchTranslationManager.INSTANCE.startBatch(new ArrayList<>(this.selectedNamespaces));
                        onClose();
                    }
                }
        ).bounds(contentX, bottomY, btnW, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.cancel"),
                btn -> onClose()
        ).bounds(contentX + btnW + gap, bottomY, btnW, 20).build());

        updateStartButton();
    }

    private void updateStartButton() {
        if (this.startButton != null) {
            this.startButton.active = !this.selectedNamespaces.isEmpty() && !BatchTranslationManager.INSTANCE.isRunning();
        }
    }

    private int getTotalContentHeight() {
        return this.candidates.size() * ROW_HEIGHT;
    }

    private int getViewportHeight() {
        return Math.max(20, this.listBottom - this.listTop);
    }

    private boolean isScrollable() {
        return getTotalContentHeight() > getViewportHeight();
    }

    private int getMaxScroll() {
        return Math.max(0, getTotalContentHeight() - getViewportHeight());
    }

    private int getScrollbarX0() {
        return this.panelLeft + PANEL_WIDTH - 12 - SCROLLBAR_W;
    }

    private int getScrollbarThumbH() {
        int viewH = getViewportHeight();
        return Math.max(16, viewH * viewH / Math.max(1, getTotalContentHeight()));
    }

    private int getScrollbarThumbY() {
        int viewH = getViewportHeight();
        int thumbH = getScrollbarThumbH();
        int maxScroll = getMaxScroll();
        return this.listTop + (maxScroll > 0 ? (viewH - thumbH) * this.scrollOffset / maxScroll : 0);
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
        guiGraphics.fill(panelLeft, panelTop, panelLeft + PANEL_WIDTH, panelTop + PANEL_HEIGHT, 0xEC161822);
        guiGraphics.renderOutline(panelLeft, panelTop, PANEL_WIDTH, PANEL_HEIGHT, 0xFF5A6078);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);

        int contentX = this.panelLeft + 12;
        int contentRight = this.panelLeft + PANEL_WIDTH - 12;

        guiGraphics.drawString(this.font, this.title, contentX, this.panelTop + 10, 0xFFFFFF, false);

        // リスト枠
        guiGraphics.fill(contentX, this.listTop, contentRight, this.listBottom, 0xAA0E1018);
        guiGraphics.renderOutline(contentX, this.listTop, contentRight - contentX, this.listBottom - this.listTop, 0xFF3E4458);

        if (this.candidates.isEmpty()) {
            guiGraphics.drawCenteredString(
                    this.font,
                    Component.translatable("screen.editlocale.batch.all_translated"),
                    this.panelLeft + PANEL_WIDTH / 2,
                    (this.listTop + this.listBottom) / 2 - 4,
                    0x56D39A
            );
        } else {
            boolean scrollable = isScrollable();
            int rowRight = scrollable ? getScrollbarX0() - 2 : contentRight - 1;

            guiGraphics.enableScissor(contentX + 1, this.listTop + 1, contentRight - 1, this.listBottom - 1);
            for (int i = 0; i < this.candidates.size(); i++) {
                ModCandidate c = this.candidates.get(i);
                int rowTop = this.listTop + 1 + i * ROW_HEIGHT - this.scrollOffset;
                int rowBottom = rowTop + ROW_HEIGHT;
                if (rowBottom < this.listTop || rowTop > this.listBottom) {
                    continue;
                }

                boolean selected = this.selectedNamespaces.contains(c.namespace());
                boolean hovered = mouseX >= contentX + 1 && mouseX <= rowRight
                        && mouseY >= Math.max(this.listTop + 1, rowTop)
                        && mouseY < Math.min(this.listBottom - 1, rowBottom);

                if (selected) {
                    guiGraphics.fill(contentX + 1, rowTop, rowRight, rowBottom - 1, 0x503B6EA5);
                } else if (hovered) {
                    guiGraphics.fill(contentX + 1, rowTop, rowRight, rowBottom - 1, 0x28FFFFFF);
                }

                // チェックボックス
                int cbX = contentX + 6;
                int cbY = rowTop + 4;
                guiGraphics.fill(cbX, cbY, cbX + 11, cbY + 11, selected ? 0xFF3B82F6 : 0xFF222634);
                guiGraphics.renderOutline(cbX, cbY, 11, 11, selected ? 0xFF93C5FD : 0xFF64748B);
                if (selected) {
                    guiGraphics.drawString(this.font, "✓", cbX + 2, cbY + 2, 0xFFFFFF, false);
                }

                String countLabel = c.untranslatedCount() + "件";
                int countW = this.font.width(countLabel);
                int nameMaxW = Math.max(40, (rowRight - countW - 8) - (cbX + 16));
                guiGraphics.drawString(
                        this.font,
                        truncate(c.displayName(), nameMaxW),
                        cbX + 16,
                        rowTop + 6,
                        0xE8ECF4,
                        false
                );
                guiGraphics.drawString(
                        this.font,
                        countLabel,
                        rowRight - countW - 4,
                        rowTop + 6,
                        0xFFA94D,
                        false
                );
            }
            guiGraphics.disableScissor();

            if (scrollable) {
                int sx0 = getScrollbarX0();
                guiGraphics.fill(sx0, this.listTop + 1, sx0 + SCROLLBAR_W, this.listBottom - 1, 0x452A3048);
                int thumbY = getScrollbarThumbY();
                int thumbH = getScrollbarThumbH();
                guiGraphics.fill(sx0 + 1, thumbY, sx0 + SCROLLBAR_W - 1, thumbY + thumbH,
                        this.draggingScrollbar ? 0xFFA5D8FF : 0xCC7CC4FF);
            }
        }

        // 選択中サマリ
        int selItems = 0;
        int selBatches = 0;
        for (ModCandidate c : this.candidates) {
            if (this.selectedNamespaces.contains(c.namespace())) {
                selItems += c.untranslatedCount();
                selBatches += c.estimatedBatches();
            }
        }
        String summary = Component.translatable(
                "screen.editlocale.batch.summary",
                this.selectedNamespaces.size(),
                selItems,
                selBatches
        ).getString();
        guiGraphics.drawString(this.font, summary, contentX, this.listBottom + 8, 0xA8C7FA, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false;
        }

        if (isScrollable()) {
            int sx0 = getScrollbarX0();
            if (mouseX >= sx0 - 1 && mouseX <= sx0 + SCROLLBAR_W + 1
                    && mouseY >= this.listTop && mouseY <= this.listBottom) {
                int thumbY = getScrollbarThumbY();
                int thumbH = getScrollbarThumbH();
                if (mouseY < thumbY || mouseY > thumbY + thumbH) {
                    int usable = Math.max(1, getViewportHeight() - thumbH);
                    double ratio = Math.max(0.0, Math.min(1.0, (mouseY - this.listTop - thumbH / 2.0) / usable));
                    this.scrollOffset = (int) Math.round(ratio * getMaxScroll());
                }
                this.draggingScrollbar = true;
                this.dragStartMouseY = mouseY;
                this.dragStartScroll = this.scrollOffset;
                return true;
            }
        }

        int contentX = this.panelLeft + 12;
        int rowRight = isScrollable() ? getScrollbarX0() - 2 : this.panelLeft + PANEL_WIDTH - 13;
        if (mouseX >= contentX + 1 && mouseX <= rowRight && mouseY >= this.listTop + 1 && mouseY < this.listBottom - 1) {
            int idx = (int) ((mouseY - (this.listTop + 1) + this.scrollOffset) / ROW_HEIGHT);
            if (idx >= 0 && idx < this.candidates.size()) {
                String ns = this.candidates.get(idx).namespace();
                if (!this.selectedNamespaces.remove(ns)) {
                    this.selectedNamespaces.add(ns);
                }
                updateStartButton();
                return true;
            }
        }

        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.draggingScrollbar && isScrollable()) {
            int usable = Math.max(1, getViewportHeight() - getScrollbarThumbH());
            int delta = (int) Math.round((mouseY - this.dragStartMouseY) * getMaxScroll() / usable);
            this.scrollOffset = Math.max(0, Math.min(this.dragStartScroll + delta, getMaxScroll()));
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (this.draggingScrollbar) {
            this.draggingScrollbar = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (isScrollable() && mouseX >= this.panelLeft && mouseX <= this.panelLeft + PANEL_WIDTH
                && mouseY >= this.listTop && mouseY <= this.listBottom) {
            int step = 20;
            this.scrollOffset = Math.max(0, Math.min(this.scrollOffset + (scrollY > 0 ? -step : step), getMaxScroll()));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private String truncate(String text, int maxWidth) {
        if (this.font.width(text) <= maxWidth) {
            return text;
        }
        return this.font.plainSubstrByWidth(text, Math.max(0, maxWidth - this.font.width("..."))) + "...";
    }
}
