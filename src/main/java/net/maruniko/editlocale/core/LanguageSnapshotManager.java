package net.maruniko.editlocale.core;

import net.maruniko.editlocale.EditLocale;
import net.minecraft.client.Minecraft;
import net.minecraft.locale.Language;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class LanguageSnapshotManager implements ResourceManagerReloadListener {
    public static final LanguageSnapshotManager INSTANCE = new LanguageSnapshotManager();

    private volatile Map<String, String> englishMap = Map.of();
    private volatile Map<String, String> nativeTargetMap = Map.of();
    private volatile Map<String, String> keyToNamespaceMap = Map.of();
    private volatile String currentLanguage = "en_us";

    private LanguageSnapshotManager() {
    }

    @Override
    public void onResourceManagerReload(ResourceManager resourceManager) {
        Minecraft mc = Minecraft.getInstance();
        String selectedLang = (mc != null && mc.getLanguageManager() != null)
                ? mc.getLanguageManager().getSelected()
                : "en_us";

        Map<String, String> enMap = new HashMap<>();
        Map<String, String> targetMap = new HashMap<>();
        Map<String, String> nsMap = new HashMap<>();

        for (String namespace : resourceManager.getNamespaces()) {
            loadLangFile(resourceManager, namespace, "en_us", (key, value) -> {
                enMap.put(key, value);
                nsMap.put(key, namespace);
            });

            if (!"en_us".equals(selectedLang)) {
                loadLangFile(resourceManager, namespace, selectedLang, (key, value) -> {
                    targetMap.put(key, value);
                    nsMap.putIfAbsent(key, namespace);
                });
            }
        }

        if ("en_us".equals(selectedLang)) {
            targetMap.putAll(enMap);
        }

        this.currentLanguage = selectedLang;
        this.englishMap = Map.copyOf(enMap);
        this.nativeTargetMap = Map.copyOf(targetMap);
        this.keyToNamespaceMap = Map.copyOf(nsMap);

        TranslationOverlayStore.INSTANCE.switchLanguage(selectedLang);

        EditLocale.LOGGER.info(
                "Language snapshot updated (lang='{}', en_us={}, native={}).",
                selectedLang, englishMap.size(), nativeTargetMap.size()
        );
    }

    private void loadLangFile(
            ResourceManager resourceManager,
            String namespace,
            String langCode,
            java.util.function.BiConsumer<String, String> consumer
    ) {
        ResourceLocation location = ResourceLocation.fromNamespaceAndPath(namespace, "lang/" + langCode + ".json");
        List<Resource> resources = resourceManager.getResourceStack(location);
        for (Resource resource : resources) {
            try (InputStream stream = resource.open()) {
                Language.loadFromJson(stream, consumer);
            } catch (Exception e) {
                EditLocale.LOGGER.warn("Failed to read lang file '{}' from pack '{}': {}",
                        location, resource.sourcePackId(), e.getMessage());
            }
        }
    }

    @Nullable
    public String getEnglish(String key) {
        return englishMap.get(key);
    }

    @Nullable
    public String getNativeTranslation(String key) {
        return nativeTargetMap.get(key);
    }

    public boolean hasNativeTranslation(String key) {
        return nativeTargetMap.containsKey(key);
    }

    @Nullable
    public String getNamespaceForKey(String key) {
        return keyToNamespaceMap.get(key);
    }

    public String getCurrentLanguage() {
        return currentLanguage;
    }
}