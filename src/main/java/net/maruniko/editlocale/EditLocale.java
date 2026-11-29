package net.maruniko.editlocale;

import com.mojang.logging.LogUtils;
import net.maruniko.editlocale.config.EditLocaleConfig;
import net.maruniko.editlocale.core.LanguageSnapshotManager;
import net.maruniko.editlocale.gui.EditLocaleConfigScreen;
import net.maruniko.editlocale.gui.InlineTranslationOverlay;
import net.maruniko.editlocale.gui.LanguageScreenHook;
import net.maruniko.editlocale.input.EditLocaleCommands;
import net.maruniko.editlocale.input.EditLocaleKeyMappings;
import net.maruniko.editlocale.input.HoverTranslateHandler;
import net.maruniko.editlocale.input.TooltipKeyTracker;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(value = EditLocale.MODID, dist = Dist.CLIENT)
public class EditLocale {
    public static final String MODID = "editlocale";
    public static final Logger LOGGER = LogUtils.getLogger();

    public EditLocale(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.CLIENT, EditLocaleConfig.SPEC);
        modContainer.registerExtensionPoint(
                IConfigScreenFactory.class,
                (container, parent) -> new EditLocaleConfigScreen(parent)
        );
        modEventBus.addListener(this::onRegisterClientReloadListeners);
        modEventBus.addListener(EditLocaleKeyMappings::onRegisterKeyMappings);

        // 言語設定画面へのMOD翻訳エディタ導線 & クライアントコマンド
        NeoForge.EVENT_BUS.addListener(LanguageScreenHook::onScreenInitPost);
        NeoForge.EVENT_BUS.addListener(EditLocaleCommands::onRegisterClientCommands);

        // ツールチップ描画時の翻訳キー捕捉（JEI・EMI・MOD GUI全般対応）
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, TooltipKeyTracker::onGatherTooltipComponents);
        NeoForge.EVENT_BUS.addListener(TooltipKeyTracker::onScreenClosing);

        // インライン編集オーバーレイのイベントを先に登録し、編集中の入力を優先処理する
        NeoForge.EVENT_BUS.addListener(InlineTranslationOverlay::onKeyPressedPre);
        NeoForge.EVENT_BUS.addListener(InlineTranslationOverlay::onCharTypedPre);
        NeoForge.EVENT_BUS.addListener(InlineTranslationOverlay::onMousePressedPre);
        NeoForge.EVENT_BUS.addListener(InlineTranslationOverlay::onMouseDraggedPre);
        NeoForge.EVENT_BUS.addListener(InlineTranslationOverlay::onMouseReleasedPre);
        NeoForge.EVENT_BUS.addListener(InlineTranslationOverlay::onMouseScrolledPre);
        NeoForge.EVENT_BUS.addListener(InlineTranslationOverlay::onScreenRenderPost);
        NeoForge.EVENT_BUS.addListener(InlineTranslationOverlay::onRenderTooltipPre);
        NeoForge.EVENT_BUS.addListener(InlineTranslationOverlay::onScreenClosing);
        NeoForge.EVENT_BUS.addListener(HoverTranslateHandler::onScreenKeyPressed);

        LOGGER.info("EditLocale initialized.");
    }

    private void onRegisterClientReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(LanguageSnapshotManager.INSTANCE);
    }
}