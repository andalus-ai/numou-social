package tech.kayys.numou.socialgraph.application;

import io.smallrye.mutiny.Uni;
import org.junit.jupiter.api.Test;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.socialgraph.spi.ClaimedSocialGraphOutboxEvent;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxDeliveryStore;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxEvent;\nimport tech.kayys.numou.socialgraph.spi.SocialGraphOutboxMetrics;\n\nimport java.time.Duration;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class SocialGraphOutboxDispatcherTest {
    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");

    @Test
    void publishesThenAcknowledgesUsingCurrentClockTime() {
        TestStore store = new TestStore();
        AtomicBoolean published = new AtomicBoolean();
        SocialGraphOutboxDispatcher dispatcher = new SocialGraphOutboxDispatcher(store, event -> {
            published.set(true);
            return Uni.createFrom().voidItem();
        }, Clock.fixed(NOW.plusSeconds(2), ZoneOffset.UTC));

        SocialGraphOutboxDispatchResult result = dispatcher.dispatchBatch(NOW,
                SocialGraphOutboxDispatchPolicy.defaults()).await().indefinitely();

        assertThat(result).isEqualTo(new SocialGraphOutboxDispatchResult(1, 1, 0, 0));
        assertThat(published).isTrue();
        assertThat(store.acknowledgedAt).isEqualTo(NOW.plusSeconds(2));
    }

    @Test
    void publisherFailureIsRecordedForRetryWithoutFailingTheWholeBatch() {
        TestStore store = new TestStore();
        SocialGraphOutboxDispatcher dispatcher = new SocialGraphOutboxDispatcher(store,
                event -> Uni.createFrom().failure(new IllegalStateException("broker unavailable")),
                Clock.fixed(NOW.plusSeconds(3), ZoneOffset.UTC));

        SocialGraphOutboxDispatchResult result = dispatcher.dispatchBatch(NOW,
                SocialGraphOutboxDispatchPolicy.defaults()).await().indefinitely();

        assertThat(result).isEqualTo(new SocialGraphOutboxDispatchResult(1, 0, 1, 0));
        assertThat(store.failedAt).isEqualTo(NOW.plusSeconds(3));
        assertThat(store.retryAt).isAfter(store.failedAt);
        assertThat(store.failureMessage).contains("broker unavailable");
    }

    private static final class TestStore implements SocialGraphOutboxDeliveryStore {
        private final UUID eventId = UUID.randomUUID();
        private final UUID leaseToken = UUID.randomUUID();
        private Instant acknowledgedAt;
        private Instant failedAt;
        private Instant retryAt;
        private String failureMessage;

        @Override
        public Uni<List<ClaimedSocialGraphOutboxEvent>> claimDue(
                Instant now, Instant leasedUntil, int limit) {
            SocialGraphOutboxEvent event = new SocialGraphOutboxEvent(eventId,
                    TenantId.generate(), PartyId.generate(), "TEST", UUID.randomUUID(),
                    1, "social-graph.test.v1", 1, now, "{}");
            return Uni.createFrom().item(List.of(new ClaimedSocialGraphOutboxEvent(
                    event, leaseToken, leasedUntil, 1, now)));
        }

        @Override
        public Uni<Boolean> markPublished(UUID id, UUID token, Instant publishedAt) {
            acknowledgedAt = publishedAt;
            return Uni.createFrom().item(eventId.equals(id) && leaseToken.equals(token));
        }

        @Override
        public Uni<Boolean> recordFailure(UUID id, UUID token, Instant failedAt,
                Instant availableAt, int maxAttempts, String failureMessage) {
            this.failedAt = failedAt;
            this.retryAt = availableAt;
            this.failureMessage = failureMessage;
            return Uni.createFrom().item(eventId.equals(id) && leaseToken.equals(token));
        }
    }
}
