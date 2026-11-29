package net.maruniko.editlocale.config;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class EditLocaleConfig {
    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.EnumValue<TranslationEngineType> TRANSLATION_ENGINE;
    public static final ModConfigSpec.ConfigValue<String> TARGET_LANGUAGE;

    public static final ModConfigSpec.ConfigValue<String> MYMEMORY_EMAIL;

    public static final ModConfigSpec.ConfigValue<String> GEMINI_API_KEY;
    public static final ModConfigSpec.ConfigValue<String> GEMINI_MODEL;
    public static final ModConfigSpec.ConfigValue<String> GEMINI_SYSTEM_PROMPT;

    public static final ModConfigSpec.ConfigValue<String> OPENAI_BASE_URL;
    public static final ModConfigSpec.ConfigValue<String> OPENAI_API_KEY;
    public static final ModConfigSpec.ConfigValue<String> OPENAI_MODEL;
    public static final ModConfigSpec.ConfigValue<String> OPENAI_SYSTEM_PROMPT;

    private static final String DEFAULT_LLM_PROMPT =
            "You are a Minecraft localization assistant. Translate the given English Minecraft item or block name into natural target-language wording. Return ONLY the translated name with no explanations, quotes, or extra text.";

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.push("general");
        TRANSLATION_ENGINE = builder
                .comment("Translation provider: MYMEMORY, GEMINI, or OPENAI_COMPATIBLE")
                .defineEnum("translationEngine", TranslationEngineType.MYMEMORY);
        TARGET_LANGUAGE = builder
                .comment("Target language code (e.g. ja_jp). Use 'auto' to follow Minecraft's selected language.")
                .define("targetLanguage", "auto");
        builder.pop();

        builder.push("mymemory");
        MYMEMORY_EMAIL = builder
                .comment("Optional valid email address. Providing one raises the MyMemory free daily limit from 5,000 to 50,000 chars.")
                .define("email", "");
        builder.pop();

        builder.push("gemini");
        GEMINI_API_KEY = builder
                .comment("Gemini API key issued from Google AI Studio.")
                .define("apiKey", "");
        GEMINI_MODEL = builder
                .comment("Gemini/Gemma model ID (e.g. gemma-4-26b-a4b-it, gemma-4-31b-it, gemini-3.5-flash-lite).")
                .define("model", "gemma-4-26b-a4b-it");
        GEMINI_SYSTEM_PROMPT = builder
                .comment("System instruction sent to Gemini. It should instruct returning only the translated item name.")
                .define("systemPrompt", DEFAULT_LLM_PROMPT);
        builder.pop();

        builder.push("openai");
        OPENAI_BASE_URL = builder
                .comment("OpenAI-compatible API base URL (e.g. https://api.openai.com/v1).")
                .define("baseUrl", "https://api.openai.com/v1");
        OPENAI_API_KEY = builder
                .comment("API key for the OpenAI-compatible endpoint.")
                .define("apiKey", "");
        OPENAI_MODEL = builder
                .comment("Model name to use for translation.")
                .define("model", "gpt-4o-mini");
        OPENAI_SYSTEM_PROMPT = builder
                .comment("System prompt sent to the LLM. It should instruct returning only the translated item name.")
                .define("systemPrompt", DEFAULT_LLM_PROMPT);
        builder.pop();

        SPEC = builder.build();
    }

    private EditLocaleConfig() {
    }
}