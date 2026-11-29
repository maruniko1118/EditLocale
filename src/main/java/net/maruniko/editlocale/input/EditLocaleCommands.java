package net.maruniko.editlocale.input;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.maruniko.editlocale.gui.ModTranslationEditorScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/**
 * チャット通知の確認リンクから直接 MOD 翻訳エディタを開くクライアントコマンド (/editlocale editor [modId])。
 */
public final class EditLocaleCommands {
    private EditLocaleCommands() {
    }

    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("editlocale")
                        .then(Commands.literal("editor")
                                .executes(ctx -> {
                                    openEditorDeferred(null);
                                    return 1;
                                })
                                .then(Commands.argument("modId", StringArgumentType.word())
                                        .executes(ctx -> {
                                            String modId = StringArgumentType.getString(ctx, "modId");
                                            openEditorDeferred(modId);
                                            return 1;
                                        })))
        );
    }

    private static void openEditorDeferred(String initialNamespace) {
        Minecraft mc = Minecraft.getInstance();
        mc.tell(() -> mc.setScreen(new ModTranslationEditorScreen(null, initialNamespace)));
    }
}
