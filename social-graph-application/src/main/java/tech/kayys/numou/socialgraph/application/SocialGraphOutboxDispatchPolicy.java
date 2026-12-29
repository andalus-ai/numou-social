package tech.kayys.numou.socialgraph.application;

import java.time.Duration;
import java.util.Objects;

/** Runtime limits for a single outbox dispatch pass. */
public record SocialGraphOutboxDispatchPolicy(
        int batchSize,
        Duration leaseDuration,
        int maxAttempts,
        Duration baseRetryDelay,
        Duration maxRetryDelay) {
    public SocialGraphOutboxDispatchPolicy {
        if (batchSize < 1 || batchSize > 500) throw new IllegalArgumentException("batchSize must be between 1 and 500");
        Objects.requireNonNull(leaseDuration, "leaseDuration cannot be null");
        Objects.requireNonNull(baseRetryDelay, "baseRetryDelay cannot be null");
        Objects.requireNonNull(maxRetryDelay, "maxRetryDelay cannot be null");
        if (leaseDuration.isZero() || leaseDuration.isNegative()) throw new IllegalArgumentException("leaseDuration must be positive");
        if (maxAttempts < 1) throw new IllegalArgumentException("maxAttempts must be positive");
        if (baseRetryDelay.isZero() || baseRetryDelay.isNegative()) throw new IllegalArgumentException("baseRetryDelay must be positive");
        if (maxRetryDelay.compareTo(baseRetryDelay) < 0) throw new IllegalArgumentException("maxRetryDelay must be >= baseRetryDelay");
    }

    public static SocialGraphOutboxDispatchPolicy defaults() {
        return new SocialGraphOutboxDispatchPolicy(100, Duration.ofSeconds(30), 8,
                Duration.ofSeconds(2), Duration.ofMinutes(15));
    }

    Duration retryDelay(int attempts) {
        int exponent = Math.min(Math.max(attempts - 1, 0), 30);
        Duration delay;
        try {
            delay = baseRetryDelay.multipliedBy(1L << exponent);
        } catch (ArithmeticException overflow) {
            delay = maxRetryDelay;
        }
        return delay.compareTo(maxRetryDelay) > 0 ? maxRetryDelay : delay;
    }
}
