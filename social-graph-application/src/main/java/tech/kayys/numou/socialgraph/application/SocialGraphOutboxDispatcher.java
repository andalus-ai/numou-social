package tech.kayys.numou.socialgraph.application;

import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import tech.kayys.numou.socialgraph.spi.ClaimedSocialGraphOutboxEvent;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxDeliveryStore;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxMetrics;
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
    private final SocialGraphOutboxMetrics metrics;
    private final Clock clock;

    public SocialGraphOutboxDispatcher(SocialGraphOutboxDeliveryStore store,
            SocialGraphOutboxPublisher publisher, Clock clock) {
        this(store, publisher, SocialGraphOutboxMetrics.noop(), clock);
    }

    public SocialGraphOutboxDispatcher(SocialGraphOutboxDeliveryStore store,
            SocialGraphOutboxPublisher publisher, SocialGraphOutboxMetrics metrics, Clock clock) {
        this.store = Objects.requireNonNull(store, "store cannot be null");
        this.publisher = Objects.requireNonNull(publisher, "publisher cannot be null");
        this.metrics = Objects.requireNonNull(metrics, "metrics cannot be null");
        this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    }

    public Uni<SocialGraphOutboxDispatchResult> dispatchBatch(
            Instant now, SocialGraphOutboxDispatchPolicy policy) {
        Objects.requireNonNull(now, "now cannot be null");
        Objects.requireNonNull(policy, "policy cannot be null");
        long startedAt = System.nanoTime();
        return store.claimDue(now, now.plus(policy.leaseDuration()), policy.batchSize())
                .flatMap(claimed -> dispatchSequentially(claimed, policy))
                .onItem().invoke(result -> safelyRecordCompleted(result, elapsedSince(startedAt)))
                .onFailure().invoke(failure -> safelyRecordFailed(elapsedSince(startedAt)));
    }

    private SocialGraphOutboxDispatchResult dispatchSequentially(
            List<ClaimedSocialGraphOutboxEvent> claimed, SocialGraphOutboxDispatchPolicy policy) {
        return Multi.createFrom().iterable(claimed)
                .onItem().transformToUniAndConcatenate(item -> deliver(item, policy))
                .collect().asList()
                .onItem().transform(outcomes -> new SocialGraphOutboxDispatchResult(
                        claimed.size(),
                        (int) outcomes.stream().filter(Outcome.PUBLISHED::equals).count(),
                        (int) outcomes.stream().filter(Outcome.DEFERRED_OR_DEAD_LETTERED::equals).count(),
                        (int) outcomes.stream().filter(Outcome.LEASE_LOST::equals).count()))
                .await().indefinitely();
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

    private void safelyRecordCompleted(SocialGraphOutboxDispatchResult result, java.time.Duration elapsed) {
        try {
            metrics.dispatchCompleted(result.claimed(), result.published(),
                    result.deferredOrDeadLettered(), result.leaseLost(), elapsed);
        } catch (RuntimeException ignored) {
            // Telemetry must never change delivery or acknowledgement outcomes.
        }
    }

    private void safelyRecordFailed(java.time.Duration elapsed) {
        try {
            metrics.dispatchFailed(elapsed);
        } catch (RuntimeException ignored) {
            // Telemetry must never mask the original dispatch failure.
        }
    }

    private static java.time.Duration elapsedSince(long startedAt) {
        return java.time.Duration.ofNanos(Math.max(0L, System.nanoTime() - startedAt));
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
