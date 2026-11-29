package net.maruniko.editlocale.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.maruniko.editlocale.config.EditLocaleConfig;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

public final class MyMemoryProvider implements TranslationProvider {
    private final HttpClient httpClient;

    public MyMemoryProvider(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    @Override
    public CompletableFuture<String> translate(TranslationRequest request) {
        String target = request.toMyMemoryLangCode();
        if ("en".equalsIgnoreCase(target)) {
            return CompletableFuture.completedFuture(request.sourceText());
        }

        String query = URLEncoder.encode(request.sourceText(), StandardCharsets.UTF_8);
        String langPair = URLEncoder.encode("en|" + target, StandardCharsets.UTF_8);
        StringBuilder url = new StringBuilder("https://api.mymemory.translated.net/get?q=")
                .append(query)
                .append("&langpair=")
                .append(langPair);

        String email = EditLocaleConfig.MYMEMORY_EMAIL.get().trim();
        if (!email.isEmpty()) {
            url.append("&de=").append(URLEncoder.encode(email, StandardCharsets.UTF_8));
        }

        HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(url.toString()))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json")
                .GET()
                .build();

        return httpClient.sendAsync(httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    if (response.statusCode() == 429) {
                        throw new RuntimeException("MyMemory daily limit exceeded (HTTP 429).");
                    }
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new RuntimeException("MyMemory HTTP " + response.statusCode());
                    }
                    return parseResponse(response.body());
                });
    }

    private String parseResponse(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();

        if (root.has("quotaFinished") && root.get("quotaFinished").isJsonPrimitive()
                && root.get("quotaFinished").getAsBoolean()) {
            throw new RuntimeException("MyMemory daily quota finished.");
        }

        if (root.has("responseStatus") && !root.get("responseStatus").isJsonNull()) {
            String status = root.get("responseStatus").getAsString();
            if (!"200".equals(status)) {
                String details = root.has("responseDetails") && !root.get("responseDetails").isJsonNull()
                        ? root.get("responseDetails").getAsString()
                        : "status " + status;
                throw new RuntimeException("MyMemory error: " + details);
            }
        }

        JsonObject data = root.getAsJsonObject("responseData");
        if (data == null || !data.has("translatedText") || data.get("translatedText").isJsonNull()) {
            throw new RuntimeException("MyMemory returned no translation.");
        }

        JsonElement textElem = data.get("translatedText");
        String translated = textElem.getAsString().trim();
        if (translated.isEmpty()) {
            throw new RuntimeException("MyMemory returned empty text.");
        }
        return translated;
    }
}