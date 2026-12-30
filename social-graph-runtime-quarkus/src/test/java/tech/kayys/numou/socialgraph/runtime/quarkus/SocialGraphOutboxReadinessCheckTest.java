package tech.kayys.numou.socialgraph.runtime.quarkus;

import io.smallrye.mutiny.Uni;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.junit.jupiter.api.Test;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxHealthSnapshot;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxHealthStore;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class SocialGraphOutboxReadinessCheckTest {
    private static final Instant NOW = Instant.parse("2026-12-30T02:00:00Z");

    @Test
    void reportsCountersWithoutTreatingBacklogAsReadinessFailure() {
        SocialGraphOutboxHealthStore store = ignored -> Uni.createFrom().item(
                new SocialGraphOutboxHealthSnapshot(12, 3, 2, 1,
                        NOW.minusSeconds(600), NOW));
        var check = new SocialGraphOutboxReadinessCheck(store, Clock.fixed(NOW, ZoneOffset.UTC));

        HealthCheckResponse response = check.call();

        assertThat(response.getStatus()).isEqualTo(HealthCheckResponse.Status.UP);
        assertThat(response.getData().orElseThrow()).containsKeys(
                "due", "leased", "expiredLeases", "deadLetters", "oldestUnpublishedAt", "sampledAt");
    }

    @Test
    void reportsDownWhenTheOperationalStoreCannotBeRead() {
        SocialGraphOutboxHealthStore store = ignored ->
                Uni.createFrom().failure(new IllegalStateException("database unavailable"));
        var check = new SocialGraphOutboxReadinessCheck(store, Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(check.call().getStatus()).isEqualTo(HealthCheckResponse.Status.DOWN);
    }
}
