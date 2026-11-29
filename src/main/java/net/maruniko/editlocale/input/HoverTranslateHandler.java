package net.maruniko.editlocale.input;

import com.mojang.blaze3d.platform.InputConstants;
import net.maruniko.editlocale.gui.InlineTranslationOverlay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class HoverTranslateHandler {
    private static final List<HoveredItemResolver> RESOLVERS = new ArrayList<>();

    static {
        // バニラ・MODのコンテナ画面上のスロットからホバー中アイテムを取得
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

        // クリエイティブ検索欄など、テキストボックス入力中はホットキーを奪わない
        if (screen.getFocused() instanceof EditBox editBox && editBox.canConsumeInput()) {
            return;
        }

        InputConstants.Key pressedKey = InputConstants.getKey(event.getKeyCode(), event.getScanCode());
        if (!EditLocaleKeyMappings.TRANSLATE_ITEM.get().isActiveAndMatches(pressedKey)) {
            return;
        }

        Optional<ItemStack> hoveredItem = findHoveredItem(screen);
        if (hoveredItem.isEmpty()) {
            return;
        }

        event.setCanceled(true);
        Minecraft mc = Minecraft.getInstance();
        int[] anchor = computeAnchor(mc);
        InlineTranslationOverlay.INSTANCE.open(screen, hoveredItem.get().copy(), anchor[0], anchor[1]);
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