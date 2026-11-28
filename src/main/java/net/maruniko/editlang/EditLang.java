package net.maruniko.editlang;

import com.mojang.logging.LogUtils;
import net.maruniko.editlang.config.EditLangConfig;
import net.maruniko.editlang.core.LanguageSnapshotManager;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import org.slf4j.Logger;

@Mod(value = EditLang.MODID, dist = Dist.CLIENT)
public class EditLang {
    public static final String MODID = "editlang";
    public static final Logger LOGGER = LogUtils.getLogger();

    public EditLang(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.CLIENT, EditLangConfig.SPEC);
        modEventBus.addListener(this::onRegisterClientReloadListeners);
        LOGGER.info("EditLang initialized.");
    }

    private void onRegisterClientReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(LanguageSnapshotManager.INSTANCE);
    }
}