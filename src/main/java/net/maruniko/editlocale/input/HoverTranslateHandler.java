package net.maruniko.editlocale.input;

import com.mojang.blaze3d.platform.InputConstants;
import net.maruniko.editlocale.gui.InlineTranslationOverlay;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class HoverTranslateHandler {
    private static final long TOOLTIP_FRESHNESS_MS = 250L;
    private static final List<HoveredItemResolver> RESOLVERS = new ArrayList<>();

    static {
        // バニラ・MODのコンテナ画面上のスロットからホバー中アイテムを取得（ツールチップ未捕捉時のフォールバック）
        RESOLVERS.add(screen -> {
            if (screen instanceof AbstractContainerScreen<?> containerScreen) {
                Slot hoveredSlot = containerScreen.getSlotUnderMouse();
                if (hoveredSlot != null && hoveredSlot.hasItem()) {
                    return Optional.of(hoveredSlot.getItem());
                }
            }
            return Optional.empty();
        });
    }

    private HoverTranslateHandler() {
    }

    public static void registerResolver(HoveredItemResolver resolver) {
        RESOLVERS.add(resolver);
    }

    public static void onScreenKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (InlineTranslationOverlay.INSTANCE.isActive()) {
            return;
        }

        Screen screen = event.getScreen();

        // クリエイティブ検索欄・JEI検索欄など、テキストボックス入力中はホットキーを奪わない
        if (screen.getFocused() instanceof EditBox editBox && editBox.canConsumeInput()) {
            return;
        }

        if (!matchesTranslateKey(event.getKeyCode(), event.getScanCode(), event.getModifiers())) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        int[] anchor = computeAnchor(mc);

        // 1. 直近フレームで描画されたツールチップ（JEI・EMI・Shift詳細ツールチップ・MOD GUI全般）を最優先で使用
        Optional<TooltipKeyTracker.TooltipSnapshot> tooltipSnapshot =
                TooltipKeyTracker.INSTANCE.getRecentSnapshot(TOOLTIP_FRESHNESS_MS);
        if (tooltipSnapshot.isPresent()) {
            TooltipKeyTracker.TooltipSnapshot snap = tooltipSnapshot.get();
            event.setCanceled(true);
            InlineTranslationOverlay.INSTANCE.open(
                    screen,
                    snap.itemStack(),
                    snap.translationKeys(),
                    snap.previewLines(),
                    anchor[0],
                    anchor[1]
            );
            return;
        }

        // 2. フォールバック: スロット上のホバーアイテムから直接キー一覧・プレビュー行を抽出
        Optional<ItemStack> hoveredItem = findHoveredItem(screen);
        if (hoveredItem.isEmpty()) {
            return;
        }

        TooltipKeyTracker.TooltipSnapshot fallbackSnap =
                TooltipKeyTracker.captureFromItemStack(mc, hoveredItem.get());
        if (fallbackSnap.translationKeys().isEmpty()) {
            return;
        }

        event.setCanceled(true);
        InlineTranslationOverlay.INSTANCE.open(
                screen,
                fallbackSnap.itemStack(),
                fallbackSnap.translationKeys(),
                fallbackSnap.previewLines(),
                anchor[0],
                anchor[1]
        );
    }

    /**
     * 通常のホットキー一致に加え、Shift を押しながら詳細ツールチップを開いた状態で
     * そのまま T キーを押した場合（Shift のみ修飾）にも発動できるように判定する。
     */
    private static boolean matchesTranslateKey(int keyCode, int scanCode, int modifiers) {
        KeyMapping mapping = EditLocaleKeyMappings.TRANSLATE_ITEM.get();
        InputConstants.Key pressedKey = InputConstants.getKey(keyCode, scanCode);
        if (mapping.isActiveAndMatches(pressedKey)) {
            return true;
        }
        boolean onlyShift = (modifiers & GLFW.GLFW_MOD_SHIFT) != 0
                && (modifiers & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT | GLFW.GLFW_MOD_SUPER)) == 0;
        return onlyShift
                && mapping.getKeyConflictContext().isActive()
                && mapping.getKey().equals(pressedKey);
    }

    private static int[] computeAnchor(Minecraft mc) {
        int scaledW = mc.getWindow().getGuiScaledWidth();
        int scaledH = mc.getWindow().getGuiScaledHeight();
        int rawW = Math.max(1, mc.getWindow().getScreenWidth());
        int rawH = Math.max(1, mc.getWindow().getScreenHeight());

        int mouseX = (int) (mc.mouseHandler.xpos() * scaledW / rawW);
        int mouseY = (int) (mc.mouseHandler.ypos() * scaledH / rawH);
        return new int[]{mouseX, mouseY};
    }

    private static Optional<ItemStack> findHoveredItem(Screen screen) {
        for (HoveredItemResolver resolver : RESOLVERS) {
            Optional<ItemStack> stack = resolver.resolve(screen);
            if (stack.isPresent() && !stack.get().isEmpty()) {
                return stack;
            }
        }
        return Optional.empty();
    }
}