package net.maruniko.editlocale.core;

import net.maruniko.editlocale.EditLocale;
import net.minecraft.client.Minecraft;
import net.minecraft.locale.Language;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.fml.ModList;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class LanguageSnapshotManager implements ResourceManagerReloadListener {
    public static final LanguageSnapshotManager INSTANCE = new LanguageSnapshotManager();

    private static final Set<String> EXCLUDED_MOD_NAMESPACES = Set.of(
            "minecraft",
            "c",
            "neoforge",
            "realms"
    );

    private volatile Map<String, String> englishMap = Map.of();
    private volatile Map<String, String> nativeTargetMap = Map.of();
    private volatile Map<String, String> keyToNamespaceMap = Map.of();
    private volatile Map<String, List<String>> namespaceToKeysMap = Map.of();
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
        Map<String, Set<String>> nsToKeys = new TreeMap<>();

        for (String namespace : resourceManager.getNamespaces()) {
            Set<String> keysForNs = new LinkedHashSet<>();
            loadLangFile(resourceManager, namespace, "en_us", (key, value) -> {
                enMap.put(key, value);
                nsMap.put(key, namespace);
                keysForNs.add(key);
            });
            if (!keysForNs.isEmpty()) {
                nsToKeys.put(namespace, keysForNs);
            }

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

        Map<String, List<String>> immutableNsKeys = new LinkedHashMap<>();
        for (Map.Entry<String, Set<String>> entry : nsToKeys.entrySet()) {
            immutableNsKeys.put(entry.getKey(), List.copyOf(entry.getValue()));
        }

        this.currentLanguage = selectedLang;
        this.englishMap = Map.copyOf(enMap);
        this.nativeTargetMap = Map.copyOf(targetMap);
        this.keyToNamespaceMap = Map.copyOf(nsMap);
        this.namespaceToKeysMap = Collections.unmodifiableMap(immutableNsKeys);

        TranslationOverlayStore.INSTANCE.switchLanguage(selectedLang);

        EditLocale.LOGGER.info(
                "Language snapshot updated (lang='{}', en_us={}, native={}, namespaces={}).",
                selectedLang, englishMap.size(), nativeTargetMap.size(), namespaceToKeysMap.size()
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

    /**
     * バニラ・ローダー・共通名前空間 (minecraft, c, neoforge, realms) を除いた、
     * en_us.json を持つ全 MOD namespace の一覧を返す。
     */
    public List<String> getModNamespaces() {
        List<String> list = new ArrayList<>();
        for (String ns : namespaceToKeysMap.keySet()) {
            if (!EXCLUDED_MOD_NAMESPACES.contains(ns.toLowerCase(Locale.ROOT))) {
                list.add(ns);
            }
        }
        return list;
    }

    public List<String> getKeysForNamespace(String namespace) {
        return namespaceToKeysMap.getOrDefault(namespace, List.of());
    }

    public String getModDisplayName(String namespace) {
        try {
            return ModList.get().getModContainerById(namespace)
                    .map(c -> c.getModInfo().getDisplayName())
                    .filter(name -> name != null && !name.isBlank())
                    .orElse(namespace);
        } catch (Exception ignored) {
            return namespace;
        }
    }

    public String getCurrentLanguage() {
        return currentLanguage;
    }
}