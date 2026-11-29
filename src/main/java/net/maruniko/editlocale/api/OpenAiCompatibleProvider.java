package net.maruniko.editlocale.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.maruniko.editlocale.config.EditLocaleConfig;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

public final class OpenAiCompatibleProvider implements TranslationProvider {
    private final HttpClient httpClient;

    public OpenAiCompatibleProvider(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    @Override
    public CompletableFuture<String> translate(TranslationRequest request) {
        String baseUrl = EditLocaleConfig.OPENAI_BASE_URL.get().trim();
        String apiKey = EditLocaleConfig.OPENAI_API_KEY.get().trim();
        String model = EditLocaleConfig.OPENAI_MODEL.get().trim();
        String systemPrompt = EditLocaleConfig.OPENAI_SYSTEM_PROMPT.get();

        if (baseUrl.isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalStateException("OpenAI baseUrl is empty."));
        }
        if (model.isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalStateException("OpenAI model is empty."));
        }

        String endpoint = buildEndpointUrl(baseUrl);

        JsonArray messages = new JsonArray();
        JsonObject systemMsg = new JsonObject();
        systemMsg.addProperty("role", "system");
        systemMsg.addProperty("content", systemPrompt);
        messages.add(systemMsg);

        JsonObject userMsg = new JsonObject();
        userMsg.addProperty("role", "user");
        userMsg.addProperty("content",
                "Target language code: " + request.targetLanguage() + "\n"
                        + "Translation key: " + request.translationKey() + "\n"
                        + "English name: " + request.sourceText());
        messages.add(userMsg);

        JsonObject payload = new JsonObject();
        payload.addProperty("model", model);
        payload.addProperty("temperature", 0.2);
        payload.add("messages", messages);

        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(25))
                .header("Content-Type", "application/json; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8));

        if (!apiKey.isEmpty()) {
            reqBuilder.header("Authorization", "Bearer " + apiKey);
        }

        return httpClient.sendAsync(reqBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new RuntimeException("OpenAI API HTTP " + response.statusCode()
                                + extractErrorHint(response.body()));
                    }
                    return parseResponse(response.body());
                });
    }

    private String buildEndpointUrl(String baseUrl) {
        String trimmed = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        if (trimmed.endsWith("/chat/completions")) {
            return trimmed;
        }
        return trimmed + "/chat/completions";
    }

    private String parseResponse(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        JsonArray choices = root.getAsJsonArray("choices");
        if (choices == null || choices.isEmpty()) {
            throw new RuntimeException("OpenAI API returned no choices.");
        }
        JsonObject message = choices.get(0).getAsJsonObject().getAsJsonObject("message");
        if (message == null || !message.has("content") || message.get("content").isJsonNull()) {
            throw new RuntimeException("OpenAI API returned empty content.");
        }
        String raw = message.get("content").getAsString().trim();
        // 複数行返された場合は最初の非空行を採用し、余分な引用符を除去
        String firstLine = raw.lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .findFirst()
                .orElse("");
        firstLine = stripSurroundingQuotes(firstLine);
        if (firstLine.isEmpty()) {
            throw new RuntimeException("OpenAI API returned blank text.");
        }
        return firstLine;
    }

    private String stripSurroundingQuotes(String text) {
        if (text.length() >= 2) {
            char first = text.charAt(0);
            char last = text.charAt(text.length() - 1);
            if ((first == '"' && last == '"') || (first == '「' && last == '」') || (first == '\'' && last == '\'')) {
                return text.substring(1, text.length() - 1).trim();
            }
        }
        return text;
    }

    private String extractErrorHint(String body) {
        try {
            JsonObject obj = JsonParser.parseString(body).getAsJsonObject();
            if (obj.has("error") && obj.get("error").isJsonObject()) {
                JsonObject err = obj.getAsJsonObject("error");
                if (err.has("message")) {
                    return " (" + err.get("message").getAsString() + ")";
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }
}