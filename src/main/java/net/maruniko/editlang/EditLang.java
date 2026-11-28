package net.maruniko.editlang;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModContainer;

@Mod(EditLang.MODID)
public class EditLang {
    public static final String MODID = "editlang";
    public static final Logger LOGGER = LogUtils.getLogger();

    public EditLang(IEventBus modEventBus, ModContainer modContainer) {
    }
}
