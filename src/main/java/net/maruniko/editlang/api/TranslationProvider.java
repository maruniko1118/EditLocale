package net.maruniko.editlang.api;

import java.util.concurrent.CompletableFuture;

public interface TranslationProvider {
    CompletableFuture<String> translate(TranslationRequest request);
}