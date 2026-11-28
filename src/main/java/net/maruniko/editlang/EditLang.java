package net.maruniko.editlang;

import com.mojang.logging.LogUtils;
import net.maruniko.editlang.config.EditLangConfig;
import net.maruniko.editlang.core.LanguageSnapshotManager;
import net.maruniko.editlang.gui.EditLangConfigScreen;
import net.maruniko.editlang.input.EditLangKeyMappings;
import net.maruniko.editlang.input.HoverTranslateHandler;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(value = EditLang.MODID, dist = Dist.CLIENT)
public class EditLang {
    public static final String MODID = "editlang";
    public static final Logger LOGGER = LogUtils.getLogger();

    public EditLang(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.CLIENT, EditLangConfig.SPEC);
        modContainer.registerExtensionPoint(
                IConfigScreenFactory.class,
                (container, parent) -> new EditLangConfigScreen(parent)
        );
        modEventBus.addListener(this::onRegisterClientReloadListeners);
        modEventBus.addListener(EditLangKeyMappings::onRegisterKeyMappings);
        NeoForge.EVENT_BUS.addListener(HoverTranslateHandler::onScreenKeyPressed);
        LOGGER.info("EditLang initialized.");
    }

    private void onRegisterClientReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(LanguageSnapshotManager.INSTANCE);
    }
}