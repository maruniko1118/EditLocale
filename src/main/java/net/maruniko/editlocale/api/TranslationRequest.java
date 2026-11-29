package net.maruniko.editlocale.api;

import java.util.Locale;

public record TranslationRequest(
        String translationKey,
        String sourceText,
        String targetLanguage
) {
    /**
     * Minecraft言語コード (例: ja_jp, zh_cn) を MyMemory 用コード (例: ja, zh-CN) に変換する。
     */
    public String toMyMemoryLangCode() {
        String normalized = targetLanguage.toLowerCase(Locale.ROOT).trim();
        return switch (normalized) {
            case "zh_cn" -> "zh-CN";
            case "zh_tw", "zh_hk" -> "zh-TW";
            case "pt_br" -> "pt-BR";
            case "pt_pt" -> "pt-PT";
            default -> {
                int idx = normalized.indexOf('_');
                yield idx > 0 ? normalized.substring(0, idx) : normalized;
            }
        };
    }
}