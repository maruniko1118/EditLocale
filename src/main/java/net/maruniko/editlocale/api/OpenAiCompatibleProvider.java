package net.maruniko.editlocale.api;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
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
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

public final class OpenAiCompatibleProvider implements TranslationProvider {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private static final String BATCH_SYSTEM_PROMPT =
            "You are a Minecraft mod localization assistant. "
                    + "Translate all values in the given JSON object from English into natural target-language wording. "
                    + "Preserve formatting placeholders such as %s, %1$s, %d, and color codes like §a. "
                    + "Return ONLY a valid JSON object with the exact same keys and translated string values, with no markdown fences or extra commentary.";

    private final HttpClient httpClient;

    public OpenAiCompatibleProvider(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    @Override
    public CompletableFuture<String> translate(TranslationRequest request) {
        String systemPrompt = EditLocaleConfig.OPENAI_SYSTEM_PROMPT.get();
        String userContent = "Target language code: " + request.targetLanguage() + "\n"
                + "Translation key: " + request.translationKey() + "\n"
                + "English name: " + request.sourceText();

        return sendChatCompletion(systemPrompt, userContent, Duration.ofSeconds(25))
                .thenApply(this::parseSingleResponse);
    }

    @Override
    public CompletableFuture<Map<String, String>> translateBatch(String targetLanguage, Map<String, String> keyToEnglish) {
        if (keyToEnglish.isEmpty()) {
            return CompletableFuture.completedFuture(Map.of());
        }
        JsonObject inputJson = new JsonObject();
        for (Map.Entry<String, String> entry : keyToEnglish.entrySet()) {
            inputJson.addProperty(entry.getKey(), entry.getValue());
        }
        String userContent = "Target language code: " + targetLanguage + "\n"
                + "Translate the following JSON entries:\n"
                + GSON.toJson(inputJson);

        return sendChatCompletion(BATCH_SYSTEM_PROMPT, userContent, Duration.ofSeconds(60))
                .thenApply(body -> parseBatchResponse(body, keyToEnglish));
    }

    private CompletableFuture<String> sendChatCompletion(String systemPrompt, String userContent, Duration timeout) {
        String baseUrl = EditLocaleConfig.OPENAI_BASE_URL.get().trim();
        String apiKey = EditLocaleConfig.OPENAI_API_KEY.get().trim();
        String model = EditLocaleConfig.OPENAI_MODEL.get().trim();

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
        userMsg.addProperty("content", userContent);
        messages.add(userMsg);

        JsonObject payload = new JsonObject();
        payload.addProperty("model", model);
        payload.addProperty("temperature", 0.2);
        payload.add("messages", messages);

        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(timeout)
                .header("Content-Type", "application/json; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8));

        if (!apiKey.isEmpty()) {
            reqBuilder.header("Authorization", "Bearer " + apiKey);
        }

        return httpClient.sendAsync(reqBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    int code = response.statusCode();
                    if (code == 429) {
                        long retrySec = parseRetryAfterHeader(response);
                        String body = response.body();
                        boolean daily = body != null && (body.toLowerCase(Locale.ROOT).contains("daily")
                                || body.toLowerCase(Locale.ROOT).contains("insufficient_quota"));
                        throw new RateLimitException("OpenAI API HTTP 429" + extractErrorHint(body), retrySec, daily);
                    }
                    if (code < 200 || code >= 300) {
                        throw new RuntimeException("OpenAI API HTTP " + code
                                + extractErrorHint(response.body()));
                    }
                    return response.body();
                });
    }

    private long parseRetryAfterHeader(HttpResponse<String> response) {
        String header = response.headers().firstValue("retry-after").orElse("");
        if (!header.isBlank()) {
            try {
                return (long) Math.ceil(Double.parseDouble(header.trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        return 0L;
    }

    private String buildEndpointUrl(String baseUrl) {
        String trimmed = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        if (trimmed.endsWith("/chat/completions")) {
            return trimmed;
        }
        return trimmed + "/chat/completions";
    }

    private String extractMessageContent(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        JsonArray choices = root.getAsJsonArray("choices");
        if (choices == null || choices.isEmpty()) {
            throw new RuntimeException("OpenAI API returned no choices.");
        }
        JsonObject message = choices.get(0).getAsJsonObject().getAsJsonObject("message");
        if (message == null || !message.has("content") || message.get("content").isJsonNull()) {
            throw new RuntimeException("OpenAI API returned empty content.");
        }
        return message.get("content").getAsString().trim();
    }

    private String parseSingleResponse(String body) {
        String raw = extractMessageContent(body);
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

    private Map<String, String> parseBatchResponse(String body, Map<String, String> requested) {
        String raw = extractMessageContent(body);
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