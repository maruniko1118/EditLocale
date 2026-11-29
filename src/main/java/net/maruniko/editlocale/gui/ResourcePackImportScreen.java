package net.maruniko.editlocale.gui;

import net.maruniko.editlocale.core.TranslationOverlayStore;
import net.maruniko.editlocale.pack.ResourcePackImporter;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

public class ResourcePackImportScreen extends Screen {
    private static final int PANEL_WIDTH = 360;
    private static final int PANEL_HEIGHT = 224;
    private static final int ITEMS_PER_PAGE = 5;

    private final Screen parentScreen;
    private final Consumer<String> onImportedCallback;

    private List<Path> availablePacks = List.of();
    private int currentPage = 0;
    private boolean overwriteExisting = true;
    private String statusMessage = "";
    private int statusColor = 0xCCCCCC;

    private int panelLeft;
    private int panelTop;

    public ResourcePackImportScreen(Screen parentScreen, Consumer<String> onImportedCallback) {
        super(Component.translatable("screen.editlocale.import.title"));
        this.parentScreen = parentScreen;
        this.onImportedCallback = onImportedCallback;
    }

    @Override
    protected void init() {
        this.panelLeft = (this.width - PANEL_WIDTH) / 2;
        this.panelTop = (this.height - PANEL_HEIGHT) / 2;
        this.availablePacks = ResourcePackImporter.listAvailablePacks();

        int totalPages = Math.max(1, (availablePacks.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
        if (currentPage >= totalPages) {
            currentPage = totalPages - 1;
        }

        // 上部バー: 競合時モード切替 + フォルダを開く
        int topBtnY = panelTop + 36;
        Component modeLabel = overwriteExisting
                ? Component.translatable("screen.editlocale.import.mode_overwrite")
                : Component.translatable("screen.editlocale.import.mode_keep");

        this.addRenderableWidget(Button.builder(modeLabel, btn -> {
            this.overwriteExisting = !this.overwriteExisting;
            rebuildWidgets();
        }).bounds(panelLeft + 14, topBtnY, 210, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlocale.config.open_pack_folder"),
                btn -> Util.getPlatform().openPath(Minecraft.getInstance().getResourcePackDirectory())
        ).bounds(panelLeft + 230, topBtnY, 116, 20).build());

        // パック一覧ボタン
        int listStartY = panelTop + 64;
        int startIdx = currentPage * ITEMS_PER_PAGE;
        int endIdx = Math.min(availablePacks.size(), startIdx + ITEMS_PER_PAGE);

        for (int i = startIdx; i < endIdx; i++) {
            Path pack = availablePacks.get(i);
            int row = i - startIdx;
            String prefix = pack.toFile().isDirectory() ? "[DIR] " : "[ZIP] ";
            String label = truncate(prefix + pack.getFileName().toString(), PANEL_WIDTH - 40);

            this.addRenderableWidget(Button.builder(Component.literal(label), btn -> importSelectedPack(pack))
                    .bounds(panelLeft + 14, listStartY + row * 22, PANEL_WIDTH - 28, 20)
                    .build());
        }

        // 下部ナビゲーション: 前へ / 次へ / 更新 / 戻る
        int bottomY = panelTop + PANEL_HEIGHT - 28;
        Button prevBtn = this.addRenderableWidget(Button.builder(Component.literal("<"), btn -> {
            currentPage = Math.max(0, currentPage - 1);
            rebuildWidgets();
        }).bounds(panelLeft + 14, bottomY, 24, 20).build());
        prevBtn.active = currentPage > 0;

        Button nextBtn = this.addRenderableWidget(Button.builder(Component.literal(">"), btn -> {
            currentPage = Math.min(totalPages - 1, currentPage + 1);
            rebuildWidgets();
        }).bounds(panelLeft + 42, bottomY, 24, 20).build());
        nextBtn.active = currentPage < totalPages - 1;

        this.addRenderableWidget(Button.builder(
                Component.translatable("screen.editlocale.import.refresh"),
                btn -> rebuildWidgets()
        ).bounds(panelLeft + 168, bottomY, 86, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.back"),
                btn -> onClose()
        ).bounds(panelLeft + 260, bottomY, 86, 20).build());
    }

    private void importSelectedPack(Path pack) {
        try {
            ResourcePackImporter.ImportResult result = ResourcePackImporter.importPack(pack, overwriteExisting);
            String msg = Component.translatable(
                    "screen.editlocale.import.success",
                    result.importedCount(),
                    result.namespaceCount(),
                    result.packName()
            ).getString();
            onImportedCallback.accept(msg);
            onClose();
        } catch (Exception e) {
            this.statusMessage = Component.translatable("screen.editlocale.import.error", e.getMessage()).getString();
            this.statusColor = 0xFF6666;
        }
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

        String currentLang = TranslationOverlayStore.INSTANCE.getCurrentLanguage();
        guiGraphics.drawString(this.font, this.title, panelLeft + 14, panelTop + 10, 0xFFFFFF, false);
        guiGraphics.drawString(
                this.font,
                Component.translatable("screen.editlocale.import.target_lang", currentLang),
                panelLeft + 14, panelTop + 22,
                0xA0B8D8, false
        );

        if (availablePacks.isEmpty()) {
            guiGraphics.drawCenteredString(
                    this.font,
                    Component.translatable("screen.editlocale.import.empty"),
                    panelLeft + PANEL_WIDTH / 2,
                    panelTop + 106,
                    0xAAAAAA
            );
        }

        int totalPages = Math.max(1, (availablePacks.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
        guiGraphics.drawString(
                this.font,
                (currentPage + 1) + " / " + totalPages,
                panelLeft + 74, panelTop + PANEL_HEIGHT - 22,
                0xCCCCCC, false
        );

        if (!statusMessage.isEmpty()) {
            guiGraphics.drawString(
                    this.font,
                    truncate(statusMessage, PANEL_WIDTH - 28),
                    panelLeft + 14, panelTop + PANEL_HEIGHT - 44,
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