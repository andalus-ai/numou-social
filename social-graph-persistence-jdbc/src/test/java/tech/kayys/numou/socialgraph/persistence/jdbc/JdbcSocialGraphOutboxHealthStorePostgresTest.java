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
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxHealthSnapshot;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class JdbcSocialGraphOutboxHealthStorePostgresTest {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void reportsDueActiveExpiredAndDeadLetteredEventsWithoutPayloads() {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork unitOfWork = new JdbcSocialGraphUnitOfWork(dataSource);
        JdbcSocialGraphOutboxDeliveryStore delivery = new JdbcSocialGraphOutboxDeliveryStore(dataSource);
        JdbcSocialGraphOutboxHealthStore health = new JdbcSocialGraphOutboxHealthStore(dataSource);
        Instant now = Instant.now().plusSeconds(5);

        append(unitOfWork, TenantId.generate(), PartyId.generate(), UUID.randomUUID(), now);
        append(unitOfWork, TenantId.generate(), PartyId.generate(), UUID.randomUUID(), now);
        append(unitOfWork, TenantId.generate(), PartyId.generate(), UUID.randomUUID(), now);

        List<ClaimedSocialGraphOutboxEvent> claims = delivery.claimDue(now, now.plusSeconds(10), 2)
                .await().indefinitely();
        assertThat(claims).hasSize(2);
        assertThat(delivery.recordFailure(claims.getFirst().event().eventId(),
                claims.getFirst().leaseToken(), now.plusSeconds(1), now.plusSeconds(1),
                1, "terminal test failure").await().indefinitely()).isTrue();

        SocialGraphOutboxHealthSnapshot beforeExpiry = health.snapshot(now.plusSeconds(2))
                .await().indefinitely();
        assertThat(beforeExpiry.dueCount()).isEqualTo(1);
        assertThat(beforeExpiry.leasedCount()).isEqualTo(1);
        assertThat(beforeExpiry.expiredLeaseCount()).isZero();
        assertThat(beforeExpiry.deadLetterCount()).isEqualTo(1);
        assertThat(beforeExpiry.oldestUnpublishedAt()).isNotNull();

        SocialGraphOutboxHealthSnapshot afterExpiry = health.snapshot(now.plusSeconds(11))
                .await().indefinitely();
        assertThat(afterExpiry.dueCount()).isEqualTo(2);
        assertThat(afterExpiry.leasedCount()).isZero();
        assertThat(afterExpiry.expiredLeaseCount()).isEqualTo(1);
        assertThat(afterExpiry.deadLetterCount()).isEqualTo(1);
    }

    private static void append(JdbcSocialGraphUnitOfWork unitOfWork, TenantId tenant,
            PartyId actor, UUID aggregate, Instant occurredAt) {
        unitOfWork.execute(tx -> {
            tx.appendOutbox(new SocialGraphOutboxEvent(UUID.randomUUID(), tenant, actor,
                    "HEALTH_TEST", aggregate, 1, "social-graph.health.test.v1",
                    1, occurredAt, "{\"private\":\"payload-not-exposed\"}"));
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
