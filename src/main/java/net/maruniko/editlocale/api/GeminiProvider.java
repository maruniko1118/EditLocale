package net.maruniko.editlocale.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.maruniko.editlocale.config.EditLocaleConfig;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

public final class GeminiProvider implements TranslationProvider {
    private static final String INTERACTIONS_ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/interactions";

    private final HttpClient httpClient;

    public GeminiProvider(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    @Override
    public CompletableFuture<String> translate(TranslationRequest request) {
        String apiKey = EditLocaleConfig.GEMINI_API_KEY.get().trim();
        String model = normalizeModelName(EditLocaleConfig.GEMINI_MODEL.get());
        String systemPrompt = EditLocaleConfig.GEMINI_SYSTEM_PROMPT.get().trim();

        if (apiKey.isEmpty()) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("Gemini API key is empty in config.")
            );
        }
        if (model.isEmpty()) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("Gemini model is empty in config.")
            );
        }

        JsonObject payload = buildRequestPayload(request, model, systemPrompt);

        HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(INTERACTIONS_ENDPOINT))
                .timeout(Duration.ofSeconds(25))
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("x-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8))
                .build();

        return httpClient.sendAsync(httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    int code = response.statusCode();
                    if (code == 400) {
                        throw new RuntimeException("Gemini API HTTP 400" + extractErrorHint(response.body()));
                    }
                    if (code == 401 || code == 403) {
                        throw new RuntimeException("Gemini API auth failed (HTTP " + code + "). Check API key.");
                    }
                    if (code == 429) {
                        throw new RuntimeException("Gemini API rate limit exceeded (HTTP 429).");
                    }
                    if (code < 200 || code >= 300) {
                        throw new RuntimeException("Gemini API HTTP " + code + extractErrorHint(response.body()));
                    }
                    return parseResponse(response.body());
                });
    }

    private String normalizeModelName(String rawModel) {
        String trimmed = rawModel.trim();
        if (trimmed.startsWith("models/")) {
            return trimmed.substring("models/".length());
        }
        return trimmed;
    }

    private JsonObject buildRequestPayload(TranslationRequest request, String model, String systemPrompt) {
        JsonObject payload = new JsonObject();
        payload.addProperty("model", model);
        payload.addProperty("store", false);

        if (!systemPrompt.isEmpty()) {
            payload.addProperty("system_instruction", systemPrompt);
        }

        payload.addProperty("input",
                "Target language code: " + request.targetLanguage() + "\n"
                        + "Translation key: " + request.translationKey() + "\n"
                        + "English name: " + request.sourceText());

        JsonObject generationConfig = new JsonObject();
        generationConfig.addProperty("max_output_tokens", 256);

        if (supportsThinkingLevel(model)) {
            generationConfig.addProperty("thinking_level", "minimal");
            generationConfig.addProperty("thinking_summaries", "none");
        }

        payload.add("generation_config", generationConfig);
        return payload;
    }

    private boolean supportsThinkingLevel(String model) {
        String lower = model.toLowerCase(Locale.ROOT);
        return lower.startsWith("gemma-4")
                || lower.startsWith("gemini-3")
                || lower.startsWith("gemini-4")
                || lower.endsWith("-latest");
    }

    private String parseResponse(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();

        // 現行 Interactions API スキーマ: steps[].type == "model_output" -> content[].text
        String extracted = extractFromSteps(root);

        // フォールバック: トップレベルの output_text がある場合
        if (extracted.isEmpty() && root.has("output_text") && !root.get("output_text").isJsonNull()) {
            extracted = root.get("output_text").getAsString();
        }

        String firstLine = extracted.lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .findFirst()
                .orElse("");
        firstLine = stripSurroundingQuotes(firstLine);

        if (firstLine.isEmpty()) {
            String status = root.has("status") && !root.get("status").isJsonNull()
                    ? root.get("status").getAsString()
                    : "UNKNOWN";
            throw new RuntimeException("Gemini API returned blank text (status=" + status + ").");
        }
        return firstLine;
    }

    private String extractFromSteps(JsonObject root) {
        if (!root.has("steps") || !root.get("steps").isJsonArray()) {
            return "";
        }

        JsonArray steps = root.getAsJsonArray("steps");
        JsonObject lastModelOutput = null;
        for (JsonElement elem : steps) {
            if (!elem.isJsonObject()) {
                continue;
            }
            JsonObject step = elem.getAsJsonObject();
            if (step.has("type") && "model_output".equals(step.get("type").getAsString())) {
                lastModelOutput = step;
            }
        }

        if (lastModelOutput == null || !lastModelOutput.has("content") || !lastModelOutput.get("content").isJsonArray()) {
            return "";
        }

        StringBuilder sb = new StringBuilder();
        for (JsonElement contentElem : lastModelOutput.getAsJsonArray("content")) {
            if (!contentElem.isJsonObject()) {
                continue;
            }
            JsonObject item = contentElem.getAsJsonObject();
            String type = item.has("type") && !item.get("type").isJsonNull()
                    ? item.get("type").getAsString()
                    : "text";
            if ("text".equals(type) && item.has("text") && !item.get("text").isJsonNull()) {
                sb.append(item.get("text").getAsString());
            }
        }
        return sb.toString();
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
                if (err.has("message") && !err.get("message").isJsonNull()) {
                    return " (" + err.get("message").getAsString() + ")";
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }
}