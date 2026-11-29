package net.maruniko.editlocale.api;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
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
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class GeminiProvider implements TranslationProvider {
    private static final String INTERACTIONS_ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/interactions";
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final Pattern SECONDS_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*s", Pattern.CASE_INSENSITIVE);

    private static final String BATCH_SYSTEM_PROMPT =
            "You are a Minecraft mod localization assistant. "
                    + "Translate all values in the given JSON object from English into natural target-language wording. "
                    + "Preserve formatting placeholders such as %s, %1$s, %d, and color codes like §a. "
                    + "Return ONLY a valid JSON object with the exact same keys and translated string values, with no markdown fences or extra commentary.";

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

        String input = "Target language code: " + request.targetLanguage() + "\n"
                + "Translation key: " + request.translationKey() + "\n"
                + "English name: " + request.sourceText();
        JsonObject payload = buildRequestPayload(input, model, systemPrompt, 256);

        return sendInteraction(apiKey, payload, Duration.ofSeconds(25))
                .thenApply(this::parseSingleResponse);
    }

    @Override
    public CompletableFuture<Map<String, String>> translateBatch(String targetLanguage, Map<String, String> keyToEnglish) {
        String apiKey = EditLocaleConfig.GEMINI_API_KEY.get().trim();
        String model = normalizeModelName(EditLocaleConfig.GEMINI_MODEL.get());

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
        if (keyToEnglish.isEmpty()) {
            return CompletableFuture.completedFuture(Map.of());
        }

        JsonObject inputJson = new JsonObject();
        for (Map.Entry<String, String> entry : keyToEnglish.entrySet()) {
            inputJson.addProperty(entry.getKey(), entry.getValue());
        }

        String input = "Target language code: " + targetLanguage + "\n"
                + "Translate the following JSON entries:\n"
                + GSON.toJson(inputJson);

        JsonObject payload = buildRequestPayload(input, model, BATCH_SYSTEM_PROMPT, 4096);
        return sendInteraction(apiKey, payload, Duration.ofSeconds(60))
                .thenApply(body -> parseBatchResponse(body, keyToEnglish));
    }

    private CompletableFuture<String> sendInteraction(String apiKey, JsonObject payload, Duration timeout) {
        HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(INTERACTIONS_ENDPOINT))
                .timeout(timeout)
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
                        throw buildRateLimitException(response);
                    }
                    if (code < 200 || code >= 300) {
                        throw new RuntimeException("Gemini API HTTP " + code + extractErrorHint(response.body()));
                    }
                    return response.body();
                });
    }

    private RateLimitException buildRateLimitException(HttpResponse<String> response) {
        String body = response.body();
        long retrySec = 0L;
        boolean daily = false;

        // Retry-After ヘッダがあれば参照
        String retryHeader = response.headers().firstValue("retry-after").orElse("");
        if (!retryHeader.isBlank()) {
            try {
                retrySec = Long.parseLong(retryHeader.trim());
            } catch (NumberFormatException ignored) {
            }
        }

        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonObject err = root.has("error") && root.get("error").isJsonObject()
                    ? root.getAsJsonObject("error")
                    : null;
            if (err != null) {
                String msg = err.has("message") && !err.get("message").isJsonNull()
                        ? err.get("message").getAsString()
                        : "";
                String lowerMsg = msg.toLowerCase(Locale.ROOT);
                if (lowerMsg.contains("per day") || lowerMsg.contains("daily") || lowerMsg.contains("rpd")) {
                    daily = true;
                }
                if (err.has("details") && err.get("details").isJsonArray()) {
                    for (JsonElement elem : err.getAsJsonArray("details")) {
                        if (!elem.isJsonObject()) {
                            continue;
                        }
                        JsonObject detail = elem.getAsJsonObject();
                        String type = detail.has("@type") ? detail.get("@type").getAsString() : "";
                        if (type.contains("RetryInfo") && detail.has("retryDelay")) {
                            retrySec = Math.max(retrySec, parseDurationSeconds(detail.get("retryDelay").getAsString()));
                        }
                        if (type.contains("QuotaFailure") && detail.toString().toLowerCase(Locale.ROOT).contains("day")) {
                            daily = true;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }

        String hint = extractErrorHint(body);
        return new RateLimitException("Gemini API rate limit exceeded (HTTP 429)" + hint, retrySec, daily);
    }

    private long parseDurationSeconds(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0L;
        }
        Matcher m = SECONDS_PATTERN.matcher(raw);
        if (m.find()) {
            try {
                return (long) Math.ceil(Double.parseDouble(m.group(1)));
            } catch (NumberFormatException ignored) {
            }
        }
        return 0L;
    }

    private String normalizeModelName(String rawModel) {
        String trimmed = rawModel.trim();
        if (trimmed.startsWith("models/")) {
            return trimmed.substring("models/".length());
        }
        return trimmed;
    }

    private JsonObject buildRequestPayload(String input, String model, String systemPrompt, int maxOutputTokens) {
        JsonObject payload = new JsonObject();
        payload.addProperty("model", model);
        payload.addProperty("store", false);

        if (!systemPrompt.isEmpty()) {
            payload.addProperty("system_instruction", systemPrompt);
        }

        payload.addProperty("input", input);

        JsonObject generationConfig = new JsonObject();
        generationConfig.addProperty("max_output_tokens", maxOutputTokens);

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

    private String extractRawText(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        String extracted = extractFromSteps(root);
        if (extracted.isEmpty() && root.has("output_text") && !root.get("output_text").isJsonNull()) {
            extracted = root.get("output_text").getAsString();
        }
        if (extracted.isBlank()) {
            String status = root.has("status") && !root.get("status").isJsonNull()
                    ? root.get("status").getAsString()
                    : "UNKNOWN";
            throw new RuntimeException("Gemini API returned blank text (status=" + status + ").");
        }
        return extracted;
    }

    private String parseSingleResponse(String body) {
        String extracted = extractRawText(body);
        String firstLine = extracted.lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .findFirst()
                .orElse("");
        firstLine = stripSurroundingQuotes(firstLine);
        if (firstLine.isEmpty()) {
            throw new RuntimeException("Gemini API returned blank text.");
        }
        return firstLine;
    }

    private Map<String, String> parseBatchResponse(String body, Map<String, String> requested) {
        String raw = extractRawText(body).trim();
        String jsonText = extractJsonObjectString(raw);
        JsonObject parsed = JsonParser.parseString(jsonText).getAsJsonObject();

        Map<String, String> result = new LinkedHashMap<>();
        for (String key : requested.keySet()) {
            if (parsed.has(key) && parsed.get(key).isJsonPrimitive()) {
                String val = parsed.get(key).getAsString().trim();
                if (!val.isEmpty()) {
                    result.put(key, val);
                }
            }
        }
        return result;
    }

    private String extractJsonObjectString(String raw) {
        String cleaned = raw.trim();
        if (cleaned.startsWith("```")) {
            int firstNewline = cleaned.indexOf('\n');
            if (firstNewline >= 0) {
                cleaned = cleaned.substring(firstNewline + 1);
            }
            int lastFence = cleaned.lastIndexOf("```");
            if (lastFence >= 0) {
                cleaned = cleaned.substring(0, lastFence);
            }
            cleaned = cleaned.trim();
        }
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return cleaned.substring(start, end + 1);
        }
        return cleaned;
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