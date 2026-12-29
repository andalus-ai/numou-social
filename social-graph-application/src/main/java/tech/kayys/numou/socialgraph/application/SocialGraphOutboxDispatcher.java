package tech.kayys.numou.socialgraph.application;

import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import tech.kayys.numou.socialgraph.spi.ClaimedSocialGraphOutboxEvent;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxDeliveryStore;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxPublisher;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Sequential at-least-once dispatcher. The host schedules dispatchBatch and
 * supplies a transport publisher; this class owns retry timing and lease
 * acknowledgement, not transport delivery guarantees.
 */
public final class SocialGraphOutboxDispatcher {
    private final SocialGraphOutboxDeliveryStore store;
    private final SocialGraphOutboxPublisher publisher;
    private final Clock clock;

    public SocialGraphOutboxDispatcher(SocialGraphOutboxDeliveryStore store,
            SocialGraphOutboxPublisher publisher, Clock clock) {
        this.store = Objects.requireNonNull(store, "store cannot be null");
        this.publisher = Objects.requireNonNull(publisher, "publisher cannot be null");
        this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    }

    public Uni<SocialGraphOutboxDispatchResult> dispatchBatch(
            Instant now, SocialGraphOutboxDispatchPolicy policy) {
        Objects.requireNonNull(now, "now cannot be null");
        Objects.requireNonNull(policy, "policy cannot be null");
        return store.claimDue(now, now.plus(policy.leaseDuration()), policy.batchSize())
                .flatMap(claimed -> dispatchSequentially(claimed, now, policy));
    }

    private Uni<SocialGraphOutboxDispatchResult> dispatchSequentially(
            List<ClaimedSocialGraphOutboxEvent> claimed, Instant now,
            SocialGraphOutboxDispatchPolicy policy) {
        return Multi.createFrom().iterable(claimed)
                .onItem().transformToUniAndConcatenate(item -> deliver(item, policy))
                .collect().asList()
                .onItem().transform(outcomes -> new SocialGraphOutboxDispatchResult(
                        claimed.size(),
                        (int) outcomes.stream().filter(Outcome.PUBLISHED::equals).count(),
                        (int) outcomes.stream().filter(Outcome.DEFERRED_OR_DEAD_LETTERED::equals).count(),
                        (int) outcomes.stream().filter(Outcome.LEASE_LOST::equals).count()));
    }

    private Uni<Outcome> deliver(ClaimedSocialGraphOutboxEvent claim,
            SocialGraphOutboxDispatchPolicy policy) {
        return publisher.publish(claim.event())
                .flatMap(ignored -> {
                    Instant completedAt = clock.instant();
                    return store.markPublished(claim.event().eventId(), claim.leaseToken(), completedAt)
                            .onItem().transform(updated -> updated ? Outcome.PUBLISHED : Outcome.LEASE_LOST);
                })
                .onFailure().recoverWithUni(failure -> {
                    Instant failedAt = clock.instant();
                    return store.recordFailure(claim.event().eventId(), claim.leaseToken(), failedAt,
                            failedAt.plus(policy.retryDelay(claim.attempts())), policy.maxAttempts(),
                            failureMessage(failure))
                            .onItem().transform(updated -> updated
                                    ? Outcome.DEFERRED_OR_DEAD_LETTERED : Outcome.LEASE_LOST);
                });
    }

    private static String failureMessage(Throwable failure) {
        String message = failure.getMessage();
        return failure.getClass().getName() + (message == null || message.isBlank() ? "" : ": " + message);
    }

    private enum Outcome {
        PUBLISHED,
        DEFERRED_OR_DEAD_LETTERED,
        LEASE_LOST
    }
}
