package tech.kayys.numou.socialgraph.persistence.jdbc;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.socialgraph.spi.SocialGraphDeadLetterEvent;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxOperationsStore;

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

/** PostgreSQL implementation of tenant-scoped dead-letter inspection and redrive. */
@ApplicationScoped
public class JdbcSocialGraphOutboxOperationsStore implements SocialGraphOutboxOperationsStore {
    private static final int MAX_LIST_LIMIT = 200;
    private final DataSource dataSource;

    @Inject
    public JdbcSocialGraphOutboxOperationsStore(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource cannot be null");
    }

    @Override
    public Uni<List<SocialGraphDeadLetterEvent>> listDeadLetters(TenantId tenantId, int limit) {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        if (limit < 1 || limit > MAX_LIST_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_LIST_LIMIT);
        }
        return blocking(() -> {
            String sql = """
                    SELECT event_id, aggregate_type, aggregate_id, aggregate_version,
                           event_type, occurred_at, created_at, dead_lettered_at,
                           attempts, last_error
                      FROM sg_outbox
                     WHERE tenant_id = ? AND published_at IS NULL AND dead_lettered_at IS NOT NULL
                     ORDER BY dead_lettered_at DESC, event_id DESC
                     LIMIT ?
                    """;
            try (Connection connection = dataSource.getConnection();
                 PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setObject(1, tenantId.value());
                ps.setInt(2, limit);
                List<SocialGraphDeadLetterEvent> events = new ArrayList<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        events.add(new SocialGraphDeadLetterEvent(
                                rs.getObject("event_id", UUID.class),
                                rs.getString("aggregate_type"),
                                rs.getObject("aggregate_id", UUID.class),
                                rs.getInt("aggregate_version"),
                                rs.getString("event_type"),
                                rs.getTimestamp("occurred_at").toInstant(),
                                rs.getTimestamp("created_at").toInstant(),
                                rs.getTimestamp("dead_lettered_at").toInstant(),
                                rs.getInt("attempts"),
                                rs.getString("last_error")));
                    }
                }
                return List.copyOf(events);
            } catch (SQLException failure) {
                throw persistenceFailure("list social graph dead-letter events", failure);
            }
        });
    }

    @Override
    public Uni<Boolean> redriveDeadLetter(TenantId tenantId, UUID eventId,
            String operatorSubject, String reason, Instant now) {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(eventId, "eventId cannot be null");
        Objects.requireNonNull(now, "now cannot be null");
        requireText(operatorSubject, 256, "operatorSubject");
        requireText(reason, 1000, "reason");
        return blocking(() -> redriveBlocking(tenantId, eventId, operatorSubject, reason, now));
    }

    private boolean redriveBlocking(TenantId tenantId, UUID eventId,
            String operatorSubject, String reason, Instant now) {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                int previousAttempts;
                String previousError;
                try (PreparedStatement select = connection.prepareStatement("""
                        SELECT attempts, last_error
                          FROM sg_outbox
                         WHERE tenant_id = ? AND event_id = ?
                           AND published_at IS NULL AND dead_lettered_at IS NOT NULL
                           AND lease_token IS NULL
                         FOR UPDATE
                        """)) {
                    select.setObject(1, tenantId.value());
                    select.setObject(2, eventId);
                    try (ResultSet rs = select.executeQuery()) {
                        if (!rs.next()) {
                            connection.commit();
                            return false;
                        }
                        previousAttempts = rs.getInt("attempts");
                        previousError = rs.getString("last_error");
                    }
                }

                try (PreparedStatement update = connection.prepareStatement("""
                        UPDATE sg_outbox
                           SET dead_lettered_at = NULL, attempts = 0,
                               available_at = ?, last_error = NULL,
                               lease_token = NULL, leased_until = NULL
                         WHERE tenant_id = ? AND event_id = ?
                           AND published_at IS NULL AND dead_lettered_at IS NOT NULL
                        """)) {
                    update.setTimestamp(1, Timestamp.from(now));
                    update.setObject(2, tenantId.value());
                    update.setObject(3, eventId);
                    if (update.executeUpdate() != 1) {
                        throw new IllegalStateException("Dead-letter event changed while being redriven");
                    }
                }

                try (PreparedStatement audit = connection.prepareStatement("""
                        INSERT INTO sg_outbox_operation_audit
                            (operation_id, tenant_id, event_id, action, operator_subject,
                             reason, previous_attempts, previous_error, occurred_at)
                        VALUES (?, ?, ?, 'REDRIVE', ?, ?, ?, ?, ?)
                        """)) {
                    audit.setObject(1, UUID.randomUUID());
                    audit.setObject(2, tenantId.value());
                    audit.setObject(3, eventId);
                    audit.setString(4, operatorSubject);
                    audit.setString(5, reason);
                    audit.setInt(6, previousAttempts);
                    audit.setString(7, previousError);
                    audit.setTimestamp(8, Timestamp.from(now));
                    audit.executeUpdate();
                }
                connection.commit();
                return true;
            } catch (SQLException | RuntimeException failure) {
                rollback(connection, failure);
                throw failure;
            }
        } catch (SQLException failure) {
            throw persistenceFailure("redrive social graph dead-letter event", failure);
        }
    }

    private static void requireText(String value, int maxLength, String name) {
        if (value == null || value.isBlank() || value.length() > maxLength) {
            throw new IllegalArgumentException(name + " must be non-blank and at most " + maxLength + " characters");
        }
    }

    private static <T> Uni<T> blocking(java.util.concurrent.Callable<T> action) {
        return Uni.createFrom().item(() -> {
            try { return action.call(); }
            catch (RuntimeException failure) { throw failure; }
            catch (Exception failure) { throw new IllegalStateException("Social Graph outbox operation failed", failure); }
        }).runSubscriptionOn(Infrastructure.getDefaultWorkerPool());
    }

    private static void rollback(Connection connection, Throwable original) {
        try { connection.rollback(); }
        catch (SQLException rollbackFailure) { original.addSuppressed(rollbackFailure); }
    }

    private static RuntimeException persistenceFailure(String operation, SQLException cause) {
        return new IllegalStateException("Unable to " + operation, cause);
    }
}
