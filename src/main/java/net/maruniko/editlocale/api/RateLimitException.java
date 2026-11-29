package net.maruniko.editlocale.api;

public final class RateLimitException extends RuntimeException {
    private final long retryAfterSeconds;
    private final boolean dailyQuotaExhausted;

    public RateLimitException(String message, long retryAfterSeconds, boolean dailyQuotaExhausted) {
        super(message);
        this.retryAfterSeconds = Math.max(0L, retryAfterSeconds);
        this.dailyQuotaExhausted = dailyQuotaExhausted;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    public boolean isDailyQuotaExhausted() {
        return dailyQuotaExhausted;
    }
}
