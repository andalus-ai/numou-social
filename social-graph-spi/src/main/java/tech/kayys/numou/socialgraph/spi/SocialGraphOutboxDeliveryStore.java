package tech.kayys.numou.socialgraph.spi;

import io.smallrye.mutiny.Uni;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Durable delivery lifecycle for the transactional outbox.
 *
 * <p>Claims are leased and fenced by a token. A worker may acknowledge or fail
 * only while its lease is still current. Implementations must preserve
 * per-aggregate event order and must not skip a terminally failed earlier
 * event automatically.
 */
public interface SocialGraphOutboxDeliveryStore {
    Uni<List<ClaimedSocialGraphOutboxEvent>> claimDue(Instant now, Instant leasedUntil, int limit);

    /** Returns false when the lease was lost, expired, or the event is no longer pending. */
    Uni<Boolean> markPublished(UUID eventId, UUID leaseToken, Instant publishedAt);

    /**
     * Records a failed delivery. The store dead-letters the event once its
     * persisted claim-attempt count reaches maxAttempts; otherwise it schedules
     * the next attempt at availableAt.
     */
    Uni<Boolean> recordFailure(UUID eventId, UUID leaseToken, Instant failedAt,
            Instant availableAt, int maxAttempts, String failureMessage);
}
