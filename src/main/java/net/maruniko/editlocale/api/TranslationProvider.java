package net.maruniko.editlocale.api;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

public interface TranslationProvider {
    CompletableFuture<String> translate(TranslationRequest request);

    default CompletableFuture<Map<String, String>> translateBatch(String targetLanguage, Map<String, String> keyToEnglish) {
        return CompletableFuture.failedFuture(
                new UnsupportedOperationException("Batch translation is not supported by this provider.")
        );
    }
}