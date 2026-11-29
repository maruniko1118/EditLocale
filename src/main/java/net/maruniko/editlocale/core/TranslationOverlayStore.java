package net.maruniko.editlocale.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.maruniko.editlocale.EditLocale;
import net.neoforged.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

public final class TranslationOverlayStore {
    public static final TranslationOverlayStore INSTANCE = new TranslationOverlayStore();

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();
    private static final Type MAP_TYPE = TypeToken.getParameterized(Map.class, String.class, String.class).getType();

    private final Map<String, String> activeOverrides = new ConcurrentHashMap<>();
    // 編集中のリアルタイムプレビュー専用（メモリ上のみ・ファイルへは保存しない）
    private final Map<String, String> previewOverrides = new ConcurrentHashMap<>();
    private volatile String currentLanguage = "en_us";

    private TranslationOverlayStore() {
    }

    public void switchLanguage(String langCode) {
        this.currentLanguage = langCode;
        this.activeOverrides.clear();
        this.previewOverrides.clear();

        Path file = getOverrideFile(langCode);
        if (!Files.exists(file)) {
            return;
        }

        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Map<String, String> loaded = GSON.fromJson(reader, MAP_TYPE);
            if (loaded != null) {
                activeOverrides.putAll(loaded);
            }
            EditLocale.LOGGER.info("Loaded {} override entries for '{}'.", activeOverrides.size(), langCode);
        } catch (Exception e) {
            EditLocale.LOGGER.error("Failed to load override file: {}", file, e);
        }
    }

    public void setPreviewOverrides(Map<String, String> overrides) {
        this.previewOverrides.clear();
        if (overrides != null && !overrides.isEmpty()) {
            this.previewOverrides.putAll(overrides);
        }
    }

    public void clearPreviewOverrides() {
        this.previewOverrides.clear();
    }

    @Nullable
    public String get(String key) {
        String preview = previewOverrides.get(key);
        if (preview != null) {
            return preview;
        }
        return activeOverrides.get(key);
    }

    public boolean has(String key) {
        return activeOverrides.containsKey(key);
    }

    public boolean hasEffective(String key) {
        return previewOverrides.containsKey(key) || activeOverrides.containsKey(key);
    }

    public void put(String key, String translatedValue) {
        activeOverrides.put(key, translatedValue);
        save();
    }

    public void putAll(Map<String, String> entries, boolean overwriteExisting) {
        for (Map.Entry<String, String> entry : entries.entrySet()) {
            if (overwriteExisting) {
                activeOverrides.put(entry.getKey(), entry.getValue());
            } else {
                activeOverrides.putIfAbsent(entry.getKey(), entry.getValue());
            }
        }
        save();
    }

    public void remove(String key) {
        if (activeOverrides.remove(key) != null) {
            save();
        }
    }

    public Map<String, String> getAll() {
        return Collections.unmodifiableMap(new TreeMap<>(activeOverrides));
    }

    public String getCurrentLanguage() {
        return currentLanguage;
    }

    public void save() {
        Path file = getOverrideFile(currentLanguage);
        try {
            Files.createDirectories(file.getParent());
            Map<String, String> sorted = new TreeMap<>(activeOverrides);
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                GSON.toJson(sorted, MAP_TYPE, writer);
            }
        } catch (IOException e) {
            EditLocale.LOGGER.error("Failed to save override file: {}", file, e);
        }
    }

    public Path getOverrideFile(String langCode) {
        return FMLPaths.CONFIGDIR.get()
                .resolve(EditLocale.MODID)
                .resolve("overrides")
                .resolve(langCode + ".json");
    }
}