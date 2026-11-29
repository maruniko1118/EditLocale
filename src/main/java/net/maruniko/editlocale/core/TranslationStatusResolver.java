package net.maruniko.editlocale.core;

import javax.annotation.Nullable;

public final class TranslationStatusResolver {
    private TranslationStatusResolver() {
    }

    /**
     * 現在の言語に翻訳が登録済み（EditLocaleのオーバーレイ、または言語ファイル由来）か判定する。
     */
    public static boolean isRegistered(String translationKey) {
        if (TranslationOverlayStore.INSTANCE.has(translationKey)) {
            return true;
        }
        return LanguageSnapshotManager.INSTANCE.hasNativeTranslation(translationKey);
    }

    /**
     * ベースとなる英語（en_us）の表記を取得する。見つからない場合はキー自体を返す。
     */
    public static String getBaseEnglish(String translationKey) {
        String english = LanguageSnapshotManager.INSTANCE.getEnglish(translationKey);
        return english != null ? english : translationKey;
    }

    /**
     * 現在適用されている翻訳後テキストを返す（未登録時は null）。
     */
    @Nullable
    public static String getCurrentTranslation(String translationKey) {
        String override = TranslationOverlayStore.INSTANCE.get(translationKey);
        if (override != null) {
            return override;
        }
        return LanguageSnapshotManager.INSTANCE.getNativeTranslation(translationKey);
    }
}