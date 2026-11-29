package net.maruniko.editlocale.mixin;

import net.maruniko.editlocale.core.TranslationOverlayStore;
import net.minecraft.client.resources.language.ClientLanguage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientLanguage.class)
public abstract class ClientLanguageMixin {

    @Inject(
            method = "getOrDefault(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
            at = @At("HEAD"),
            cancellable = true
    )
    private void editlocale$getOrDefault(String id, String fallback, CallbackInfoReturnable<String> cir) {
        String override = TranslationOverlayStore.INSTANCE.get(id);
        if (override != null) {
            cir.setReturnValue(override);
        }
    }

    @Inject(
            method = "has(Ljava/lang/String;)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void editlocale$has(String id, CallbackInfoReturnable<Boolean> cir) {
        if (TranslationOverlayStore.INSTANCE.has(id)) {
            cir.setReturnValue(true);
        }
    }
}