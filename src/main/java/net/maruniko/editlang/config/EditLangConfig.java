package net.maruniko.editlang.config;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class EditLangConfig {
    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.EnumValue<TranslationEngineType> TRANSLATION_ENGINE;
    public static final ModConfigSpec.ConfigValue<String> TARGET_LANGUAGE;

    public static final ModConfigSpec.BooleanValue GOOGLE_USE_OFFICIAL_API;
    public static final ModConfigSpec.ConfigValue<String> GOOGLE_API_KEY;

    public static final ModConfigSpec.ConfigValue<String> OPENAI_BASE_URL;
    public static final ModConfigSpec.ConfigValue<String> OPENAI_API_KEY;
    public static final ModConfigSpec.ConfigValue<String> OPENAI_MODEL;
    public static final ModConfigSpec.ConfigValue<String> OPENAI_SYSTEM_PROMPT;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.push("general");
        TRANSLATION_ENGINE = builder
                .comment("Translation provider: GOOGLE or OPENAI_COMPATIBLE")
                .defineEnum("translationEngine", TranslationEngineType.GOOGLE);
        TARGET_LANGUAGE = builder
                .comment("Target language code (e.g. ja_jp). Use 'auto' to follow Minecraft's selected language.")
                .define("targetLanguage", "auto");
        builder.pop();

        builder.push("google");
        GOOGLE_USE_OFFICIAL_API = builder
                .comment("Use official Google Cloud Translation API v2 instead of the free endpoint.")
                .define("useOfficialApi", false);
        GOOGLE_API_KEY = builder
                .comment("Google Cloud Translation API key (only used when useOfficialApi is true).")
                .define("apiKey", "");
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
                .define("systemPrompt",
                        "You are a Minecraft localization assistant. Translate the given English Minecraft item or block name into natural target-language wording. Return ONLY the translated name with no explanations, quotes, or extra text.");
        builder.pop();

        SPEC = builder.build();
    }

    private EditLangConfig() {
    }
}