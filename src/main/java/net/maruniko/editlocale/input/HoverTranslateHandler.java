package net.maruniko.editlocale.input;

import com.mojang.blaze3d.platform.InputConstants;
import net.maruniko.editlocale.EditLocale;
import net.maruniko.editlocale.api.TranslationService;
import net.maruniko.editlocale.core.TranslationOverlayStore;
import net.maruniko.editlocale.core.TranslationStatusResolver;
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
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

public final class HoverTranslateHandler {
    private static final List<HoveredItemResolver> RESOLVERS = new ArrayList<>();
    private static final Set<String> IN_FLIGHT_KEYS = ConcurrentHashMap.newKeySet();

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
        ItemStack targetStack = hoveredItem.get().copy();
        String translationKey = targetStack.getDescriptionId();
        int[] anchor = computeAnchor(mc, screen);

        // 登録済みキーはインベントリ上にインライン編集オーバーレイを開く
        if (TranslationStatusResolver.isRegistered(translationKey)) {
            InlineTranslationOverlay.INSTANCE.open(screen, targetStack, anchor[0], anchor[1], null);
            return;
        }

        // 未登録キーはオーバーレイを開かず裏でそのままAPI翻訳し、エラー時のみオーバーレイを開く
        translateUnregisteredInBackground(mc, screen, targetStack, translationKey, anchor[0], anchor[1]);
    }

    private static void translateUnregisteredInBackground(
            Minecraft mc,
            Screen sourceScreen,
            ItemStack targetStack,
            String translationKey,
            int anchorX,
            int anchorY
    ) {
        if (!IN_FLIGHT_KEYS.add(translationKey)) {
            return;
        }

        String baseEnglish = TranslationStatusResolver.getBaseEnglish(translationKey);
        EditLocale.LOGGER.info("Auto-translating unregistered key '{}' ('{}') in background...", translationKey, baseEnglish);

        TranslationService.INSTANCE.translate(translationKey, baseEnglish)
                .whenComplete((translated, throwable) -> mc.execute(() -> {
                    IN_FLIGHT_KEYS.remove(translationKey);

                    if (throwable != null) {
                        Throwable cause = throwable instanceof CompletionException && throwable.getCause() != null
                                ? throwable.getCause()
                                : throwable;
                        String errorMessage = cause.getMessage() != null && !cause.getMessage().isBlank()
                                ? cause.getMessage()
                                : cause.getClass().getSimpleName();
                        EditLocale.LOGGER.warn("Background translation failed for '{}': {}", translationKey, errorMessage);
                        openErrorOverlay(mc, sourceScreen, targetStack, anchorX, anchorY, errorMessage);
                        return;
                    }

                    String trimmed = translated != null ? translated.trim() : "";
                    if (trimmed.isEmpty()) {
                        EditLocale.LOGGER.warn("Background translation returned empty text for '{}'.", translationKey);
                        openErrorOverlay(mc, sourceScreen, targetStack, anchorX, anchorY, "Empty translation response.");
                        return;
                    }

                    TranslationOverlayStore.INSTANCE.put(translationKey, trimmed);
                    EditLocale.LOGGER.info("Applied background translation for '{}': '{}'", translationKey, trimmed);
                }));
    }

    private static void openErrorOverlay(
            Minecraft mc,
            Screen sourceScreen,
            ItemStack targetStack,
            int anchorX,
            int anchorY,
            String errorMessage
    ) {
        if (InlineTranslationOverlay.INSTANCE.isActive()) {
            return;
        }
        Screen targetScreen = mc.screen != null ? mc.screen : sourceScreen;
        if (targetScreen != null) {
            InlineTranslationOverlay.INSTANCE.open(targetScreen, targetStack, anchorX, anchorY, errorMessage);
        }
    }

    private static int[] computeAnchor(Minecraft mc, Screen screen) {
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