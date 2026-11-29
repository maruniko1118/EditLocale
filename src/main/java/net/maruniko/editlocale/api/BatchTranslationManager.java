package net.maruniko.editlocale.api;

import net.maruniko.editlocale.EditLocale;
import net.maruniko.editlocale.config.EditLocaleConfig;
import net.maruniko.editlocale.core.LanguageSnapshotManager;
import net.maruniko.editlocale.core.TranslationOverlayStore;
import net.maruniko.editlocale.core.TranslationStatusResolver;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 選択された複数MODの未翻訳キーを、レート制限を守りながらバックグラウンドで一括翻訳するマネージャ。
 * 1バッチ完了ごとに TranslationOverlayStore へ逐次保存し、完了時にゲーム内チャットへ確認リンク付き通知を出す。
 */
public final class BatchTranslationManager {
    public static final BatchTranslationManager INSTANCE = new BatchTranslationManager();

    private static final int MAX_RETRIES_PER_BATCH = 3;

    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "EditLocale-BatchTranslator");
        t.setDaemon(true);
        return t;
    });
    private final BatchRateLimiter rateLimiter = new BatchRateLimiter();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean cancelRequested = new AtomicBoolean(false);

    private volatile int totalEntries = 0;
    private volatile int completedEntries = 0;
    private volatile int failedEntries = 0;
    private volatile String currentModDisplayName = "";
    private volatile String statusSummary = "";

    private BatchTranslationManager() {
    }

    public boolean isRunning() {
        return running.get();
    }

    public int getTotalEntries() {
        return totalEntries;
    }

    public int getCompletedEntries() {
        return completedEntries;
    }

    public String getCurrentModDisplayName() {
        return currentModDisplayName;
    }

    public String getStatusSummary() {
        return statusSummary;
    }

    public void requestCancel() {
        if (running.get()) {
            cancelRequested.set(true);
            statusSummary = Component.translatable("screen.editlocale.batch.cancelling").getString();
        }
    }

    /**
     * 指定された MOD (namespace) の未翻訳キーマップを取得する。
     */
    public static Map<String, String> collectUntranslatedForNamespace(String namespace) {
        Map<String, String> result = new LinkedHashMap<>();
        List<String> keys = LanguageSnapshotManager.INSTANCE.getKeysForNamespace(namespace);
        for (String key : keys) {
            if (!TranslationStatusResolver.isRegistered(key)) {
                String en = LanguageSnapshotManager.INSTANCE.getEnglish(key);
                if (en != null && !en.isBlank()) {
                    result.put(key, en);
                }
            }
        }
        return result;
    }

    public boolean startBatch(List<String> selectedNamespaces) {
        if (!TranslationService.INSTANCE.isBatchTranslationSupported()) {
            return false;
        }
        if (selectedNamespaces == null || selectedNamespaces.isEmpty()) {
            return false;
        }
        if (!running.compareAndSet(false, true)) {
            return false;
        }

        cancelRequested.set(false);
        List<String> targetMods = List.copyOf(selectedNamespaces);

        Map<String, Map<String, String>> modWork = new LinkedHashMap<>();
        int total = 0;
        for (String ns : targetMods) {
            Map<String, String> untranslated = collectUntranslatedForNamespace(ns);
            if (!untranslated.isEmpty()) {
                modWork.put(ns, untranslated);
                total += untranslated.size();
            }
        }

        if (total == 0) {
            running.set(false);
            return false;
        }

        this.totalEntries = total;
        this.completedEntries = 0;
        this.failedEntries = 0;
        this.currentModDisplayName = "";
        this.statusSummary = Component.translatable("screen.editlocale.batch.starting").getString();

        String firstNamespace = modWork.keySet().iterator().next();
        executor.submit(() -> runJob(modWork, firstNamespace));
        return true;
    }

    private void runJob(Map<String, Map<String, String>> modWork, String firstNamespace) {
        int rpm = EditLocaleConfig.BATCH_RPM.get();
        int tpm = EditLocaleConfig.BATCH_TPM.get();
        int rpd = EditLocaleConfig.BATCH_RPD.get();
        int maxItems = EditLocaleConfig.BATCH_MAX_ITEMS.get();

        String stopReason = null;
        int translatedTotal = 0;
        int modCount = modWork.size();

        try {
            for (Map.Entry<String, Map<String, String>> modEntry : modWork.entrySet()) {
                if (cancelRequested.get()) {
                    stopReason = "cancelled";
                    break;
                }

                String namespace = modEntry.getKey();
                this.currentModDisplayName = LanguageSnapshotManager.INSTANCE.getModDisplayName(namespace);
                List<Map<String, String>> batches = BatchRateLimiter.splitIntoBatches(modEntry.getValue(), maxItems, tpm);

                for (int bIdx = 0; bIdx < batches.size(); bIdx++) {
                    if (cancelRequested.get()) {
                        stopReason = "cancelled";
                        break;
                    }

                    Map<String, String> batch = batches.get(bIdx);
                    int estTokens = BatchRateLimiter.estimateBatchTokens(batch);
                    this.statusSummary = Component.translatable(
                            "screen.editlocale.batch.progress",
                            this.currentModDisplayName,
                            this.completedEntries,
                            this.totalEntries
                    ).getString();

                    Map<String, String> translated = executeBatchWithRetry(batch, estTokens, rpm, tpm, rpd);
                    if (translated != null && !translated.isEmpty()) {
                        translatedTotal += translated.size();
                        Map<String, String> toSave = Map.copyOf(translated);
                        Minecraft mc = Minecraft.getInstance();
                        mc.execute(() -> TranslationOverlayStore.INSTANCE.putAll(toSave, true));
                    }
                    this.completedEntries += batch.size();
                    this.failedEntries += Math.max(0, batch.size() - (translated != null ? translated.size() : 0));
                }

                if (stopReason != null) {
                    break;
                }
            }
        } catch (InterruptedException e) {
            stopReason = "cancelled";
            Thread.currentThread().interrupt();
        } catch (RateLimitException e) {
            EditLocale.LOGGER.warn("Batch translation stopped due to rate limit: {}", e.getMessage());
            stopReason = e.isDailyQuotaExhausted() ? "rpd" : "rate_limit";
        } catch (Exception e) {
            EditLocale.LOGGER.error("Batch translation failed: {}", e.getMessage(), e);
            stopReason = "error:" + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        } finally {
            running.set(false);
            this.statusSummary = "";
            notifyChat(firstNamespace, translatedTotal, modCount, stopReason);
        }
    }

    private Map<String, String> executeBatchWithRetry(
            Map<String, String> batch,
            int estimatedTokens,
            int rpm,
            int tpm,
            int rpd
    ) throws InterruptedException {
        int attempt = 0;
        while (true) {
            attempt++;
            rateLimiter.acquirePermit(estimatedTokens, rpm, tpm, rpd, cancelRequested::get);

            try {
                return TranslationService.INSTANCE.translateBatch(batch).join();
            } catch (CompletionException ce) {
                Throwable cause = ce.getCause() != null ? ce.getCause() : ce;
                if (cause instanceof RateLimitException rle) {
                    if (rle.isDailyQuotaExhausted() || attempt >= MAX_RETRIES_PER_BATCH) {
                        throw rle;
                    }
                    long waitSec = rle.getRetryAfterSeconds() > 0
                            ? rle.getRetryAfterSeconds() + 2L
                            : (10L * (1L << (attempt - 1)));
                    this.statusSummary = Component.translatable(
                            "screen.editlocale.batch.rate_wait",
                            waitSec
                    ).getString();
                    EditLocale.LOGGER.info("Rate limited (429), waiting {}s before retry {}/{}...",
                            waitSec, attempt, MAX_RETRIES_PER_BATCH);
                    BatchRateLimiter.sleepInterruptibly(waitSec * 1000L, cancelRequested::get);
                } else {
                    if (attempt >= MAX_RETRIES_PER_BATCH) {
                        if (cause instanceof RuntimeException re) {
                            throw re;
                        }
                        throw new RuntimeException(cause.getMessage(), cause);
                    }
                    BatchRateLimiter.sleepInterruptibly(3000L * attempt, cancelRequested::get);
                }
            }
        }
    }

    private void notifyChat(String firstNamespace, int translatedCount, int modCount, String stopReason) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player == null) {
                return;
            }

            MutableComponent prefix = Component.literal("[EditLocale] ").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD);
            MutableComponent body;
            if (stopReason == null) {
                body = Component.translatable(
                        "chat.editlocale.batch.done",
                        translatedCount,
                        modCount
                ).withStyle(ChatFormatting.GREEN);
            } else if ("cancelled".equals(stopReason)) {
                body = Component.translatable(
                        "chat.editlocale.batch.cancelled",
                        translatedCount
                ).withStyle(ChatFormatting.YELLOW);
            } else if ("rpd".equals(stopReason)) {
                body = Component.translatable(
                        "chat.editlocale.batch.rpd_stopped",
                        translatedCount
                ).withStyle(ChatFormatting.GOLD);
            } else {
                String detail = stopReason.startsWith("error:") ? stopReason.substring("error:".length()) : stopReason;
                body = Component.translatable(
                        "chat.editlocale.batch.error",
                        translatedCount,
                        detail
                ).withStyle(ChatFormatting.RED);
            }

            String command = "/editlocale editor " + firstNamespace;
            MutableComponent link = Component.translatable("chat.editlocale.batch.open_editor_link")
                    .withStyle(style -> style
                            .withColor(ChatFormatting.UNDERLINE)
                            .withColor(ChatFormatting.LIGHT_PURPLE)
                            .withUnderlined(true)
                            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
                            .withHoverEvent(new HoverEvent(
                                    HoverEvent.Action.SHOW_TEXT,
                                    Component.translatable("chat.editlocale.batch.open_editor_hover")
                            )));

            mc.player.displayClientMessage(prefix.append(body).append(Component.literal(" ")).append(link), false);
        });
    }
}
