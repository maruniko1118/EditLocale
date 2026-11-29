package net.maruniko.editlocale.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.options.LanguageSelectScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * Minecraft 標準の言語設定画面 (LanguageSelectScreen) に MOD翻訳エディタ起動ボタンを追加するフック。
 */
public final class LanguageScreenHook {
    private LanguageScreenHook() {
    }

    public static void onScreenInitPost(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof LanguageSelectScreen langScreen)) {
            return;
        }

        int btnW = 112;
        int btnH = 20;
        int btnX = langScreen.width - btnW - 8;
        int btnY = 8;

        Button openEditorBtn = Button.builder(
                Component.translatable("screen.editlocale.lang.open_mod_editor"),
                btn -> Minecraft.getInstance().setScreen(new ModTranslationEditorScreen(langScreen, null))
        ).bounds(btnX, btnY, btnW, btnH).build();

        event.addListener(openEditorBtn);
    }
}
