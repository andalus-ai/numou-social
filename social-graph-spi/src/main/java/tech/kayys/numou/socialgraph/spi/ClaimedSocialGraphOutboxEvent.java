package tech.kayys.numou.socialgraph.spi;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** An outbox event temporarily owned by a dispatcher lease. */
public record ClaimedSocialGraphOutboxEvent(
        SocialGraphOutboxEvent event,
        UUID leaseToken,
        Instant leasedUntil,
        int attempts,
        Instant createdAt) {
    public ClaimedSocialGraphOutboxEvent {
        Objects.requireNonNull(event, "event cannot be null");
        Objects.requireNonNull(leaseToken, "leaseToken cannot be null");
        Objects.requireNonNull(leasedUntil, "leasedUntil cannot be null");
        Objects.requireNonNull(createdAt, "createdAt cannot be null");
        if (attempts < 1) throw new IllegalArgumentException("attempts must be positive");
    }
}
