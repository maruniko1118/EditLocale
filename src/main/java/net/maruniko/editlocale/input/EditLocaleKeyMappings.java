package net.maruniko.editlocale.input;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.common.util.Lazy;
import org.lwjgl.glfw.GLFW;

public final class EditLocaleKeyMappings {
    public static final String CATEGORY = "key.categories.editlocale";

    public static final Lazy<KeyMapping> TRANSLATE_ITEM = Lazy.of(() -> new KeyMapping(
            "key.editlocale.translate_item",
            KeyConflictContext.GUI,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_T,
            CATEGORY
    ));

    private EditLocaleKeyMappings() {
    }

    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(TRANSLATE_ITEM.get());
    }
}