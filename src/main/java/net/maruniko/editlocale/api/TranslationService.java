package net.maruniko.editlocale.api;

import net.maruniko.editlocale.config.EditLocaleConfig;
import net.maruniko.editlocale.config.TranslationEngineType;
import net.maruniko.editlocale.core.LanguageSnapshotManager;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

public final class TranslationService {
    public static final TranslationService INSTANCE = new TranslationService();

    private final MyMemoryProvider myMemoryProvider;
    private final GeminiProvider geminiProvider;
    private final OpenAiCompatibleProvider openAiProvider;

    private TranslationService() {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.myMemoryProvider = new MyMemoryProvider(httpClient);
        this.geminiProvider = new GeminiProvider(httpClient);
        this.openAiProvider = new OpenAiCompatibleProvider(httpClient);
    }

    public boolean isBatchTranslationSupported() {
        return EditLocaleConfig.TRANSLATION_ENGINE.get() != TranslationEngineType.MYMEMORY;
    }

    public String resolveTargetLanguage() {
        String configuredLang = EditLocaleConfig.TARGET_LANGUAGE.get().trim();
        return configuredLang.isEmpty() || "auto".equalsIgnoreCase(configuredLang)
                ? LanguageSnapshotManager.INSTANCE.getCurrentLanguage()
                : configuredLang;
    }

    public CompletableFuture<String> translate(String translationKey, String englishText) {
        String targetLang = resolveTargetLanguage();
        TranslationRequest request = new TranslationRequest(translationKey, englishText, targetLang);
        return getActiveProvider().translate(request);
    }

    public CompletableFuture<Map<String, String>> translateBatch(Map<String, String> keyToEnglish) {
        if (!isBatchTranslationSupported()) {
            return CompletableFuture.failedFuture(
                    new UnsupportedOperationException("MyMemory does not support batch translation.")
            );
        }
        return getActiveProvider().translateBatch(resolveTargetLanguage(), keyToEnglish);
    }

    private TranslationProvider getActiveProvider() {
        TranslationEngineType engine = EditLocaleConfig.TRANSLATION_ENGINE.get();
        return switch (engine) {
            case MYMEMORY -> myMemoryProvider;
            case GEMINI -> geminiProvider;
            case OPENAI_COMPATIBLE -> openAiProvider;
        };
    }
}