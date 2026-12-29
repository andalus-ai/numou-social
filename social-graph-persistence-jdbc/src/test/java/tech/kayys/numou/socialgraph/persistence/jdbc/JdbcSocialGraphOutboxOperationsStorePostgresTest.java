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
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class JdbcSocialGraphOutboxOperationsStorePostgresTest {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void tenantScopedDeadLetterCanBeRedrivenWithImmutableOperatorAudit() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork unitOfWork = new JdbcSocialGraphUnitOfWork(dataSource);
        JdbcSocialGraphOutboxDeliveryStore delivery = new JdbcSocialGraphOutboxDeliveryStore(dataSource);
        JdbcSocialGraphOutboxOperationsStore operations = new JdbcSocialGraphOutboxOperationsStore(dataSource);
        Instant now = Instant.now().plusSeconds(5);
        TenantId tenant = TenantId.generate();
        TenantId otherTenant = TenantId.generate();
        UUID eventId = append(unitOfWork, tenant, now);

        ClaimedSocialGraphOutboxEvent claim = delivery.claimDue(now, now.plusSeconds(30), 1)
                .await().indefinitely().getFirst();
        assertThat(delivery.recordFailure(eventId, claim.leaseToken(), now.plusSeconds(1),
                now.plusSeconds(2), 1, "terminal failure").await().indefinitely()).isTrue();

        assertThat(operations.listDeadLetters(tenant, 10).await().indefinitely())
                .singleElement().satisfies(deadLetter -> {
                    assertThat(deadLetter.eventId()).isEqualTo(eventId);
                    assertThat(deadLetter.attempts()).isEqualTo(1);
                    assertThat(deadLetter.lastError()).isEqualTo("terminal failure");
                });
        assertThat(operations.listDeadLetters(otherTenant, 10).await().indefinitely()).isEmpty();

        assertThat(operations.redriveDeadLetter(otherTenant, eventId, "operator-7",
                "reviewed", now.plusSeconds(3)).await().indefinitely()).isFalse();
        assertThat(operations.redriveDeadLetter(tenant, eventId, "operator-7",
                "upstream fixed; approved replay", now.plusSeconds(3)).await().indefinitely()).isTrue();

        assertThat(operations.listDeadLetters(tenant, 10).await().indefinitely()).isEmpty();
        assertThat(count(dataSource, "sg_outbox_operation_audit")).isEqualTo(1);
        assertThat(readAuditReason(dataSource, eventId)).isEqualTo("upstream fixed; approved replay");

        assertThatThrownBy(() -> executeSql(dataSource,
                "UPDATE sg_outbox_operation_audit SET reason = 'tampered' WHERE event_id = '" + eventId + "'"))
                .isInstanceOf(Exception.class);
        assertThatThrownBy(() -> executeSql(dataSource,
                "DELETE FROM sg_outbox_operation_audit WHERE event_id = '" + eventId + "'"))
                .isInstanceOf(Exception.class);
    }

    @Test
    void redriveRejectsBlankOperatorAndReason() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphOutboxOperationsStore operations = new JdbcSocialGraphOutboxOperationsStore(dataSource);
        assertThatThrownBy(() -> operations.redriveDeadLetter(TenantId.generate(), UUID.randomUUID(),
                " ", "reason", Instant.now()).await().indefinitely()).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> operations.redriveDeadLetter(TenantId.generate(), UUID.randomUUID(),
                "operator", " ", Instant.now()).await().indefinitely()).isInstanceOf(IllegalArgumentException.class);
    }

    private UUID append(JdbcSocialGraphUnitOfWork unitOfWork, TenantId tenant, Instant occurredAt) {
        UUID eventId = UUID.randomUUID();
        unitOfWork.execute(tx -> {
            tx.appendOutbox(new SocialGraphOutboxEvent(eventId, tenant, PartyId.generate(),
                    "TEST_AGGREGATE", UUID.randomUUID(), 1, "social-graph.test.dead-letter.v1",
                    1, occurredAt, "{}"));
            return null;
        }).await().indefinitely();
        return eventId;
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

    private long count(DataSource dataSource, String table) throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             var result = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            result.next();
            return result.getLong(1);
        }
    }

    private String readAuditReason(DataSource dataSource, UUID eventId) throws Exception {
        try (Connection connection = dataSource.getConnection();
             var statement = connection.prepareStatement(
                     "SELECT reason FROM sg_outbox_operation_audit WHERE event_id = ?")) {
            statement.setObject(1, eventId);
            try (var result = statement.executeQuery()) {
                result.next();
                return result.getString(1);
            }
        }
    }

    private void executeSql(DataSource dataSource, String sql) throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
