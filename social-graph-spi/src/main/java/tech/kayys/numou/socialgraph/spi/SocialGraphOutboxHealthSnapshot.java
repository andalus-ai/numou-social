package tech.kayys.numou.socialgraph.spi;

import java.time.Instant;
import java.util.Objects;

/** Payload-free operational counters for the durable Social Graph outbox. */
public record SocialGraphOutboxHealthSnapshot(
        long dueCount,
        long leasedCount,
        long expiredLeaseCount,
        long deadLetterCount,
        Instant oldestUnpublishedAt,
        Instant sampledAt) {

    public SocialGraphOutboxHealthSnapshot {
        if (dueCount < 0 || leasedCount < 0 || expiredLeaseCount < 0 || deadLetterCount < 0) {
            throw new IllegalArgumentException("outbox health counts cannot be negative");
        }
        Objects.requireNonNull(sampledAt, "sampledAt cannot be null");
    }

    /** Returns null when there are no unpublished events. */
    public Instant oldestUnpublishedAt() {
        return oldestUnpublishedAt;
    }
}
