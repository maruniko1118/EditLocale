package net.maruniko.editlocale.api;

import net.maruniko.editlocale.config.EditLocaleConfig;
import net.maruniko.editlocale.config.TranslationEngineType;
import net.maruniko.editlocale.core.LanguageSnapshotManager;

import java.net.http.HttpClient;
import java.time.Duration;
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

    public CompletableFuture<String> translate(String translationKey, String englishText) {
        String configuredLang = EditLocaleConfig.TARGET_LANGUAGE.get().trim();
        String targetLang = configuredLang.isEmpty() || "auto".equalsIgnoreCase(configuredLang)
                ? LanguageSnapshotManager.INSTANCE.getCurrentLanguage()
                : configuredLang;

        TranslationRequest request = new TranslationRequest(translationKey, englishText, targetLang);
        TranslationEngineType engine = EditLocaleConfig.TRANSLATION_ENGINE.get();

        TranslationProvider provider = switch (engine) {
            case MYMEMORY -> myMemoryProvider;
            case GEMINI -> geminiProvider;
            case OPENAI_COMPATIBLE -> openAiProvider;
        };

        return provider.translate(request);
    }
}