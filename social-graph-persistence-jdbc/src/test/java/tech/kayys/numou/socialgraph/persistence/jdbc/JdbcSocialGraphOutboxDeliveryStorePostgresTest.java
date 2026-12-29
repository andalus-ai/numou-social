package tech.kayys.numou.socialgraph.persistence.jdbc;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.socialgraph.spi.ClaimedSocialGraphOutboxEvent;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxEvent;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class JdbcSocialGraphOutboxDeliveryStorePostgresTest {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void claimsEventsInAggregateVersionOrderAndWaitsForEarlierAcknowledgement() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork unitOfWork = new JdbcSocialGraphUnitOfWork(dataSource);
        JdbcSocialGraphOutboxDeliveryStore store = new JdbcSocialGraphOutboxDeliveryStore(dataSource);
        Instant now = Instant.now().plusSeconds(5);
        TenantId tenant = TenantId.generate();
        PartyId actor = PartyId.generate();
        UUID aggregate = UUID.randomUUID();
        append(unitOfWork, tenant, actor, aggregate, 1, now);
        append(unitOfWork, tenant, actor, aggregate, 2, now.plusMillis(1));

        List<ClaimedSocialGraphOutboxEvent> firstBatch = store.claimDue(now, now.plusSeconds(30), 10)
                .await().indefinitely();
        assertThat(firstBatch).hasSize(1);
        assertThat(firstBatch.getFirst().event().aggregateVersion()).isEqualTo(1);

        assertThat(store.claimDue(now, now.plusSeconds(30), 10).await().indefinitely()).isEmpty();

        assertThat(store.markPublished(firstBatch.getFirst().event().eventId(),
                firstBatch.getFirst().leaseToken(), now.plusSeconds(1)).await().indefinitely()).isTrue();

        List<ClaimedSocialGraphOutboxEvent> secondBatch = store.claimDue(now.plusSeconds(2),
                now.plusSeconds(32), 10).await().indefinitely();
        assertThat(secondBatch).hasSize(1);
        assertThat(secondBatch.getFirst().event().aggregateVersion()).isEqualTo(2);
    }

    @Test
    void expiredLeaseIsFencedFromAcknowledgingAfterAnotherWorkerReclaimsEvent() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork unitOfWork = new JdbcSocialGraphUnitOfWork(dataSource);
        JdbcSocialGraphOutboxDeliveryStore store = new JdbcSocialGraphOutboxDeliveryStore(dataSource);
        Instant now = Instant.now().plusSeconds(5);
        TenantId tenant = TenantId.generate();
        PartyId actor = PartyId.generate();
        UUID aggregate = UUID.randomUUID();
        append(unitOfWork, tenant, actor, aggregate, 1, now);

        ClaimedSocialGraphOutboxEvent oldClaim = store.claimDue(now, now.plusSeconds(10), 1)
                .await().indefinitely().getFirst();
        ClaimedSocialGraphOutboxEvent newClaim = store.claimDue(now.plusSeconds(11), now.plusSeconds(21), 1)
                .await().indefinitely().getFirst();

        assertThat(newClaim.leaseToken()).isNotEqualTo(oldClaim.leaseToken());
        assertThat(store.markPublished(oldClaim.event().eventId(), oldClaim.leaseToken(),
                now.plusSeconds(12)).await().indefinitely()).isFalse();
        assertThat(store.markPublished(newClaim.event().eventId(), newClaim.leaseToken(),
                now.plusSeconds(12)).await().indefinitely()).isTrue();
    }

    @Test
    void terminalFailureDeadLettersEventAndBlocksLaterEventsForSameAggregate() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork unitOfWork = new JdbcSocialGraphUnitOfWork(dataSource);
        JdbcSocialGraphOutboxDeliveryStore store = new JdbcSocialGraphOutboxDeliveryStore(dataSource);
        Instant now = Instant.now().plusSeconds(5);
        TenantId tenant = TenantId.generate();
        PartyId actor = PartyId.generate();
        UUID aggregate = UUID.randomUUID();
        append(unitOfWork, tenant, actor, aggregate, 1, now);
        append(unitOfWork, tenant, actor, aggregate, 2, now.plusMillis(1));

        ClaimedSocialGraphOutboxEvent first = store.claimDue(now, now.plusSeconds(30), 10)
                .await().indefinitely().getFirst();
        assertThat(store.recordFailure(first.event().eventId(), first.leaseToken(), now.plusSeconds(1),
                now.plusSeconds(2), 1, "permanent publisher rejection").await().indefinitely()).isTrue();

        assertThat(store.claimDue(now.plusSeconds(3), now.plusSeconds(33), 10).await().indefinitely())
                .isEmpty();
    }

    @Test
    void retryIsUnavailableUntilScheduledTimeAndIncrementsPersistedAttemptCount() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork unitOfWork = new JdbcSocialGraphUnitOfWork(dataSource);
        JdbcSocialGraphOutboxDeliveryStore store = new JdbcSocialGraphOutboxDeliveryStore(dataSource);
        Instant now = Instant.now().plusSeconds(5);
        TenantId tenant = TenantId.generate();
        PartyId actor = PartyId.generate();
        UUID aggregate = UUID.randomUUID();
        append(unitOfWork, tenant, actor, aggregate, 1, now);

        ClaimedSocialGraphOutboxEvent first = store.claimDue(now, now.plusSeconds(10), 1)
                .await().indefinitely().getFirst();
        assertThat(store.recordFailure(first.event().eventId(), first.leaseToken(), now.plusSeconds(1),
                now.plusSeconds(60), 3, "temporary failure").await().indefinitely()).isTrue();
        assertThat(store.claimDue(now.plusSeconds(30), now.plusSeconds(40), 1)
                .await().indefinitely()).isEmpty();

        List<ClaimedSocialGraphOutboxEvent> retry = store.claimDue(now.plusSeconds(60),
                now.plusSeconds(70), 1).await().indefinitely();
        assertThat(retry).hasSize(1);
        assertThat(retry.getFirst().attempts()).isEqualTo(2);
    }

    private static void append(JdbcSocialGraphUnitOfWork unitOfWork, TenantId tenant,
            PartyId actor, UUID aggregate, int version, Instant occurredAt) {
        unitOfWork.execute(tx -> {
            tx.appendOutbox(new SocialGraphOutboxEvent(UUID.randomUUID(), tenant, actor,
                    "TEST_AGGREGATE", aggregate, version, "social-graph.test.event.v1",
                    1, occurredAt, "{\"version\":" + version + "}"));
            return null;
        }).await().indefinitely();
    }

    private DataSource dataSource() {
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setURL(POSTGRES.getJdbcUrl());
        source.setUser(POSTGRES.getUsername());
        source.setPassword(POSTGRES.getPassword());
        return source;
    }

    private void migrate(DataSource dataSource) {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
    }
}
