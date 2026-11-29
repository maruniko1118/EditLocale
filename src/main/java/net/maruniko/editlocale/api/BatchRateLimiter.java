package net.maruniko.editlocale.api;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Gemini / OpenAI 互換 API 向けの RPM / TPM / RPD 3次元スライディングウィンドウ・レートリミッター。
 */
public final class BatchRateLimiter {
    private static final long WINDOW_MS = 60_000L;
    private static final int BASE_PROMPT_TOKENS = 180;

    private record UsageRecord(long timestampMs, int tokens) {
    }

    private final Deque<UsageRecord> recentWindow = new ArrayDeque<>();
    private LocalDate currentUtcDate = LocalDate.now(ZoneOffset.UTC);
    private int requestsToday = 0;

    /**
     * 入力・出力を含めた安全マージン付きの推定トークン数を計算する。
     */
    public static int estimateBatchTokens(Map<String, String> batch) {
        int chars = 0;
        for (Map.Entry<String, String> e : batch.entrySet()) {
            chars += e.getKey().length() + e.getValue().length() + 12;
        }
        // 入力(約3文字=1トークン) + 出力(日本語はトークン効率が低めなので余裕を見込む) + システムプロンプト
        int estimatedInput = Math.max(30, chars / 3);
        int estimatedOutput = Math.max(40, (int) (chars * 0.7));
        return BASE_PROMPT_TOKENS + estimatedInput + estimatedOutput;
    }

    /**
     * TPM 上限と最大バッチ件数に収まるよう、未翻訳エントリを動的にバッチ分割する。
     */
    public static List<Map<String, String>> splitIntoBatches(
            Map<String, String> untranslatedEntries,
            int maxItemsPerBatch,
            int tpmLimit
    ) {
        List<Map<String, String>> batches = new ArrayList<>();
        if (untranslatedEntries.isEmpty()) {
            return batches;
        }

        int safeMaxItems = Math.max(1, maxItemsPerBatch);
        // 1リクエストが TPM の 45% を超えないようにしてバーストによる 429 を防止
        int maxTokensPerBatch = Math.max(800, (int) (tpmLimit * 0.45));

        Map<String, String> current = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : untranslatedEntries.entrySet()) {
            if (!current.isEmpty()) {
                Map<String, String> candidate = new LinkedHashMap<>(current);
                candidate.put(entry.getKey(), entry.getValue());
                if (candidate.size() > safeMaxItems || estimateBatchTokens(candidate) > maxTokensPerBatch) {
                    batches.add(current);
                    current = new LinkedHashMap<>();
                }
            }
            current.put(entry.getKey(), entry.getValue());
        }
        if (!current.isEmpty()) {
            batches.add(current);
        }
        return batches;
    }

    /**
     * RPM / TPM / RPD の枠が空くまで安全に待機し、送信許可を取得する。
     * 中断された場合は InterruptedException、日次上限超過時は RateLimitException(daily=true) を送出する。
     */
    public synchronized void acquirePermit(
            int estimatedTokens,
            int rpmLimit,
            int tpmLimit,
            int rpdLimit,
            BooleanSupplier isCancelled
    ) throws InterruptedException {
        int safeRpm = Math.max(1, rpmLimit);
        int safeTpm = Math.max(1000, tpmLimit);
        int safeRpd = Math.max(1, rpdLimit);

        while (true) {
            if (isCancelled.getAsBoolean()) {
                throw new InterruptedException("Batch translation cancelled.");
            }

            rolloverDayIfNeeded();
            if (this.requestsToday >= safeRpd) {
                throw new RateLimitException("Daily request limit (RPD=" + safeRpd + ") reached.", 0L, true);
            }

            long now = System.currentTimeMillis();
            pruneExpired(now);

            int usedRequests = recentWindow.size();
            int usedTokens = 0;
            for (UsageRecord rec : recentWindow) {
                usedTokens += rec.tokens();
            }

            boolean rpmOk = usedRequests < safeRpm;
            boolean tpmOk = (usedTokens == 0) || (usedTokens + estimatedTokens <= safeTpm);

            if (rpmOk && tpmOk) {
                recentWindow.addLast(new UsageRecord(now, estimatedTokens));
                requestsToday++;
                return;
            }

            long waitMs = 1000L;
            UsageRecord oldest = recentWindow.peekFirst();
            if (oldest != null) {
                long expiresAt = oldest.timestampMs() + WINDOW_MS + 250L;
                waitMs = Math.max(250L, expiresAt - now);
            }
            sleepInterruptibly(waitMs, isCancelled);
        }
    }

    public static void sleepInterruptibly(long totalMs, BooleanSupplier isCancelled) throws InterruptedException {
        long deadline = System.currentTimeMillis() + totalMs;
        while (true) {
            if (isCancelled.getAsBoolean()) {
                throw new InterruptedException("Batch translation cancelled.");
            }
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0L) {
                return;
            }
            Thread.sleep(Math.min(250L, remaining));
        }
    }

    private void pruneExpired(long now) {
        while (!recentWindow.isEmpty() && (now - recentWindow.peekFirst().timestampMs()) >= WINDOW_MS) {
            recentWindow.removeFirst();
        }
    }

    private void rolloverDayIfNeeded() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (!today.equals(this.currentUtcDate)) {
            this.currentUtcDate = today;
            this.requestsToday = 0;
        }
    }
}
