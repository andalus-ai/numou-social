package tech.kayys.numou.socialgraph.persistence.jdbc;

import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.flywaydb.core.Flyway;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class JdbcSocialGraphMutualConnectionQueryPostgresTest {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void returnsOnlyCurrentMutualConnectionsWithinTenantInDeterministicOrder() throws Exception {
        DataSource ds = dataSource();
        migrate(ds);
        var adapter = new JdbcSocialGraphRelationshipQueryAdapter(ds,
                new HmacSocialGraphRelationshipCursorCodec(
                        "test-only-social-graph-cursor-secret-32-bytes".getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        TenantId tenant = TenantId.generate();
        TenantId otherTenant = TenantId.generate();
        PartyId first = PartyId.generate();
        PartyId second = PartyId.generate();
        PartyId commonRecent = PartyId.generate();
        PartyId commonOlder = PartyId.generate();
        PartyId pendingOnly = PartyId.generate();
        PartyId removedOnly = PartyId.generate();
        PartyId crossTenantOnly = PartyId.generate();

        Instant base = Instant.parse("2026-12-01T10:00:00Z");
        insert(ds, tenant, first, commonRecent, "ACTIVE", base.plusSeconds(1));
        insert(ds, tenant, second, commonRecent, "ACTIVE", base.plusSeconds(3));
        insert(ds, tenant, first, commonOlder, "ACTIVE", base.plusSeconds(1));
        insert(ds, tenant, second, commonOlder, "ACTIVE", base.plusSeconds(2));
        insert(ds, tenant, first, pendingOnly, "PENDING", base.plusSeconds(8));
        insert(ds, tenant, second, pendingOnly, "ACTIVE", base.plusSeconds(9));
        insert(ds, tenant, first, removedOnly, "REMOVED", base.plusSeconds(10));
        insert(ds, tenant, second, removedOnly, "ACTIVE", base.plusSeconds(11));
        insert(ds, otherTenant, first, crossTenantOnly, "ACTIVE", base.plusSeconds(12));
        insert(ds, otherTenant, second, crossTenantOnly, "ACTIVE", base.plusSeconds(13));

        var result = adapter.findMutualConnections(tenant, first, second, 10).await().indefinitely();

        assertThat(result).extracting(x -> x.partyId())
                .containsExactly(commonRecent, commonOlder);
        assertThat(result.getFirst().connectedAt()).isEqualTo(base.plusSeconds(3));
        assertThat(result.get(1).connectedAt()).isEqualTo(base.plusSeconds(2));
    }

    @Test
    void appliesTheRequestedBoundAndRejectsInvalidScopesAndLimits() throws Exception {
        DataSource ds = dataSource();
        migrate(ds);
        var adapter = new JdbcSocialGraphRelationshipQueryAdapter(ds,
                new HmacSocialGraphRelationshipCursorCodec(
                        "test-only-social-graph-cursor-secret-32-bytes".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        TenantId tenant = TenantId.generate();
        PartyId first = PartyId.generate();
        PartyId second = PartyId.generate();
        Instant now = Instant.parse("2026-12-01T10:00:00Z");

        for (int i = 0; i < 3; i++) {
            PartyId common = PartyId.generate();
            insert(ds, tenant, first, common, "ACTIVE", now.plusSeconds(i));
            insert(ds, tenant, second, common, "ACTIVE", now.plusSeconds(i + 10));
        }

        var result = adapter.findMutualConnections(tenant, first, second, 2).await().indefinitely();

        assertThat(result).hasSize(2);
        assertThatThrownBy(() -> adapter.findMutualConnections(tenant, first, first, 2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> adapter.findMutualConnections(tenant, first, second, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> adapter.findMutualConnections(tenant, first, second, 51))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static void insert(DataSource ds, TenantId tenant, PartyId first, PartyId second,
            String status, Instant updatedAt) throws Exception {
        UUID low = Comparator.comparing(UUID::toString).compare(first.value(), second.value()) < 0
                ? first.value() : second.value();
        UUID high = low.equals(first.value()) ? second.value() : first.value();
        String sql = """
                INSERT INTO sg_connection
                (tenant_id, connection_id, requester_party_id, recipient_party_id, pair_low, pair_high,
                 status, requested_at, updated_at, resolved_at, version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)
                """;
        try (Connection connection = ds.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, tenant.value());
            statement.setObject(2, UUID.randomUUID());
            statement.setObject(3, first.value());
            statement.setObject(4, second.value());
            statement.setObject(5, low);
            statement.setObject(6, high);
            statement.setString(7, status);
            statement.setTimestamp(8, Timestamp.from(updatedAt.minusSeconds(1)));
            statement.setTimestamp(9, Timestamp.from(updatedAt));
            statement.setTimestamp(10, "PENDING".equals(status) ? null : Timestamp.from(updatedAt));
            statement.executeUpdate();
        }
    }

    private static DataSource dataSource() {
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setURL(POSTGRES.getJdbcUrl());
        source.setUser(POSTGRES.getUsername());
        source.setPassword(POSTGRES.getPassword());
        return source;
    }

    private static void migrate(DataSource ds) {
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
    }
}
