package tech.kayys.numou.socialgraph.spi;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Payload-free operational view of a terminally failed outbox event. */
public record SocialGraphDeadLetterEvent(
        UUID eventId,
        String aggregateType,
        UUID aggregateId,
        int aggregateVersion,
        String eventType,
        Instant occurredAt,
        Instant createdAt,
        Instant deadLetteredAt,
        int attempts,
        String lastError) {
    public SocialGraphDeadLetterEvent {
        Objects.requireNonNull(eventId, "eventId cannot be null");
        if (aggregateType == null || aggregateType.isBlank()) throw new IllegalArgumentException("aggregateType is required");
        Objects.requireNonNull(aggregateId, "aggregateId cannot be null");
        if (aggregateVersion < 0 || attempts < 1) throw new IllegalArgumentException("Invalid event version or attempts");
        if (eventType == null || eventType.isBlank()) throw new IllegalArgumentException("eventType is required");
        Objects.requireNonNull(occurredAt, "occurredAt cannot be null");
        Objects.requireNonNull(createdAt, "createdAt cannot be null");
        Objects.requireNonNull(deadLetteredAt, "deadLetteredAt cannot be null");
    }
}
