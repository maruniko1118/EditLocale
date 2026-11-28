package net.maruniko.editlang.input;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.common.util.Lazy;
import org.lwjgl.glfw.GLFW;

public final class EditLangKeyMappings {
    public static final String CATEGORY = "key.categories.editlang";

    public static final Lazy<KeyMapping> TRANSLATE_ITEM = Lazy.of(() -> new KeyMapping(
            "key.editlang.translate_item",
            KeyConflictContext.GUI,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_T,
            CATEGORY
    ));

    private EditLangKeyMappings() {
    }

    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(TRANSLATE_ITEM.get());
    }
}