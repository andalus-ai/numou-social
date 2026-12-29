package tech.kayys.numou.socialgraph.persistence.jdbc;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.socialgraph.spi.ClaimedSocialGraphOutboxEvent;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxDeliveryStore;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxEvent;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** PostgreSQL lease-based outbox dispatcher store. */
@ApplicationScoped
public class JdbcSocialGraphOutboxDeliveryStore implements SocialGraphOutboxDeliveryStore {
    private static final int MAX_BATCH_SIZE = 500;
    private static final int MAX_ERROR_LENGTH = 2000;
    private final DataSource dataSource;

    @Inject
    public JdbcSocialGraphOutboxDeliveryStore(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource cannot be null");
    }

    @Override
    public Uni<List<ClaimedSocialGraphOutboxEvent>> claimDue(Instant now, Instant leasedUntil, int limit) {
        Objects.requireNonNull(now, "now cannot be null");
        Objects.requireNonNull(leasedUntil, "leasedUntil cannot be null");
        if (!leasedUntil.isAfter(now)) throw new IllegalArgumentException("leasedUntil must be after now");
        if (limit < 1 || limit > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_BATCH_SIZE);
        }
        return blocking(() -> claimBlocking(now, leasedUntil, limit));
    }

    private List<ClaimedSocialGraphOutboxEvent> claimBlocking(Instant now, Instant leasedUntil, int limit) {
        String sql = """
                WITH candidates AS (
                    SELECT candidate.event_id
                    FROM sg_outbox candidate
                    WHERE candidate.available_at <= ?
                      AND candidate.published_at IS NULL
                      AND candidate.dead_lettered_at IS NULL
                      AND (candidate.leased_until IS NULL OR candidate.leased_until <= ?)
                      AND NOT EXISTS (
                          SELECT 1
                          FROM sg_outbox earlier
                          WHERE earlier.tenant_id = candidate.tenant_id
                            AND earlier.aggregate_type = candidate.aggregate_type
                            AND earlier.aggregate_id = candidate.aggregate_id
                            AND earlier.published_at IS NULL
                            AND (
                                earlier.aggregate_version < candidate.aggregate_version
                                OR (earlier.aggregate_version = candidate.aggregate_version
                                    AND (earlier.created_at < candidate.created_at
                                         OR (earlier.created_at = candidate.created_at
                                             AND earlier.event_id < candidate.event_id)))
                            )
                      )
                    ORDER BY candidate.created_at, candidate.event_id
                    LIMIT ?
                    FOR UPDATE SKIP LOCKED
                )
                UPDATE sg_outbox claimed
                   SET lease_token = ?,
                       leased_until = ?,
                       attempts = attempts + 1
                  FROM candidates
                 WHERE claimed.event_id = candidates.event_id
                RETURNING claimed.event_id, claimed.tenant_id, claimed.actor_party_id,
                          claimed.aggregate_type, claimed.aggregate_id, claimed.aggregate_version,
                          claimed.event_type, claimed.schema_version, claimed.occurred_at,
                          claimed.payload::text AS payload_json, claimed.lease_token,
                          claimed.leased_until, claimed.attempts, claimed.created_at
                """;
        UUID leaseToken = UUID.randomUUID();
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setTimestamp(1, Timestamp.from(now));
                ps.setTimestamp(2, Timestamp.from(now));
                ps.setInt(3, limit);
                ps.setObject(4, leaseToken);
                ps.setTimestamp(5, Timestamp.from(leasedUntil));
                List<ClaimedSocialGraphOutboxEvent> claimed = new ArrayList<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        SocialGraphOutboxEvent event = new SocialGraphOutboxEvent(
                                rs.getObject("event_id", UUID.class),
                                TenantId.of(rs.getObject("tenant_id", UUID.class)),
                                new PartyId(rs.getObject("actor_party_id", UUID.class)),
                                rs.getString("aggregate_type"),
                                rs.getObject("aggregate_id", UUID.class),
                                rs.getInt("aggregate_version"),
                                rs.getString("event_type"),
                                rs.getInt("schema_version"),
                                rs.getTimestamp("occurred_at").toInstant(),
                                rs.getString("payload_json"));
                        claimed.add(new ClaimedSocialGraphOutboxEvent(event,
                                rs.getObject("lease_token", UUID.class),
                                rs.getTimestamp("leased_until").toInstant(),
                                rs.getInt("attempts"),
                                rs.getTimestamp("created_at").toInstant()));
                    }
                }
                connection.commit();
                return List.copyOf(claimed);
            } catch (SQLException | RuntimeException failure) {
                rollback(connection, failure);
                throw failure;
            }
        } catch (SQLException failure) {
            throw persistenceFailure("claim social graph outbox events", failure);
        }
    }

    @Override
    public Uni<Boolean> markPublished(UUID eventId, UUID leaseToken, Instant publishedAt) {
        Objects.requireNonNull(eventId, "eventId cannot be null");
        Objects.requireNonNull(leaseToken, "leaseToken cannot be null");
        Objects.requireNonNull(publishedAt, "publishedAt cannot be null");
        return blocking(() -> updateOne("""
                UPDATE sg_outbox
                   SET published_at = ?, lease_token = NULL, leased_until = NULL, last_error = NULL
                 WHERE event_id = ? AND lease_token = ? AND leased_until > ?
                   AND published_at IS NULL AND dead_lettered_at IS NULL
                """, ps -> {
                    ps.setTimestamp(1, Timestamp.from(publishedAt));
                    ps.setObject(2, eventId);
                    ps.setObject(3, leaseToken);
                    ps.setTimestamp(4, Timestamp.from(publishedAt));
                }));
    }

    @Override
    public Uni<Boolean> recordFailure(UUID eventId, UUID leaseToken, Instant failedAt,
            Instant availableAt, int maxAttempts, String failureMessage) {
        Objects.requireNonNull(eventId, "eventId cannot be null");
        Objects.requireNonNull(leaseToken, "leaseToken cannot be null");
        Objects.requireNonNull(failedAt, "failedAt cannot be null");
        Objects.requireNonNull(availableAt, "availableAt cannot be null");
        if (availableAt.isBefore(failedAt)) throw new IllegalArgumentException("availableAt cannot be before failedAt");
        if (maxAttempts < 1) throw new IllegalArgumentException("maxAttempts must be positive");
        String safeMessage = failureMessage == null ? "Unspecified publisher failure"
                : failureMessage.substring(0, Math.min(failureMessage.length(), MAX_ERROR_LENGTH));
        return blocking(() -> updateOne("""
                UPDATE sg_outbox
                   SET dead_lettered_at = CASE WHEN attempts >= ? THEN CAST(? AS TIMESTAMPTZ) ELSE NULL END,
                       available_at = CASE WHEN attempts >= ? THEN available_at ELSE CAST(? AS TIMESTAMPTZ) END,
                       last_error = ?, lease_token = NULL, leased_until = NULL
                 WHERE event_id = ? AND lease_token = ? AND leased_until > ?
                   AND published_at IS NULL AND dead_lettered_at IS NULL
                """, ps -> {
                    ps.setInt(1, maxAttempts);
                    ps.setTimestamp(2, Timestamp.from(failedAt));
                    ps.setInt(3, maxAttempts);
                    ps.setTimestamp(4, Timestamp.from(availableAt));
                    ps.setString(5, safeMessage);
                    ps.setObject(6, eventId);
                    ps.setObject(7, leaseToken);
                    ps.setTimestamp(8, Timestamp.from(failedAt));
                }));
    }

    private boolean updateOne(String sql, SqlBinder binder) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            binder.bind(ps);
            return ps.executeUpdate() == 1;
        } catch (SQLException failure) {
            throw persistenceFailure("update social graph outbox delivery state", failure);
        }
    }

    private static <T> Uni<T> blocking(java.util.concurrent.Callable<T> action) {
        return Uni.createFrom().item(() -> {
            try { return action.call(); }
            catch (RuntimeException failure) { throw failure; }
            catch (Exception failure) { throw new IllegalStateException("Social Graph outbox operation failed", failure); }
        }).runSubscriptionOn(Infrastructure.getDefaultWorkerPool());
    }

    @FunctionalInterface
    private interface SqlBinder { void bind(PreparedStatement statement) throws SQLException; }

    private static void rollback(Connection connection, Throwable original) {
        try { connection.rollback(); }
        catch (SQLException rollbackFailure) { original.addSuppressed(rollbackFailure); }
    }

    private static RuntimeException persistenceFailure(String operation, SQLException cause) {
        return new IllegalStateException("Unable to " + operation, cause);
    }
}
