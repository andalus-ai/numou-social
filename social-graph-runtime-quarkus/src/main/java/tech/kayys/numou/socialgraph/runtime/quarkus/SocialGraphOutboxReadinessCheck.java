package tech.kayys.numou.socialgraph.runtime.quarkus;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.Readiness;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxHealthSnapshot;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxHealthStore;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;

/**
 * Readiness probe for access to outbox operational state.
 *
 * <p>Backlog and dead letters are reported as data, not treated as a failed
 * application readiness signal. Delivery thresholds belong to the host.
 */
@Readiness
@ApplicationScoped
public class SocialGraphOutboxReadinessCheck implements HealthCheck {
    private static final Duration QUERY_TIMEOUT = Duration.ofSeconds(2);

    private final SocialGraphOutboxHealthStore store;
    private final Clock clock;

    @Inject
    public SocialGraphOutboxReadinessCheck(SocialGraphOutboxHealthStore store, Clock clock) {
        this.store = Objects.requireNonNull(store, "store cannot be null");
        this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    }

    @Override
    public HealthCheckResponse call() {
        try {
            SocialGraphOutboxHealthSnapshot snapshot = store.snapshot(clock.instant())
                    .await().atMost(QUERY_TIMEOUT);
            var response = HealthCheckResponse.named("social-graph-outbox")
                    .up()
                    .withData("due", snapshot.dueCount())
                    .withData("leased", snapshot.leasedCount())
                    .withData("expiredLeases", snapshot.expiredLeaseCount())
                    .withData("deadLetters", snapshot.deadLetterCount())
                    .withData("sampledAt", snapshot.sampledAt().toString());
            if (snapshot.oldestUnpublishedAt() != null) {
                response.withData("oldestUnpublishedAt", snapshot.oldestUnpublishedAt().toString());
            }
            return response.build();
        } catch (RuntimeException failure) {
            return HealthCheckResponse.named("social-graph-outbox")
                    .down()
                    .withData("reason", "outbox health query unavailable")
                    .build();
        }
    }
}
